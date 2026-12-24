package com.medicore.hms.ipd;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.cashdesk.CashDeskService;
import com.medicore.hms.claims.ClaimCoverage;
import com.medicore.hms.claims.ClaimCoverage.PayerShare;
import com.medicore.hms.claims.PayerService;
import com.medicore.hms.claims.PayerService.PayerRequest;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Inpatients: the bed board, admissions, ward rounds, the running bill and discharge.
 * Written with plain SQL; every statement is scoped by hospital_id.
 */
@Service
public class IpdService {

    // ------------------------------------------------------------------ requests

    public record DepositRequest(@NotNull @DecimalMin("1") @jakarta.validation.constraints.DecimalMax("9999999.99") @Digits(integer = 7, fraction = 2) BigDecimal amount,
                                 @NotBlank @Pattern(regexp = "CASH|UPI|CARD") String mode,
                                 @Size(max = 100) String reference,
                                 @NotBlank @Size(max = 64) String idempotencyKey) {
    }

    public record AdmitRequest(@NotNull UUID patientId, @NotNull UUID doctorId, @NotNull UUID bedId,
                               @NotBlank @Size(max = 500) String reason,
                               @Size(max = 300) String provisionalDiagnosis,
                               @Size(max = 150) String attendantName,
                               @Pattern(regexp = "^$|[6-9][0-9]{9}") String attendantPhone,
                               @Valid DepositRequest deposit,
                               @Valid PayerRequest payer) {
    }

    public record TransferRequest(@NotNull UUID bedId) {
    }

    public record NoteRequest(@Size(max = 4000) String note,
                              @DecimalMin("30.0") @DecimalMax("45.0") BigDecimal temperatureC,
                              @Min(20) @Max(250) Integer pulse,
                              @Min(50) @Max(260) Integer bpSystolic,
                              @Min(30) @Max(160) Integer bpDiastolic,
                              @Min(50) @Max(100) Integer spo2) {
    }

    public record ChargeRequest(UUID serviceId,
                                @Size(max = 200) String description,
                                @Pattern(regexp = "SERVICE|PROCEDURE") String category,
                                @Min(1) @Max(100) int quantity,
                                @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal unitPrice) {
    }

    public record PaymentRequest(@NotBlank @Pattern(regexp = "DEPOSIT|PAYMENT|REFUND") String kind,
                                 @NotNull @DecimalMin("1") @jakarta.validation.constraints.DecimalMax("9999999.99") @Digits(integer = 7, fraction = 2) BigDecimal amount,
                                 @NotBlank @Pattern(regexp = "CASH|UPI|CARD") String mode,
                                 @Size(max = 100) String reference,
                                 @NotBlank @Size(max = 64) String idempotencyKey) {
    }

    public record DischargeRequest(@NotBlank @Size(max = 300) String finalDiagnosis,
                                   @NotBlank @Size(max = 6000) String courseInHospital,
                                   @NotBlank @Size(max = 6000) String dischargeAdvice,
                                   @NotBlank @Size(max = 100) String conditionAtDischarge,
                                   LocalDate followUpDate) {
    }

    public record BedStatusRequest(@NotBlank @Pattern(regexp = "FREE|CLEANING|BLOCKED") String status) {
    }

    // ------------------------------------------------------------------ views

    public record BedTile(UUID bedId, String code, String status, UUID admissionId, String admissionNumber,
                          UUID patientId, String patientName, String uhid, Integer age, String gender,
                          String doctorName, Instant admittedAt, Long daysAdmitted) {
    }

    public record WardBoard(UUID wardId, String name, String wardType, BigDecimal dailyRate, String floor,
                            List<BedTile> beds) {
    }

    public record Board(int totalBeds, int occupied, int free, int cleaning, int blocked,
                        int admittedToday, int dischargedToday, List<WardBoard> wards) {
    }

    public record AdmissionSummary(UUID id, String admissionNumber, String status, UUID patientId, String patientName,
                                   String uhid, int age, String gender, String doctorName, String departmentName,
                                   String bedCode, String wardName, Instant admittedAt, Instant dischargedAt,
                                   String reason, long days) {
    }

    public record StayView(String bedCode, String wardName, BigDecimal dailyRate, Instant fromAt, Instant toAt,
                           long days, BigDecimal amount) {
    }

    public record NoteView(UUID id, String kind, String authorName, String note, BigDecimal temperatureC,
                           Integer pulse, Integer bpSystolic, Integer bpDiastolic, Integer spo2, Instant createdAt) {
    }

    public record ChargeView(UUID id, String category, String description, int quantity, BigDecimal unitPrice,
                             BigDecimal amount, Instant createdAt) {
    }

    public record PaymentView(UUID id, String receiptNumber, String kind, BigDecimal amount, String mode,
                              String reference, String receivedByName, Instant receivedAt) {
    }

    /**
     * paid and balance are the patient's: deposits and payments less refunds, against the patient's share.
     * payer splits the total between the scheme, insurer or company and the patient (all of it for self pay).
     */
    public record Bill(List<StayView> stays, List<ChargeView> charges, List<PaymentView> payments,
                       BigDecimal bedTotal, Map<String, BigDecimal> byCategory, BigDecimal total,
                       BigDecimal paid, BigDecimal balance, PayerShare payer) {
    }

    public record Discharge(String finalDiagnosis, String courseInHospital, String dischargeAdvice,
                            String conditionAtDischarge, LocalDate followUpDate, String dischargedByName) {
    }

    public record AdmissionDetail(AdmissionSummary admission, UUID bedId, UUID doctorId, String doctorQualification,
                                  String doctorRegistration, String provisionalDiagnosis, String attendantName,
                                  String attendantPhone, String patientPhone, String allergies, String bloodGroup,
                                  List<StayView> stays, List<NoteView> notes, Bill bill, Discharge discharge,
                                  boolean canSeeNotes, boolean canSeeBill) {
    }

    private static final Set<Role> NOTE_ROLES = Set.of(Role.DOCTOR, Role.NURSE);
    private static final Set<Role> BILL_ROLES = Set.of(Role.ADMIN, Role.CASHIER, Role.RECEPTIONIST);

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final ClaimCoverage coverage;
    private final CashDeskService cashDesk;
    private final PayerService payers;

    public IpdService(JdbcTemplate jdbc, CounterService counters, AuditService audit, ClaimCoverage coverage,
                      CashDeskService cashDesk, PayerService payers) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.coverage = coverage;
        this.cashDesk = cashDesk;
        this.payers = payers;
    }

    // ------------------------------------------------------------------ board

    @Transactional(readOnly = true)
    public Board board() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        Instant now = Instant.now();
        Map<UUID, WardBoard> wards = new LinkedHashMap<>();
        jdbc.query("""
                SELECT w.id AS ward_id, w.name AS ward_name, w.ward_type, w.daily_rate, w.floor,
                       b.id AS bed_id, b.code, b.status, a.id AS adm_id, a.admission_number, a.admitted_at,
                       p.id AS patient_id, p.first_name || ' ' || p.last_name AS patient_name, p.uhid,
                       p.date_of_birth, p.gender, d.full_name AS doctor_name
                FROM wards w
                JOIN beds b ON b.ward_id = w.id AND b.hospital_id = w.hospital_id
                LEFT JOIN admissions a ON a.id = b.current_admission_id AND a.hospital_id = w.hospital_id
                LEFT JOIN patients p ON p.id = a.patient_id
                LEFT JOIN doctors d ON d.id = a.doctor_id
                WHERE w.hospital_id = ?
                ORDER BY w.sort_order, w.name, b.sort_order, b.code
                """, rs -> {
            UUID wardId = Db.uuid(rs, "ward_id");
            WardBoard ward = wards.computeIfAbsent(wardId, id -> {
                try {
                    return new WardBoard(id, rs.getString("ward_name"), rs.getString("ward_type"),
                            Db.money(rs, "daily_rate"), rs.getString("floor"), new ArrayList<>());
                } catch (java.sql.SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
            UUID admissionId = Db.uuid(rs, "adm_id");
            Instant admittedAt = Db.instant(rs, "admitted_at");
            LocalDate dob = Db.date(rs, "date_of_birth");
            ward.beds().add(new BedTile(Db.uuid(rs, "bed_id"), rs.getString("code"), rs.getString("status"),
                    admissionId, rs.getString("admission_number"), Db.uuid(rs, "patient_id"),
                    rs.getString("patient_name"), rs.getString("uhid"),
                    dob == null ? null : Db.ageOn(dob, today), rs.getString("gender"), rs.getString("doctor_name"),
                    admittedAt, admittedAt == null ? null : dayCount(admittedAt, now)));
        }, h);

        int total = 0, occupied = 0, free = 0, cleaning = 0, blocked = 0;
        for (WardBoard w : wards.values()) {
            for (BedTile b : w.beds()) {
                total++;
                switch (b.status()) {
                    case "OCCUPIED" -> occupied++;
                    case "FREE" -> free++;
                    case "CLEANING" -> cleaning++;
                    default -> blocked++;
                }
            }
        }
        Instant dayStart = IndiaTime.startOf(today);
        Integer admittedToday = jdbc.queryForObject(
                "SELECT count(*) FROM admissions WHERE hospital_id = ? AND admitted_at >= ?", Integer.class, h, Db.ts(dayStart));
        Integer dischargedToday = jdbc.queryForObject(
                "SELECT count(*) FROM admissions WHERE hospital_id = ? AND discharged_at >= ?", Integer.class, h, Db.ts(dayStart));
        return new Board(total, occupied, free, cleaning, blocked, admittedToday == null ? 0 : admittedToday,
                dischargedToday == null ? 0 : dischargedToday, new ArrayList<>(wards.values()));
    }

    @Transactional
    public void setBedStatus(UUID bedId, BedStatusRequest request) {
        CurrentUser me = CurrentUser.get();
        Map<String, Object> bed = lockBed(me.hospitalId(), bedId);
        if ("OCCUPIED".equals(bed.get("status"))) {
            throw new BadRequestException("This bed has a patient in it. Transfer or discharge the patient first.");
        }
        jdbc.update("UPDATE beds SET status = ? WHERE id = ? AND hospital_id = ?", request.status(), bedId, me.hospitalId());
        audit.record(me.hospitalId(), me.userId(), "BED_STATUS_CHANGED", "BED", bedId, bed.get("code") + " " + request.status());
    }

    // ------------------------------------------------------------------ admissions

    @Transactional(readOnly = true)
    public List<AdmissionSummary> list(String status, UUID patientId) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder(SUMMARY_SQL).append(" WHERE a.hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (patientId != null) {
            sql.append(" AND a.patient_id = ?");
            args.add(patientId);
        } else if ("DISCHARGED".equals(status)) {
            sql.append(" AND a.status = 'DISCHARGED' AND a.discharged_at >= ?");
            args.add(Db.ts(Instant.now().minus(Duration.ofDays(30))));
        } else {
            sql.append(" AND a.status = 'ADMITTED'");
        }
        sql.append(" ORDER BY a.admitted_at DESC LIMIT 300");
        return jdbc.query(sql.toString(), (rs, i) -> summary(rs), args.toArray());
    }

    @Transactional
    public AdmissionDetail admit(AdmitRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        // Doctors may admit, but money and payer details belong to the desks that close a cash day.
        boolean desk = me.role() == Role.ADMIN || me.role() == Role.RECEPTIONIST || me.role() == Role.CASHIER;
        if (!desk && (r.deposit() != null || (r.payer() != null && !"SELF".equals(r.payer().payerType())))) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Deposits and who pays are recorded by reception or the cash counter");
        }
        Integer patientOk = jdbc.queryForObject("SELECT count(*) FROM patients WHERE id = ? AND hospital_id = ?",
                Integer.class, r.patientId(), h);
        if (patientOk == null || patientOk == 0) {
            throw new NotFoundException("Patient not found");
        }
        Integer doctorOk = jdbc.queryForObject("SELECT count(*) FROM doctors WHERE id = ? AND hospital_id = ? AND active",
                Integer.class, r.doctorId(), h);
        if (doctorOk == null || doctorOk == 0) {
            throw new BadRequestException("Choose an active doctor");
        }
        // One admission at a time per patient; the advisory lock stops two desks admitting the same person at once.
        counters.lock("admit:" + r.patientId());
        Integer open = jdbc.queryForObject(
                "SELECT count(*) FROM admissions WHERE hospital_id = ? AND patient_id = ? AND status = 'ADMITTED'",
                Integer.class, h, r.patientId());
        if (open != null && open > 0) {
            throw new ConflictException("This patient is already admitted");
        }
        Map<String, Object> bed = lockBed(h, r.bedId());
        if (!"FREE".equals(bed.get("status"))) {
            throw new ConflictException("Bed " + bed.get("code") + " is not free. Pick another bed.");
        }
        Instant now = Instant.now();
        String fy = IndiaTime.financialYear(IndiaTime.today());
        String number = "ADM/" + fy + "/" + String.format("%06d", counters.next(h, "ADM:" + fy));
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO admissions (id, hospital_id, admission_number, patient_id, doctor_id, bed_id, admitted_at,
                    reason, provisional_diagnosis, attendant_name, attendant_phone, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, r.patientId(), r.doctorId(), r.bedId(), Db.ts(now), r.reason().trim(),
                blankToNull(r.provisionalDiagnosis()), blankToNull(r.attendantName()), blankToNull(r.attendantPhone()),
                me.userId());
        startStay(h, id, r.bedId(), (BigDecimal) bed.get("daily_rate"), now);
        jdbc.update("UPDATE beds SET status = 'OCCUPIED', current_admission_id = ? WHERE id = ? AND hospital_id = ?",
                id, r.bedId(), h);
        audit.record(h, me.userId(), "PATIENT_ADMITTED", "ADMISSION", id, number + " to bed " + bed.get("code"));
        if (r.payer() != null && !"SELF".equals(r.payer().payerType())) {
            payers.apply(h, me.userId(), id, r.payer(), now);
        }
        if (r.deposit() != null) {
            DepositRequest d = r.deposit();
            recordPayment(me, id, new PaymentRequest("DEPOSIT", d.amount(), d.mode(), d.reference(), d.idempotencyKey()));
        }
        return detail(id);
    }

    @Transactional(readOnly = true)
    public AdmissionDetail detail(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT a.bed_id, a.doctor_id, a.provisional_diagnosis, a.attendant_name, a.attendant_phone,
                       a.final_diagnosis, a.course_in_hospital, a.discharge_advice, a.condition_at_discharge,
                       a.follow_up_date, u.full_name AS discharged_by_name, p.phone, p.allergies, p.blood_group,
                       d.qualification, d.registration_number
                FROM admissions a JOIN patients p ON p.id = a.patient_id JOIN doctors d ON d.id = a.doctor_id
                LEFT JOIN user_accounts u ON u.id = a.discharged_by
                WHERE a.id = ? AND a.hospital_id = ?
                """, id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Admission not found");
        }
        Map<String, Object> row = rows.get(0);
        AdmissionSummary summary = jdbc.queryForObject(SUMMARY_SQL + " WHERE a.id = ? AND a.hospital_id = ?",
                (rs, i) -> summary(rs), id, h);
        boolean canSeeNotes = NOTE_ROLES.contains(me.role());
        boolean canSeeBill = BILL_ROLES.contains(me.role());
        boolean canSeeDischarge = me.role() != Role.CASHIER;
        Bill bill = canSeeBill ? bill(h, id) : null;
        Discharge discharge = canSeeDischarge && row.get("final_diagnosis") != null
                ? new Discharge((String) row.get("final_diagnosis"), (String) row.get("course_in_hospital"),
                (String) row.get("discharge_advice"), (String) row.get("condition_at_discharge"),
                toLocalDate(row.get("follow_up_date")), (String) row.get("discharged_by_name"))
                : null;
        return new AdmissionDetail(summary, (UUID) row.get("bed_id"), (UUID) row.get("doctor_id"),
                (String) row.get("qualification"), (String) row.get("registration_number"),
                canSeeDischarge ? (String) row.get("provisional_diagnosis") : null,
                (String) row.get("attendant_name"), (String) row.get("attendant_phone"), (String) row.get("phone"),
                (String) row.get("allergies"), (String) row.get("blood_group"), stays(h, id),
                canSeeNotes ? notes(h, id) : List.of(), bill, discharge, canSeeNotes, canSeeBill);
    }

    @Transactional
    public AdmissionDetail transfer(UUID id, TransferRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> adm = lockOpenAdmission(h, id);
        UUID fromBed = (UUID) adm.get("bed_id");
        if (fromBed.equals(r.bedId())) {
            throw new BadRequestException("The patient is already in this bed");
        }
        Map<String, Object> target = lockBed(h, r.bedId());
        if (!"FREE".equals(target.get("status"))) {
            throw new ConflictException("Bed " + target.get("code") + " is not free. Pick another bed.");
        }
        Instant now = Instant.now();
        jdbc.update("UPDATE bed_stays SET to_at = ? WHERE admission_id = ? AND hospital_id = ? AND to_at IS NULL",
                Db.ts(now), id, h);
        startStay(h, id, r.bedId(), (BigDecimal) target.get("daily_rate"), now);
        jdbc.update("UPDATE beds SET status = 'CLEANING', current_admission_id = NULL WHERE id = ? AND hospital_id = ?", fromBed, h);
        jdbc.update("UPDATE beds SET status = 'OCCUPIED', current_admission_id = ? WHERE id = ? AND hospital_id = ?", id, r.bedId(), h);
        jdbc.update("UPDATE admissions SET bed_id = ?, version = version + 1 WHERE id = ? AND hospital_id = ?", r.bedId(), id, h);
        audit.record(h, me.userId(), "PATIENT_TRANSFERRED", "ADMISSION", id, "To bed " + target.get("code"));
        return detail(id);
    }

    @Transactional
    public AdmissionDetail addNote(UUID id, NoteRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> adm = lockOpenAdmission(h, id);
        boolean hasVitals = r.temperatureC() != null || r.pulse() != null || r.bpSystolic() != null || r.spo2() != null;
        if ((r.note() == null || r.note().isBlank()) && !hasVitals) {
            throw new BadRequestException("Write a note or record at least one vital sign");
        }
        String kind = me.role() == Role.DOCTOR ? "DOCTOR_ROUND" : "NURSING";
        jdbc.update("""
                INSERT INTO ipd_notes (id, hospital_id, admission_id, kind, author_id, note, temperature_c, pulse,
                    bp_systolic, bp_diastolic, spo2, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, id, kind, me.userId(), blankToNull(r.note()), r.temperatureC(), r.pulse(),
                r.bpSystolic(), r.bpDiastolic(), r.spo2(), Db.ts(Instant.now()));
        if (me.role() == Role.DOCTOR) {
            chargeDoctorVisit(h, me, id, (UUID) adm.get("doctor_id"));
        }
        audit.record(h, me.userId(), kind.equals("DOCTOR_ROUND") ? "IPD_ROUND_RECORDED" : "NURSING_NOTE_RECORDED",
                "ADMISSION", id, null);
        return detail(id);
    }

    /** One doctor-visit charge per admission per day, at the visiting doctor's follow-up fee. */
    private void chargeDoctorVisit(UUID h, CurrentUser me, UUID admissionId, UUID treatingDoctorId) {
        List<Map<String, Object>> doctor = jdbc.queryForList(
                "SELECT id, full_name, fee_follow_up FROM doctors WHERE user_id = ? AND hospital_id = ?", me.userId(), h);
        if (doctor.isEmpty()) {
            return;
        }
        Instant dayStart = IndiaTime.startOf(IndiaTime.today());
        Integer already = jdbc.queryForObject("""
                SELECT count(*) FROM ipd_charges WHERE hospital_id = ? AND admission_id = ? AND category = 'DOCTOR_VISIT'
                  AND source_id = ? AND created_at >= ?
                """, Integer.class, h, admissionId, doctor.get(0).get("id"), Db.ts(dayStart));
        if (already != null && already > 0) {
            return;
        }
        BigDecimal fee = (BigDecimal) doctor.get(0).get("fee_follow_up");
        insertCharge(h, admissionId, "DOCTOR_VISIT", "Doctor visit, " + doctor.get(0).get("full_name"), 1, fee,
                (UUID) doctor.get(0).get("id"), me.userId(), Instant.now());
    }

    @Transactional
    public AdmissionDetail addCharge(UUID id, ChargeRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        // The final bill (and any claim sent on it) must not change after the patient has gone home.
        lockOpenAdmission(h, id);
        String description;
        BigDecimal price;
        String category;
        UUID source = null;
        if (r.serviceId() != null) {
            List<Map<String, Object>> svc = jdbc.queryForList(
                    "SELECT name, price FROM service_items WHERE id = ? AND hospital_id = ? AND active", r.serviceId(), h);
            if (svc.isEmpty()) {
                throw new NotFoundException("Service not found");
            }
            description = (String) svc.get(0).get("name");
            price = (BigDecimal) svc.get(0).get("price");
            category = r.category() == null ? "SERVICE" : r.category();
            source = r.serviceId();
        } else {
            if (r.description() == null || r.description().isBlank() || r.unitPrice() == null) {
                throw new BadRequestException("Choose a service, or enter a description and a price");
            }
            if (me.role() != Role.ADMIN) {
                throw new BadRequestException("Only an admin can add a charge that is not in the service list");
            }
            description = r.description().trim();
            price = r.unitPrice();
            category = r.category() == null ? "PROCEDURE" : r.category();
        }
        int quantity = Math.max(1, r.quantity());
        insertCharge(h, id, category, description, quantity, price, source, me.userId(), Instant.now());
        audit.record(h, me.userId(), "IPD_CHARGE_ADDED", "ADMISSION", id, description + " x" + quantity);
        return detail(id);
    }

    /** Used by the lab and pharmacy modules to put their items on an inpatient's bill. */
    @Transactional
    public void chargeFromModule(UUID hospitalId, UUID admissionId, String category, String description, int quantity,
                                 BigDecimal unitPrice, UUID sourceId, UUID userId) {
        lockAdmission(hospitalId, admissionId);
        insertCharge(hospitalId, admissionId, category, description, quantity, unitPrice, sourceId, userId, Instant.now());
    }

    @Transactional
    public AdmissionDetail recordPayment(UUID id, PaymentRequest r) {
        return recordPayment(CurrentUser.get(), id, r);
    }

    private AdmissionDetail recordPayment(CurrentUser me, UUID id, PaymentRequest r) {
        UUID h = me.hospitalId();
        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT admission_id, kind, amount, mode FROM ipd_payments WHERE hospital_id = ? AND idempotency_key = ?",
                h, r.idempotencyKey());
        if (!existing.isEmpty()) {
            Map<String, Object> e = existing.get(0);
            if (!e.get("admission_id").equals(id)) {
                throw new ConflictException("This payment was already recorded on another admission");
            }
            // A retry must be the same payment; a different kind, amount or mode under the same key is not recorded.
            if (!r.kind().equals(e.get("kind")) || !String.valueOf(r.mode()).equals(String.valueOf(e.get("mode")))
                    || ((BigDecimal) e.get("amount")).compareTo(r.amount().setScale(2, java.math.RoundingMode.HALF_UP)) != 0) {
                throw new ConflictException("This payment request was already used for a different payment. "
                        + "Reload the admission and enter it again.");
            }
            return detail(id);
        }
        lockAdmission(h, id);
        cashDesk.assertOpen(h, me.userId());
        if ("PAYMENT".equals(r.kind())) {
            Bill bill = bill(h, id);
            if (bill.balance().signum() <= 0) {
                throw new BadRequestException("Nothing is due on this bill");
            }
            if (r.amount().compareTo(bill.balance()) > 0) {
                throw new BadRequestException("The payment is more than the balance due (₹" + bill.balance() + ")");
            }
        }
        if ("REFUND".equals(r.kind())) {
            // Reception takes deposits; only the cashier or the admin hands money back.
            if (me.role() != Role.ADMIN && me.role() != Role.CASHIER) {
                throw new org.springframework.security.access.AccessDeniedException("Only the cashier or the admin can give a refund");
            }
            Map<String, Object> adm = jdbc.queryForMap("SELECT status FROM admissions WHERE id = ?", id);
            if (!"DISCHARGED".equals(adm.get("status"))) {
                throw new BadRequestException("Refund the extra deposit after the patient is discharged");
            }
            String wait = coverage.refundBlockedReason(h, id);
            if (wait != null) {
                throw new BadRequestException(wait);
            }
            // A refund that exists only because an insurer or scheme approval was recorded needs a second person:
            // whoever recorded the approval cannot also hand out the money (the admin can).
            if (me.role() != Role.ADMIN && coverage.recordedApproval(h, id, me.userId())) {
                throw new org.springframework.security.access.AccessDeniedException("You recorded the payer's approval on this stay, "
                        + "so another cashier or the admin must give this refund.");
            }
            BigDecimal owed = bill(h, id).balance().negate();
            if (owed.signum() <= 0) {
                throw new BadRequestException("No refund is due on this bill");
            }
            if (r.amount().compareTo(owed) > 0) {
                throw new BadRequestException("The refund is more than the amount due back (₹" + owed + ")");
            }
        }
        String fy = IndiaTime.financialYear(IndiaTime.today());
        String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(h, "RCP:" + fy));
        UUID paymentId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ipd_payments (id, hospital_id, admission_id, receipt_number, kind, amount, mode, reference,
                    idempotency_key, received_by, received_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, paymentId, h, id, receipt, r.kind(), r.amount().setScale(2, RoundingMode.HALF_UP), r.mode(),
                blankToNull(r.reference()), r.idempotencyKey(), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), switch (r.kind()) {
                    case "DEPOSIT" -> "IPD_DEPOSIT_RECORDED";
                    case "REFUND" -> "IPD_REFUND_RECORDED";
                    default -> "IPD_PAYMENT_RECORDED";
                },
                "ADMISSION", id, receipt + " " + r.mode() + " " + r.amount());
        return detail(id);
    }

    /**
     * Money from the scheme, insurer or company against an approved claim, received by bank transfer. Recorded
     * from the claim screen with its own receipt; it does not go through a cashier's drawer.
     */
    @Transactional
    public UUID recordInsurerPayment(UUID h, UUID userId, UUID admissionId, UUID claimId, BigDecimal amount,
                                     String reference, Instant receivedAt) {
        lockAdmission(h, admissionId);
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(receivedAt));
        String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(h, "RCP:" + fy));
        UUID paymentId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ipd_payments (id, hospital_id, admission_id, receipt_number, kind, amount, mode, reference,
                    idempotency_key, received_by, received_at, claim_id)
                VALUES (?, ?, ?, ?, 'INSURER', ?, 'BANK', ?, ?, ?, ?, ?)
                """, paymentId, h, admissionId, receipt, amount.setScale(2, RoundingMode.HALF_UP), blankToNull(reference),
                "claim-" + claimId, userId, Db.ts(receivedAt), claimId);
        audit.record(h, userId, "IPD_INSURER_PAYMENT_RECORDED", "ADMISSION", admissionId, receipt + " BANK " + amount);
        return paymentId;
    }

    @Transactional
    public AdmissionDetail discharge(UUID id, DischargeRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> adm = lockOpenAdmission(h, id);
        if (r.followUpDate() != null && r.followUpDate().isBefore(IndiaTime.today())) {
            throw new BadRequestException("The follow-up date cannot be in the past");
        }
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE admissions SET status = 'DISCHARGED', discharged_at = ?, final_diagnosis = ?, course_in_hospital = ?,
                    discharge_advice = ?, condition_at_discharge = ?, follow_up_date = ?, discharged_by = ?,
                    version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(now), r.finalDiagnosis().trim(), r.courseInHospital().trim(), r.dischargeAdvice().trim(),
                r.conditionAtDischarge().trim(), r.followUpDate(), me.userId(), id, h);
        jdbc.update("UPDATE bed_stays SET to_at = ? WHERE admission_id = ? AND hospital_id = ? AND to_at IS NULL",
                Db.ts(now), id, h);
        jdbc.update("UPDATE beds SET status = 'CLEANING', current_admission_id = NULL WHERE id = ? AND hospital_id = ?",
                adm.get("bed_id"), h);
        audit.record(h, me.userId(), "PATIENT_DISCHARGED", "ADMISSION", id, r.finalDiagnosis());
        return detail(id);
    }

    // ------------------------------------------------------------------ bill

    @Transactional(readOnly = true)
    public Bill bill(UUID hospitalId, UUID admissionId) {
        List<StayView> stays = stays(hospitalId, admissionId);
        List<ChargeView> charges = jdbc.query("""
                SELECT id, category, description, quantity, unit_price, amount, created_at
                FROM ipd_charges WHERE admission_id = ? AND hospital_id = ? ORDER BY created_at
                """, (rs, i) -> new ChargeView(Db.uuid(rs, "id"), rs.getString("category"), rs.getString("description"),
                rs.getInt("quantity"), Db.money(rs, "unit_price"), Db.money(rs, "amount"), Db.instant(rs, "created_at")),
                admissionId, hospitalId);
        List<PaymentView> payments = jdbc.query("""
                SELECT p.id, p.receipt_number, p.kind, p.amount, p.mode, p.reference, u.full_name, p.received_at
                FROM ipd_payments p LEFT JOIN user_accounts u ON u.id = p.received_by
                WHERE p.admission_id = ? AND p.hospital_id = ? ORDER BY p.received_at
                """, (rs, i) -> new PaymentView(Db.uuid(rs, "id"), rs.getString("receipt_number"), rs.getString("kind"),
                Db.money(rs, "amount"), rs.getString("mode"), rs.getString("reference"), rs.getString("full_name"),
                Db.instant(rs, "received_at")), admissionId, hospitalId);
        BigDecimal bedTotal = stays.stream().map(StayView::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, BigDecimal> byCategory = new LinkedHashMap<>();
        byCategory.put("BED", bedTotal);
        for (ChargeView c : charges) {
            byCategory.merge(c.category(), c.amount(), BigDecimal::add);
        }
        BigDecimal total = byCategory.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        // The patient's net money held against the stay: deposits and payments in, refunds out.
        // Insurer and scheme settlements are counted against the payer's share, not the patient's.
        BigDecimal paid = payments.stream()
                .filter(p -> !"INSURER".equals(p.kind()))
                .map(p -> "REFUND".equals(p.kind()) ? p.amount().negate() : p.amount())
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        PayerShare payer = coverage.share(hospitalId, admissionId, total);
        return new Bill(stays, charges, payments, bedTotal.setScale(2, RoundingMode.HALF_UP), byCategory, total, paid,
                payer.patientShare().subtract(paid), payer);
    }

    private List<StayView> stays(UUID h, UUID admissionId) {
        Instant now = Instant.now();
        List<StayView> raw = jdbc.query("""
                SELECT b.code, w.name AS ward_name, s.daily_rate, s.from_at, s.to_at
                FROM bed_stays s JOIN beds b ON b.id = s.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE s.admission_id = ? AND s.hospital_id = ? ORDER BY s.from_at
                """, (rs, i) -> {
            Instant from = Db.instant(rs, "from_at");
            Instant to = Db.instant(rs, "to_at");
            return new StayView(rs.getString("code"), rs.getString("ward_name"), Db.money(rs, "daily_rate"), from, to, 0,
                    BigDecimal.ZERO);
        }, admissionId, h);
        List<StayView> out = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            StayView s = raw.get(i);
            Instant end = s.toAt() == null ? now : s.toAt();
            long hours = Math.max(0, Duration.between(s.fromAt(), end).toHours());
            // Charged per started day of 24 hours. A short stop in a bed before a transfer (under 6 hours) is free,
            // unless it is the whole stay.
            long days = (long) Math.ceil(hours / 24.0);
            if (days == 0 && (raw.size() == 1 || hours >= 6)) {
                days = 1;
            }
            out.add(new StayView(s.bedCode(), s.wardName(), s.dailyRate(), s.fromAt(), s.toAt(), days,
                    s.dailyRate().multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP)));
        }
        return out;
    }

    private List<NoteView> notes(UUID h, UUID admissionId) {
        return jdbc.query("""
                SELECT n.id, n.kind, u.full_name, n.note, n.temperature_c, n.pulse, n.bp_systolic, n.bp_diastolic,
                       n.spo2, n.created_at
                FROM ipd_notes n LEFT JOIN user_accounts u ON u.id = n.author_id
                WHERE n.admission_id = ? AND n.hospital_id = ? ORDER BY n.created_at DESC
                """, (rs, i) -> new NoteView(Db.uuid(rs, "id"), rs.getString("kind"), rs.getString("full_name"),
                rs.getString("note"), rs.getBigDecimal("temperature_c"), Db.integer(rs, "pulse"),
                Db.integer(rs, "bp_systolic"), Db.integer(rs, "bp_diastolic"), Db.integer(rs, "spo2"),
                Db.instant(rs, "created_at")), admissionId, h);
    }

    // ------------------------------------------------------------------ helpers

    private static final String SUMMARY_SQL = """
            SELECT a.id, a.admission_number, a.status, a.patient_id, p.first_name || ' ' || p.last_name AS patient_name,
                   p.uhid, p.date_of_birth, p.gender, d.full_name AS doctor_name, dep.name AS department_name,
                   b.code AS bed_code, w.name AS ward_name, a.admitted_at, a.discharged_at, a.reason
            FROM admissions a
            JOIN patients p ON p.id = a.patient_id
            JOIN doctors d ON d.id = a.doctor_id
            JOIN departments dep ON dep.id = d.department_id
            JOIN beds b ON b.id = a.bed_id
            JOIN wards w ON w.id = b.ward_id
            """;

    private static AdmissionSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        Instant admitted = Db.instant(rs, "admitted_at");
        Instant discharged = Db.instant(rs, "discharged_at");
        return new AdmissionSummary(Db.uuid(rs, "id"), rs.getString("admission_number"), rs.getString("status"),
                Db.uuid(rs, "patient_id"), rs.getString("patient_name"), rs.getString("uhid"),
                Db.ageOn(Db.date(rs, "date_of_birth"), IndiaTime.today()), rs.getString("gender"),
                rs.getString("doctor_name"), rs.getString("department_name"), rs.getString("bed_code"),
                rs.getString("ward_name"), admitted, discharged, rs.getString("reason"),
                dayCount(admitted, discharged == null ? Instant.now() : discharged));
    }

    /** Hospital day count as patients and staff say it: admitted today is day 1. */
    static long dayCount(Instant from, Instant to) {
        return Math.max(1, Duration.between(from, to).toHours() / 24 + 1);
    }

    private Map<String, Object> lockBed(UUID h, UUID bedId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT b.id, b.code, b.status, w.daily_rate FROM beds b JOIN wards w ON w.id = b.ward_id
                WHERE b.id = ? AND b.hospital_id = ? FOR UPDATE OF b
                """, bedId, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Bed not found");
        }
        return rows.get(0);
    }

    private Map<String, Object> lockAdmission(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, status, bed_id, doctor_id FROM admissions WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Admission not found");
        }
        return rows.get(0);
    }

    private Map<String, Object> lockOpenAdmission(UUID h, UUID id) {
        Map<String, Object> adm = lockAdmission(h, id);
        if (!"ADMITTED".equals(adm.get("status"))) {
            throw new BadRequestException("This patient has already been discharged");
        }
        return adm;
    }

    private void startStay(UUID h, UUID admissionId, UUID bedId, BigDecimal rate, Instant from) {
        jdbc.update("""
                INSERT INTO bed_stays (id, hospital_id, admission_id, bed_id, daily_rate, from_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, bedId, rate, Db.ts(from));
    }

    public void insertCharge(UUID h, UUID admissionId, String category, String description, int quantity, BigDecimal unitPrice,
                      UUID sourceId, UUID userId, Instant at) {
        BigDecimal price = unitPrice.setScale(2, RoundingMode.HALF_UP);
        jdbc.update("""
                INSERT INTO ipd_charges (id, hospital_id, admission_id, category, description, quantity, unit_price, amount,
                    source_id, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, category, description, quantity, price,
                price.multiply(BigDecimal.valueOf(quantity)), sourceId, userId, Db.ts(at));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static LocalDate toLocalDate(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        if (value instanceof LocalDate d) return d;
        return LocalDate.parse(value.toString());
    }
}
