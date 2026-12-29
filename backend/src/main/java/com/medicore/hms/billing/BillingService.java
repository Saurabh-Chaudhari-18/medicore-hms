package com.medicore.hms.billing;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.cashdesk.CashDeskService;
import com.medicore.hms.lab.LabService;
import com.medicore.hms.radiology.RadiologyBilling;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.facility.Doctor;
import com.medicore.hms.facility.DoctorRepository;
import com.medicore.hms.facility.ServiceItem;
import com.medicore.hms.facility.ServiceItemRepository;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.identity.UserAccount;
import com.medicore.hms.identity.UserAccountRepository;
import com.medicore.hms.patient.Patient;
import com.medicore.hms.patient.PatientRepository;
import com.medicore.hms.scheduling.Appointment;
import com.medicore.hms.scheduling.AppointmentRepository;
import com.medicore.hms.scheduling.AppointmentStatus;
import com.medicore.hms.scheduling.VisitType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BillingService {

    /** Cashiers may give up to this share of the bill as discount without admin approval. */
    static final BigDecimal CASHIER_DISCOUNT_LIMIT = new BigDecimal("0.10");

    public record AddLineRequest(@NotNull UUID serviceId, @Min(1) @Max(100) int quantity) {
    }

    public record DiscountRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                                  @NotBlank @Size(max = 300) String reason) {
    }

    public record DecisionRequest(boolean approve) {
    }

    public record PaymentRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                                 @NotNull PaymentMode mode,
                                 @Size(max = 100) String reference,
                                 @NotBlank @Size(max = 64) String idempotencyKey) {
    }

    public record LineView(UUID id, LineType lineType, String description, int quantity, BigDecimal unitPrice,
                           BigDecimal amount) {
    }

    public record PaymentView(UUID id, String receiptNumber, BigDecimal amount, PaymentMode mode, String reference,
                              Instant receivedAt, String receivedByName) {
    }

    public record InvoiceDetail(UUID id, String invoiceNumber, InvoiceStatus status, Instant createdAt,
                                UUID appointmentId, LocalDate visitDate, VisitType visitType, String doctorName,
                                UUID patientId, String patientName, String uhid, String patientPhone,
                                List<LineView> lines, BigDecimal subtotal, BigDecimal discountAmount,
                                DiscountStatus discountStatus, String discountReason, BigDecimal total,
                                BigDecimal paid, BigDecimal balance, List<PaymentView> payments,
                                String abhaNumber) {
    }

    public record InvoiceSummary(UUID id, String invoiceNumber, String patientName, String uhid, BigDecimal total,
                                 BigDecimal paid, BigDecimal balance, InvoiceStatus status,
                                 DiscountStatus discountStatus, BigDecimal discountAmount, String discountReason,
                                 Instant createdAt) {
    }

    private final InvoiceRepository invoices;
    private final InvoiceLineRepository lines;
    private final PaymentRepository payments;
    private final AppointmentRepository appointments;
    private final PatientRepository patients;
    private final DoctorRepository doctors;
    private final ServiceItemRepository services;
    private final UserAccountRepository users;
    private final CounterService counters;
    private final AuditService audit;
    private final LabService lab;
    private final CashDeskService cashDesk;
    private final RadiologyBilling imaging;

    /** A bill made for imaging studies booked at reception, with no OPD visit behind it. */
    public record ImagingBill(UUID invoiceId, String invoiceNumber, BigDecimal total) {
    }

    public BillingService(InvoiceRepository invoices, InvoiceLineRepository lines, PaymentRepository payments,
                          AppointmentRepository appointments, PatientRepository patients, DoctorRepository doctors,
                          ServiceItemRepository services, UserAccountRepository users, CounterService counters,
                          AuditService audit, LabService lab, CashDeskService cashDesk, RadiologyBilling imaging) {
        this.invoices = invoices;
        this.lines = lines;
        this.payments = payments;
        this.appointments = appointments;
        this.patients = patients;
        this.doctors = doctors;
        this.services = services;
        this.users = users;
        this.counters = counters;
        this.audit = audit;
        this.lab = lab;
        this.cashDesk = cashDesk;
        this.imaging = imaging;
    }

    /**
     * Imaging studies the doctor ordered in this visit after its bill was made go on that same bill, like lab tests.
     * Each study is marked with its bill, so it is never billed twice.
     */
    @Transactional
    public void addOrderedImaging(UUID hospitalId, UUID userId, UUID appointmentId) {
        var found = invoices.findByAppointmentIdAndHospitalId(appointmentId, hospitalId);
        if (found.isEmpty()) {
            return;
        }
        Invoice invoice = found.get();
        List<String> added = addImagingLines(hospitalId, invoice);
        if (!added.isEmpty()) {
            invoice.recalculate(subtotal(invoice.getId()));
            audit.record(hospitalId, userId, "INVOICE_IMAGING_ADDED", "INVOICE", invoice.getId(),
                    invoice.getInvoiceNumber() + ": " + String.join(", ", added));
        }
    }

    private List<String> addImagingLines(UUID hospitalId, Invoice invoice) {
        List<String> added = new java.util.ArrayList<>();
        for (RadiologyBilling.Billable b : imaging.unbilledForAppointment(hospitalId, invoice.getAppointmentId())) {
            if (imaging.markBilled(hospitalId, b.orderId(), invoice.getId())) {
                lines.save(new InvoiceLine(hospitalId, invoice.getId(), LineType.RADIOLOGY, null, b.description(), 1, b.price()));
                added.add(b.description());
            }
        }
        return added;
    }

    /**
     * A bill for studies booked at reception (walk-in or referred by an outside doctor). It has no OPD visit; the
     * cashier finds it among the day's bills and takes the payment as usual.
     */
    @Transactional
    public ImagingBill createImagingBill(UUID hospitalId, UUID userId, UUID patientId, List<RadiologyBilling.Billable> studies) {
        if (studies.isEmpty()) {
            throw new BadRequestException("Choose at least one study to bill");
        }
        String fy = IndiaTime.financialYear(IndiaTime.today());
        String number = "INV/" + fy + "/" + String.format("%06d", counters.next(hospitalId, "INV:" + fy));
        Invoice invoice = invoices.saveAndFlush(new Invoice(hospitalId, number, null, patientId, userId));
        List<String> added = new java.util.ArrayList<>();
        for (RadiologyBilling.Billable b : studies) {
            if (!imaging.markBilled(hospitalId, b.orderId(), invoice.getId())) {
                throw new ConflictException("This study is already on a bill");
            }
            lines.save(new InvoiceLine(hospitalId, invoice.getId(), LineType.RADIOLOGY, null, b.description(), 1, b.price()));
            added.add(b.description());
        }
        invoice.recalculate(subtotal(invoice.getId()));
        audit.record(hospitalId, userId, "INVOICE_CREATED", "INVOICE", invoice.getId(),
                number + " (imaging: " + String.join(", ", added) + ")");
        return new ImagingBill(invoice.getId(), number, invoice.getTotalAmount());
    }

    /**
     * Lab tests ordered after the visit's bill was made (the cashier often bills while the patient waits) go on
     * that same bill, so no ordered test is left unbilled. Only tests not already on it are added.
     */
    @Transactional
    public void addOrderedLabTests(UUID hospitalId, UUID userId, UUID appointmentId) {
        var found = invoices.findByAppointmentIdAndHospitalId(appointmentId, hospitalId);
        if (found.isEmpty()) {
            return;
        }
        Invoice invoice = found.get();
        Map<String, Integer> onBill = new java.util.HashMap<>();
        for (InvoiceLine l : lines.findAllByInvoiceIdOrderByCreatedAtAsc(invoice.getId())) {
            if (l.getLineType() == LineType.LAB) {
                onBill.merge(l.getDescription(), 1, Integer::sum);
            }
        }
        List<String> added = new java.util.ArrayList<>();
        for (Map<String, Object> test : lab.billableForAppointment(hospitalId, appointmentId)) {
            String description = "Lab: " + test.get("test_name");
            if (onBill.getOrDefault(description, 0) > 0) {
                onBill.merge(description, -1, Integer::sum);
                continue;
            }
            lines.save(new InvoiceLine(hospitalId, invoice.getId(), LineType.LAB, null, description, 1, (BigDecimal) test.get("price")));
            added.add(String.valueOf(test.get("test_name")));
        }
        if (!added.isEmpty()) {
            invoice.recalculate(subtotal(invoice.getId()));
            audit.record(hospitalId, userId, "INVOICE_LAB_ADDED", "INVOICE", invoice.getId(),
                    invoice.getInvoiceNumber() + ": " + String.join(", ", added));
        }
    }

    /** Creates the visit's invoice with the doctor's consultation fee, or returns the existing one. */
    @Transactional
    public InvoiceDetail createForAppointment(UUID appointmentId) {
        CurrentUser me = CurrentUser.get();
        var existing = invoices.findByAppointmentIdAndHospitalId(appointmentId, me.hospitalId());
        if (existing.isPresent()) {
            return detail(existing.get());
        }
        Appointment a = appointments.findByIdAndHospitalId(appointmentId, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Appointment not found"));
        if (a.getStatus() == AppointmentStatus.BOOKED || a.getStatus() == AppointmentStatus.CANCELLED) {
            throw new BadRequestException("Only a checked-in visit can be billed");
        }
        Doctor doctor = doctors.findByIdAndHospitalId(a.getDoctorId(), me.hospitalId()).orElseThrow();
        String fy = IndiaTime.financialYear(IndiaTime.today());
        String number = "INV/" + fy + "/" + String.format("%06d", counters.next(me.hospitalId(), "INV:" + fy));
        Invoice invoice = invoices.saveAndFlush(new Invoice(me.hospitalId(), number, a.getId(), a.getPatientId(), me.userId()));

        boolean followUp = a.getVisitType() == VisitType.FOLLOW_UP;
        BigDecimal fee = followUp ? doctor.getFeeFollowUp() : doctor.getFeeNew();
        lines.save(new InvoiceLine(me.hospitalId(), invoice.getId(), LineType.CONSULTATION, null,
                "Consultation, " + doctor.getFullName() + (followUp ? " (follow-up)" : " (new visit)"), 1, fee));
        // Lab tests the doctor ordered in this visit are billed on the same invoice.
        for (Map<String, Object> test : lab.billableForAppointment(me.hospitalId(), a.getId())) {
            lines.save(new InvoiceLine(me.hospitalId(), invoice.getId(), LineType.LAB, null,
                    "Lab: " + test.get("test_name"), 1, (BigDecimal) test.get("price")));
        }
        // So are the imaging studies ordered in this visit.
        addImagingLines(me.hospitalId(), invoice);
        invoice.recalculate(subtotal(invoice.getId()));
        audit.record(me.hospitalId(), me.userId(), "INVOICE_CREATED", "INVOICE", invoice.getId(), number);
        return detail(invoice);
    }

    @Transactional(readOnly = true)
    public InvoiceDetail get(UUID id) {
        return detail(find(CurrentUser.get().hospitalId(), id));
    }

    @Transactional(readOnly = true)
    public List<InvoiceSummary> forDay(LocalDate date) {
        UUID hospitalId = CurrentUser.get().hospitalId();
        return summaries(hospitalId, invoices.findAllByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtDesc(
                hospitalId, IndiaTime.startOf(date), IndiaTime.startOf(date.plusDays(1))));
    }

    @Transactional(readOnly = true)
    public List<InvoiceSummary> pendingDiscounts() {
        UUID hospitalId = CurrentUser.get().hospitalId();
        return summaries(hospitalId,
                invoices.findAllByHospitalIdAndDiscountStatusOrderByCreatedAtAsc(hospitalId, DiscountStatus.PENDING));
    }

    @Transactional
    public InvoiceDetail addLine(UUID invoiceId, AddLineRequest request) {
        CurrentUser me = CurrentUser.get();
        Invoice invoice = lockEditable(me, invoiceId);
        ServiceItem service = services.findByIdAndHospitalId(request.serviceId(), me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Service not found"));
        if (!service.isActive()) {
            throw new BadRequestException("This service is no longer offered");
        }
        lines.save(new InvoiceLine(me.hospitalId(), invoice.getId(), LineType.SERVICE, service.getId(),
                service.getName(), request.quantity(), service.getPrice()));
        lines.flush();
        afterLineChange(me, invoice, "Added " + request.quantity() + " x " + service.getName());
        return detail(invoice);
    }

    @Transactional
    public InvoiceDetail removeLine(UUID invoiceId, UUID lineId) {
        CurrentUser me = CurrentUser.get();
        Invoice invoice = lockEditable(me, invoiceId);
        InvoiceLine line = lines.findByIdAndInvoiceId(lineId, invoice.getId())
                .orElseThrow(() -> new NotFoundException("Line not found"));
        lines.delete(line);
        lines.flush();
        afterLineChange(me, invoice, "Removed " + line.getDescription());
        return detail(invoice);
    }

    /**
     * Applies a discount. An admin's discount, or a cashier's up to 10% of the bill, applies at once.
     * A larger cashier discount waits for an admin, and no payment can be taken until it is decided.
     */
    @Transactional
    public InvoiceDetail requestDiscount(UUID invoiceId, DiscountRequest request) {
        CurrentUser me = CurrentUser.get();
        Invoice invoice = lockEditable(me, invoiceId);
        if (invoice.getDiscountStatus() == DiscountStatus.PENDING) {
            throw new BadRequestException("A discount on this bill is already waiting for approval");
        }
        BigDecimal amount = Invoice.money(request.amount());
        if (amount.compareTo(invoice.getSubtotal()) > 0) {
            throw new BadRequestException("The discount cannot be more than the bill");
        }
        BigDecimal cashierLimit = Invoice.money(invoice.getSubtotal().multiply(CASHIER_DISCOUNT_LIMIT));
        boolean autoApproved = me.role() == Role.ADMIN || amount.compareTo(cashierLimit) <= 0;
        invoice.setDiscount(amount, autoApproved ? DiscountStatus.APPROVED : DiscountStatus.PENDING,
                request.reason().trim(), me.userId(), autoApproved ? me.userId() : null);
        invoice.recalculate(invoice.getSubtotal());
        audit.record(me.hospitalId(), me.userId(), autoApproved ? "DISCOUNT_APPLIED" : "DISCOUNT_REQUESTED",
                "INVOICE", invoice.getId(), "Rs " + amount + ": " + request.reason().trim());
        return detail(invoice);
    }

    @Transactional
    public InvoiceDetail decideDiscount(UUID invoiceId, boolean approve) {
        CurrentUser me = CurrentUser.get();
        Invoice invoice = invoices.lockByIdAndHospitalId(invoiceId, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Invoice not found"));
        if (invoice.getDiscountStatus() != DiscountStatus.PENDING) {
            throw new BadRequestException("There is no discount waiting for approval on this bill");
        }
        BigDecimal amount = invoice.getDiscountAmount();
        invoice.decideDiscount(approve, me.userId());
        invoice.recalculate(invoice.getSubtotal());
        audit.record(me.hospitalId(), me.userId(), approve ? "DISCOUNT_APPROVED" : "DISCOUNT_REJECTED",
                "INVOICE", invoice.getId(), "Rs " + amount);
        return detail(invoice);
    }

    /**
     * Records a payment and issues a receipt. Sending the same request again (same idempotency key),
     * for example after a dropped connection, returns the first result instead of charging twice.
     */
    @Transactional
    public InvoiceDetail pay(UUID invoiceId, PaymentRequest request) {
        CurrentUser me = CurrentUser.get();
        Invoice invoice = invoices.lockByIdAndHospitalId(invoiceId, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Invoice not found"));
        var earlier = payments.findByHospitalIdAndIdempotencyKey(me.hospitalId(), request.idempotencyKey());
        if (earlier.isPresent()) {
            if (!earlier.get().getInvoiceId().equals(invoice.getId())) {
                throw new ConflictException("This payment was already recorded on another bill");
            }
            // A retry must be the same payment; a different amount or mode under the same key is not recorded.
            if (earlier.get().getAmount().compareTo(Invoice.money(request.amount())) != 0
                    || !String.valueOf(earlier.get().getMode()).equals(String.valueOf(request.mode()))) {
                throw new ConflictException("This payment request was already used for a different amount or mode. "
                        + "Reload the bill and enter the payment again.");
            }
            return detail(invoice);
        }
        if (invoice.getDiscountStatus() == DiscountStatus.PENDING) {
            throw new BadRequestException("A discount on this bill is waiting for admin approval");
        }
        cashDesk.assertOpen(me.hospitalId(), me.userId());
        BigDecimal amount = Invoice.money(request.amount());
        BigDecimal balance = invoice.balance();
        if (balance.signum() <= 0) {
            throw new BadRequestException("This bill is already fully paid");
        }
        if (amount.compareTo(balance) > 0) {
            throw new BadRequestException("The amount is more than the balance of Rs " + balance);
        }
        String fy = IndiaTime.financialYear(IndiaTime.today());
        String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(me.hospitalId(), "RCP:" + fy));
        String reference = request.reference() == null || request.reference().isBlank() ? null : request.reference().trim();
        Payment payment = payments.save(new Payment(me.hospitalId(), invoice.getId(), receipt, amount, request.mode(),
                reference, request.idempotencyKey(), me.userId()));
        invoice.addPayment(amount);
        audit.record(me.hospitalId(), me.userId(), "PAYMENT_RECORDED", "INVOICE", invoice.getId(),
                receipt + ": Rs " + amount + " by " + request.mode());
        payments.flush();
        return detail(invoice, payment.getId());
    }

    private Invoice lockEditable(CurrentUser me, UUID invoiceId) {
        Invoice invoice = invoices.lockByIdAndHospitalId(invoiceId, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Invoice not found"));
        if (invoice.getPaidAmount().signum() > 0) {
            throw new BadRequestException("This bill already has a payment, so it can no longer be changed");
        }
        return invoice;
    }

    private void afterLineChange(CurrentUser me, Invoice invoice, String detail) {
        if (invoice.getDiscountStatus() != DiscountStatus.NONE) {
            invoice.clearDiscount();
            detail = detail + "; earlier discount removed";
        }
        invoice.recalculate(subtotal(invoice.getId()));
        audit.record(me.hospitalId(), me.userId(), "INVOICE_CHANGED", "INVOICE", invoice.getId(), detail);
    }

    private BigDecimal subtotal(UUID invoiceId) {
        return lines.findAllByInvoiceIdOrderByCreatedAtAsc(invoiceId).stream()
                .map(InvoiceLine::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Invoice find(UUID hospitalId, UUID id) {
        return invoices.findByIdAndHospitalId(id, hospitalId)
                .orElseThrow(() -> new NotFoundException("Invoice not found"));
    }

    private InvoiceDetail detail(Invoice invoice) {
        return detail(invoice, null);
    }

    @SuppressWarnings("unused")
    private InvoiceDetail detail(Invoice invoice, UUID justPaid) {
        UUID h = invoice.getHospitalId();
        Patient p = patients.findByIdAndHospitalId(invoice.getPatientId(), h).orElseThrow();
        // A walk-in imaging bill has no visit: it is dated the day it was made.
        Appointment a = invoice.getAppointmentId() == null ? null
                : appointments.findByIdAndHospitalId(invoice.getAppointmentId(), h).orElseThrow();
        String doctorName = a == null ? "Imaging (walk-in or referred)"
                : doctors.findByIdAndHospitalId(a.getDoctorId(), h).map(Doctor::getFullName).orElse("");
        Map<UUID, String> userNames = userNames(h);
        List<LineView> lineViews = lines.findAllByInvoiceIdOrderByCreatedAtAsc(invoice.getId()).stream()
                .map(l -> new LineView(l.getId(), l.getLineType(), l.getDescription(), l.getQuantity(),
                        l.getUnitPrice(), l.getAmount()))
                .toList();
        List<PaymentView> paymentViews = payments.findAllByInvoiceIdOrderByReceivedAtAsc(invoice.getId()).stream()
                .map(pm -> new PaymentView(pm.getId(), pm.getReceiptNumber(), pm.getAmount(), pm.getMode(),
                        pm.getReference(), pm.getReceivedAt(), userNames.getOrDefault(pm.getReceivedBy(), "")))
                .toList();
        return new InvoiceDetail(invoice.getId(), invoice.getInvoiceNumber(), invoice.getStatus(), invoice.getCreatedAt(),
                a == null ? null : a.getId(), a == null ? IndiaTime.dateOf(invoice.getCreatedAt()) : a.getAppointmentDate(),
                a == null ? null : a.getVisitType(), doctorName,
                p.getId(), p.fullName(), p.getUhid(), p.getPhone(),
                lineViews, invoice.getSubtotal(), invoice.getDiscountAmount(), invoice.getDiscountStatus(),
                invoice.getDiscountReason(), invoice.getTotalAmount(), invoice.getPaidAmount(), invoice.balance(),
                paymentViews, com.medicore.hms.patient.Abha.formatted(p.getAbhaNumber()));
    }

    private List<InvoiceSummary> summaries(UUID hospitalId, List<Invoice> list) {
        Set<UUID> patientIds = list.stream().map(Invoice::getPatientId).collect(Collectors.toSet());
        Map<UUID, Patient> patientById = patientIds.isEmpty() ? Map.of()
                : patients.findAllByHospitalIdAndIdIn(hospitalId, patientIds).stream()
                .collect(Collectors.toMap(Patient::getId, Function.identity()));
        return list.stream().map(i -> {
            Patient p = patientById.get(i.getPatientId());
            return new InvoiceSummary(i.getId(), i.getInvoiceNumber(), p == null ? "" : p.fullName(),
                    p == null ? "" : p.getUhid(), i.getTotalAmount(), i.getPaidAmount(), i.balance(), i.getStatus(),
                    i.getDiscountStatus(), i.getDiscountAmount(), i.getDiscountReason(), i.getCreatedAt());
        }).toList();
    }

    private Map<UUID, String> userNames(UUID hospitalId) {
        Collection<UserAccount> all = users.findAllByHospitalIdOrderByFullNameAsc(hospitalId);
        return all.stream().collect(Collectors.toMap(UserAccount::getId, UserAccount::getFullName));
    }
}
