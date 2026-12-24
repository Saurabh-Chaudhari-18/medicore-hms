package com.medicore.hms.reporting;

import com.medicore.hms.billing.DiscountStatus;
import com.medicore.hms.billing.InvoiceRepository;
import com.medicore.hms.billing.InvoiceStatus;
import com.medicore.hms.billing.Payment;
import com.medicore.hms.billing.PaymentMode;
import com.medicore.hms.billing.PaymentRepository;
import com.medicore.hms.clinical.ConsultationRepository;
import com.medicore.hms.clinical.ConsultationStatus;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.patient.PatientRepository;
import com.medicore.hms.scheduling.Appointment;
import com.medicore.hms.scheduling.AppointmentRepository;
import com.medicore.hms.scheduling.AppointmentStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Today's figures for the hospital admin, computed live from the day's records (IST). */
@RestController
@RequestMapping("/api/summary")
@PreAuthorize("hasRole('ADMIN')")
public class SummaryController {

    public record TodaySummary(LocalDate date, long registrations, long appointments, long waiting,
                               long inConsultation, long completed, long cancelled, long consultationsFinalized,
                               long invoicesRaised, BigDecimal collections, Map<PaymentMode, BigDecimal> collectionsByMode,
                               BigDecimal outstanding, long pendingDiscounts,
                               // Every counter together: OPD bills, inpatient deposits/payments less refunds, pharmacy
                               // counter sales. Scheme and insurer money arrives by bank and is not counted here.
                               BigDecimal ipdCollections, BigDecimal pharmacyCollections,
                               BigDecimal allCollections, Map<PaymentMode, BigDecimal> allCollectionsByMode) {
    }

    private final PatientRepository patients;
    private final AppointmentRepository appointments;
    private final ConsultationRepository consultations;
    private final InvoiceRepository invoices;
    private final PaymentRepository payments;
    private final JdbcTemplate jdbc;

    public SummaryController(PatientRepository patients, AppointmentRepository appointments,
                             ConsultationRepository consultations, InvoiceRepository invoices,
                             PaymentRepository payments, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.patients = patients;
        this.appointments = appointments;
        this.consultations = consultations;
        this.invoices = invoices;
        this.payments = payments;
    }

    @GetMapping("/today")
    @Transactional(readOnly = true)
    public TodaySummary today() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        Instant from = IndiaTime.startOf(today);
        Instant to = IndiaTime.startOf(today.plusDays(1));

        List<Appointment> day = appointments.findAllByHospitalIdAndAppointmentDate(h, today);
        long cancelled = count(day, AppointmentStatus.CANCELLED);

        Map<PaymentMode, BigDecimal> byMode = new LinkedHashMap<>();
        for (PaymentMode mode : PaymentMode.values()) {
            byMode.put(mode, BigDecimal.ZERO.setScale(2));
        }
        BigDecimal collections = BigDecimal.ZERO.setScale(2);
        for (Payment p : payments.findAllByHospitalIdAndReceivedAtGreaterThanEqualAndReceivedAtLessThan(h, from, to)) {
            byMode.merge(p.getMode(), p.getAmount(), BigDecimal::add);
            collections = collections.add(p.getAmount());
        }
        BigDecimal outstanding = invoices.sumOutstanding(h, InvoiceStatus.PAID);

        Map<PaymentMode, BigDecimal> allByMode = new LinkedHashMap<>(byMode);
        BigDecimal ipd = addByMode(allByMode, """
                SELECT mode, sum(CASE WHEN kind = 'REFUND' THEN -amount ELSE amount END) AS amount FROM ipd_payments
                WHERE hospital_id = ? AND received_at >= ? AND received_at < ? AND kind <> 'INSURER' GROUP BY mode
                """, h, from, to);
        BigDecimal pharmacy = addByMode(allByMode, """
                SELECT payment_mode AS mode, sum(total) AS amount FROM pharmacy_sales
                WHERE hospital_id = ? AND payment_mode IS NOT NULL AND created_at >= ? AND created_at < ? GROUP BY payment_mode
                """, h, from, to);

        return new TodaySummary(today,
                patients.countByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(h, from, to),
                day.size() - cancelled,
                count(day, AppointmentStatus.WAITING),
                count(day, AppointmentStatus.IN_CONSULTATION),
                count(day, AppointmentStatus.COMPLETED),
                cancelled,
                consultations.countByHospitalIdAndStatusAndFinalizedAtGreaterThanEqualAndFinalizedAtLessThan(
                        h, ConsultationStatus.FINALIZED, from, to),
                invoices.countByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(h, from, to),
                collections, byMode,
                outstanding == null ? BigDecimal.ZERO.setScale(2) : outstanding,
                invoices.countByHospitalIdAndDiscountStatus(h, DiscountStatus.PENDING),
                ipd, pharmacy, collections.add(ipd).add(pharmacy), allByMode);
    }

    /** Adds one desk's takings (rows of mode, amount) into the by-mode totals and returns the desk total. */
    private BigDecimal addByMode(Map<PaymentMode, BigDecimal> byMode, String sql, UUID h, Instant from, Instant to) {
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (Map<String, Object> row : jdbc.queryForList(sql, h, Db.ts(from), Db.ts(to))) {
            BigDecimal amount = row.get("amount") == null ? BigDecimal.ZERO : ((BigDecimal) row.get("amount")).setScale(2);
            total = total.add(amount);
            try {
                byMode.merge(PaymentMode.valueOf(String.valueOf(row.get("mode"))), amount, BigDecimal::add);
            } catch (IllegalArgumentException ignored) {
                // A mode the OPD desk does not use; it still counts in the desk total.
            }
        }
        return total;
    }

    private static long count(List<Appointment> day, AppointmentStatus status) {
        return day.stream().filter(a -> a.getStatus() == status).count();
    }
}
