package com.medicore.hms.reporting;

import com.medicore.hms.billing.Invoice;
import com.medicore.hms.billing.InvoiceRepository;
import com.medicore.hms.billing.Payment;
import com.medicore.hms.billing.PaymentMode;
import com.medicore.hms.billing.PaymentRepository;
import com.medicore.hms.clinical.Consultation;
import com.medicore.hms.clinical.ConsultationRepository;
import com.medicore.hms.clinical.ConsultationStatus;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.facility.Doctor;
import com.medicore.hms.facility.DoctorRepository;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The owner's view: visits, revenue, doctors and diagnoses over a period, compared with the period before. */
@RestController
@RequestMapping("/api/reports")
@PreAuthorize("hasRole('ADMIN')")
public class ReportController {

    public record Totals(long visits, long newPatients, BigDecimal revenue, BigDecimal averageBill,
                         long consultations, Double averageWaitMinutes) {
    }

    public record DayPoint(LocalDate date, long visits, long newPatients, BigDecimal revenue) {
    }

    public record ModeShare(PaymentMode mode, BigDecimal amount) {
    }

    public record DoctorLoad(UUID doctorId, String doctorName, String departmentName, long visits, BigDecimal revenue) {
    }

    public record DiagnosisCount(String diagnosis, long count) {
    }

    /** Collections split by where the money came in: OPD bills, inpatient deposits and bills, pharmacy counter. */
    public record StreamShare(String stream, BigDecimal amount) {
    }

    public record Overview(LocalDate from, LocalDate to, int days, Totals totals, Totals previous,
                           List<DayPoint> daily, List<ModeShare> paymentModes, List<DoctorLoad> doctors,
                           List<DiagnosisCount> topDiagnoses, List<StreamShare> streams) {
    }

    private final AppointmentRepository appointments;
    private final PatientRepository patients;
    private final ConsultationRepository consultations;
    private final InvoiceRepository invoices;
    private final PaymentRepository payments;
    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final JdbcTemplate jdbc;

    public ReportController(AppointmentRepository appointments, PatientRepository patients,
                            ConsultationRepository consultations, InvoiceRepository invoices,
                            PaymentRepository payments, DoctorRepository doctors, DepartmentRepository departments,
                            JdbcTemplate jdbc) {
        this.appointments = appointments;
        this.patients = patients;
        this.consultations = consultations;
        this.invoices = invoices;
        this.payments = payments;
        this.doctors = doctors;
        this.departments = departments;
        this.jdbc = jdbc;
    }

    /** The last `days` days up to and including today (IST). */
    @GetMapping("/overview")
    @Transactional(readOnly = true)
    public Overview overview(@RequestParam(name = "days", defaultValue = "30") int days) {
        int span = Math.max(7, Math.min(180, days));
        UUID h = CurrentUser.get().hospitalId();
        LocalDate to = IndiaTime.today();
        LocalDate from = to.minusDays(span - 1L);

        Period current = load(h, from, to);
        Period before = load(h, from.minusDays(span), from.minusDays(1));

        Map<LocalDate, long[]> counts = new LinkedHashMap<>();
        Map<LocalDate, BigDecimal> revenueByDay = new HashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            counts.put(d, new long[2]);
            revenueByDay.put(d, zero());
        }
        current.visits.forEach(a -> counts.get(a.getAppointmentDate())[0]++);
        current.newPatientDates.forEach(d -> {
            long[] c = counts.get(d);
            if (c != null) c[1]++;
        });
        current.payments.forEach(p -> revenueByDay.merge(IndiaTime.dateOf(p.getReceivedAt()), p.getAmount(), BigDecimal::add));
        List<Object[]> otherNow = otherCollections(h, from, to);
        List<Object[]> otherBefore = otherCollections(h, from.minusDays(span), from.minusDays(1));
        for (Object[] row : otherNow) {
            revenueByDay.merge((LocalDate) row[0], (BigDecimal) row[3], BigDecimal::add);
        }
        List<DayPoint> daily = counts.entrySet().stream()
                .map(e -> new DayPoint(e.getKey(), e.getValue()[0], e.getValue()[1], revenueByDay.get(e.getKey())))
                .toList();

        Map<PaymentMode, BigDecimal> byMode = new LinkedHashMap<>();
        for (PaymentMode m : PaymentMode.values()) {
            byMode.put(m, zero());
        }
        current.payments.forEach(p -> byMode.merge(p.getMode(), p.getAmount(), BigDecimal::add));
        for (Object[] row : otherNow) {
            byMode.merge(PaymentMode.valueOf((String) row[2]), (BigDecimal) row[3], BigDecimal::add);
        }
        List<ModeShare> modes = byMode.entrySet().stream().map(e -> new ModeShare(e.getKey(), e.getValue())).toList();

        Map<String, BigDecimal> streams = new LinkedHashMap<>();
        streams.put("OPD", current.payments.stream().map(Payment::getAmount).reduce(zero(), BigDecimal::add));
        streams.put("IPD", zero());
        streams.put("PHARMACY", zero());
        for (Object[] row : otherNow) {
            streams.merge((String) row[1], (BigDecimal) row[3], BigDecimal::add);
        }
        return new Overview(from, to, span, withOther(totals(current), otherNow), withOther(totals(before), otherBefore),
                daily, modes, doctorLoad(h, current), topDiagnoses(current.consultations),
                streams.entrySet().stream().map(e -> new StreamShare(e.getKey(), e.getValue())).toList());
    }

    /**
     * Inpatient payments and paid pharmacy sales per IST day: {date, stream, mode, amount}. Money from patients
     * only; scheme and insurer settlements arrive by bank and are shown on the claims card instead.
     */
    private List<Object[]> otherCollections(UUID h, LocalDate from, LocalDate to) {
        java.time.OffsetDateTime fromTs = IndiaTime.startOf(from).atOffset(java.time.ZoneOffset.UTC);
        java.time.OffsetDateTime toTs = IndiaTime.startOf(to.plusDays(1)).atOffset(java.time.ZoneOffset.UTC);
        return jdbc.query("""
                SELECT (received_at AT TIME ZONE 'Asia/Kolkata')::date AS day, 'IPD' AS stream, mode,
                       sum(CASE WHEN kind = 'REFUND' THEN -amount ELSE amount END) AS amount
                FROM ipd_payments WHERE hospital_id = ? AND kind <> 'INSURER' AND received_at >= ? AND received_at < ? GROUP BY 1, 3
                UNION ALL
                SELECT (created_at AT TIME ZONE 'Asia/Kolkata')::date, 'PHARMACY', payment_mode, sum(total)
                FROM pharmacy_sales WHERE hospital_id = ? AND payment_mode IS NOT NULL AND created_at >= ? AND created_at < ?
                GROUP BY 1, 3
                """, (rs, i) -> new Object[]{rs.getObject("day", LocalDate.class), rs.getString("stream"), rs.getString("mode"),
                rs.getBigDecimal("amount")}, h, fromTs, toTs, h, fromTs, toTs);
    }

    private static Totals withOther(Totals t, List<Object[]> other) {
        BigDecimal extra = other.stream().map(r -> (BigDecimal) r[3]).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Totals(t.visits(), t.newPatients(), t.revenue().add(extra), t.averageBill(), t.consultations(),
                t.averageWaitMinutes());
    }

    /** Everything one period needs, loaded once. */
    private record Period(List<Appointment> visits, List<LocalDate> newPatientDates, List<Payment> payments,
                          List<Consultation> consultations, List<Invoice> invoices, Map<UUID, Appointment> visitById) {
    }

    private Period load(UUID h, LocalDate from, LocalDate to) {
        Instant fromI = IndiaTime.startOf(from);
        Instant toI = IndiaTime.startOf(to.plusDays(1));
        List<Appointment> visits = appointments.findAllByHospitalIdAndAppointmentDateBetween(h, from, to).stream()
                .filter(a -> a.getStatus() != AppointmentStatus.CANCELLED)
                .toList();
        List<LocalDate> newPatientDates = patients
                .findAllByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(h, fromI, toI).stream()
                .map(p -> IndiaTime.dateOf(p.getCreatedAt()))
                .toList();
        return new Period(visits, newPatientDates,
                payments.findAllByHospitalIdAndReceivedAtGreaterThanEqualAndReceivedAtLessThan(h, fromI, toI),
                consultations.findAllByHospitalIdAndStatusAndFinalizedAtGreaterThanEqualAndFinalizedAtLessThan(
                        h, ConsultationStatus.FINALIZED, fromI, toI),
                invoices.findAllByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtDesc(h, fromI, toI),
                visits.stream().collect(Collectors.toMap(Appointment::getId, Function.identity())));
    }

    private Totals totals(Period p) {
        BigDecimal revenue = p.payments.stream().map(Payment::getAmount).reduce(zero(), BigDecimal::add);
        BigDecimal billed = p.invoices.stream().map(Invoice::getTotalAmount).reduce(zero(), BigDecimal::add);
        BigDecimal averageBill = p.invoices.isEmpty() ? zero()
                : billed.divide(BigDecimal.valueOf(p.invoices.size()), 2, RoundingMode.HALF_UP);
        // Waiting time: from check-in at reception to the doctor opening the consultation.
        List<Long> waits = new ArrayList<>();
        for (Consultation c : p.consultations) {
            Appointment a = p.visitById.get(c.getAppointmentId());
            if (a != null && a.getCheckedInAt() != null) {
                long minutes = Duration.between(a.getCheckedInAt(), c.getCreatedAt()).toMinutes();
                if (minutes >= 0 && minutes <= 300) {
                    waits.add(minutes);
                }
            }
        }
        Double averageWait = waits.isEmpty() ? null
                : Math.round(waits.stream().mapToLong(Long::longValue).average().orElse(0) * 10) / 10.0;
        return new Totals(p.visits.size(), p.newPatientDates.size(), revenue, averageBill, p.consultations.size(), averageWait);
    }

    private List<DoctorLoad> doctorLoad(UUID h, Period p) {
        Map<UUID, Doctor> doctorById = doctors.findAllByHospitalIdOrderByFullNameAsc(h).stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<UUID, String> deptNames = departments.findAllByHospitalIdOrderByNameAsc(h).stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (x, y) -> x));
        Map<UUID, Long> visitsByDoctor = p.visits.stream()
                .collect(Collectors.groupingBy(Appointment::getDoctorId, Collectors.counting()));

        // Revenue follows the payment to its bill, and the bill to the visit's doctor.
        Set<UUID> invoiceIds = p.payments.stream().map(Payment::getInvoiceId).collect(Collectors.toSet());
        Map<UUID, Invoice> invoiceById = invoices.findAllById(invoiceIds).stream()
                .collect(Collectors.toMap(Invoice::getId, Function.identity()));
        // A walk-in imaging bill has no visit, so no doctor's share.
        Set<UUID> appointmentIds = invoiceById.values().stream().map(Invoice::getAppointmentId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, UUID> doctorOfAppointment = appointments.findAllById(appointmentIds).stream()
                .collect(Collectors.toMap(Appointment::getId, Appointment::getDoctorId));
        Map<UUID, BigDecimal> revenueByDoctor = new HashMap<>();
        for (Payment pay : p.payments) {
            Invoice inv = invoiceById.get(pay.getInvoiceId());
            UUID doctorId = inv == null ? null : doctorOfAppointment.get(inv.getAppointmentId());
            if (doctorId != null) {
                revenueByDoctor.merge(doctorId, pay.getAmount(), BigDecimal::add);
            }
        }
        return doctorById.values().stream()
                .filter(d -> d.isActive() || visitsByDoctor.containsKey(d.getId()))
                .map(d -> new DoctorLoad(d.getId(), d.getFullName(), deptNames.getOrDefault(d.getDepartmentId(), ""),
                        visitsByDoctor.getOrDefault(d.getId(), 0L), revenueByDoctor.getOrDefault(d.getId(), zero())))
                .sorted(Comparator.comparingLong(DoctorLoad::visits).reversed())
                .toList();
    }

    private List<DiagnosisCount> topDiagnoses(List<Consultation> list) {
        Map<String, String> display = new HashMap<>();
        Map<String, Long> counts = new HashMap<>();
        for (Consultation c : list) {
            if (c.getDiagnosis() == null || c.getDiagnosis().isBlank()) continue;
            String text = c.getDiagnosis().trim();
            String key = text.toLowerCase();
            display.putIfAbsent(key, Character.toUpperCase(text.charAt(0)) + text.substring(1));
            counts.merge(key, 1L, Long::sum);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(8)
                .map(e -> new DiagnosisCount(display.get(e.getKey()), e.getValue()))
                .toList();
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }
}
