package com.medicore.hms.maternity;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.maternity.PregnancyMaths.Flag;
import com.medicore.hms.patient.Gender;
import com.medicore.hms.patient.Patient;
import com.medicore.hms.patient.PatientRepository;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Maternity: the antenatal record (LMP, EDD, obstetric history, risk factors) with its visits, the labour and
 * delivery record on an admission, the newborns, their registration as patients, and the birth register.
 */
@Service
public class MaternityService {

    private static final String URINE = "NIL|TRACE|1\\+|2\\+|3\\+|4\\+";

    // ------------------------------------------------------------------ requests

    public record PregnancyRequest(@NotNull UUID patientId, UUID doctorId, @NotNull LocalDate lmp, LocalDate eddByUsg,
                                   LocalDate usgDate, @NotNull @Min(1) @Max(20) Integer gravida,
                                   @NotNull @Min(0) @Max(20) Integer para, @NotNull @Min(0) @Max(20) Integer abortions,
                                   @NotNull @Min(0) @Max(20) Integer living, @Size(max = 5) String bloodGroup,
                                   @Size(max = 1000) String riskFactors, @Size(max = 500) String correctionReason) {
    }

    public record EndRequest(@NotBlank @Size(max = 300) String reason) {
    }

    public record VisitRequest(LocalDate visitDate,
                               @DecimalMin("25.0") @DecimalMax("200.0") BigDecimal weightKg,
                               @Min(60) @Max(260) Integer bpSystolic, @Min(30) @Max(160) Integer bpDiastolic,
                               @Min(6) @Max(50) Integer fundalHeightCm, @Min(60) @Max(220) Integer fetalHeartRate,
                               @DecimalMin("3.0") @DecimalMax("20.0") BigDecimal haemoglobin,
                               @Pattern(regexp = URINE) String urineAlbumin, @Pattern(regexp = URINE) String urineSugar,
                               Boolean oedema, @Size(max = 30) String presentation, @Size(max = 2000) String notes,
                               LocalDate nextVisitDate, @Size(max = 500) String correctionReason) {
    }

    public record NewbornRequest(@NotBlank @Pattern(regexp = "MALE|FEMALE|AMBIGUOUS") String sex,
                                 @NotNull @Min(200) @Max(7000) Integer weightGrams,
                                 @Min(0) @Max(10) Integer apgar1, @Min(0) @Max(10) Integer apgar5,
                                 @NotBlank @Pattern(regexp = "LIVE|STILLBIRTH") String birthStatus,
                                 @Pattern(regexp = "NONE|STIMULATION|SUCTION|BAG_MASK|INTUBATION|CPR") String resuscitation,
                                 @Size(max = 500) String notes) {
    }

    public record DeliveryRequest(@NotNull UUID admissionId, UUID pregnancyId, UUID surgeryId,
                                  @NotBlank @Pattern(regexp = "SPONTANEOUS|INDUCED|NO_LABOUR") String labourOnset,
                                  Instant labourOnsetAt, @NotNull Instant deliveredAt,
                                  @NotBlank @Pattern(regexp = "NORMAL|VACUUM|FORCEPS|BREECH|LSCS") String mode,
                                  @Size(max = 300) String lscsIndication,
                                  @Pattern(regexp = "INTACT|EPISIOTOMY|TEAR_1|TEAR_2|TEAR_3|TEAR_4|NOT_APPLICABLE") String perineum,
                                  @Size(max = 100) String placenta, @Min(0) @Max(10000) Integer bloodLossMl,
                                  @Size(max = 1000) String complications, @Size(max = 200) String motherCondition,
                                  UUID attendantDoctorId, @Size(max = 150) String attendantName,
                                  @Pattern(regexp = "DOCTOR|NURSE_MIDWIFE") String attendantType,
                                  @Size(max = 150) String fatherName, @Size(max = 300) String permanentAddress,
                                  @Size(max = 40) String religion, @Size(max = 60) String fatherEducation,
                                  @Size(max = 60) String motherEducation, @Size(max = 80) String fatherOccupation,
                                  @Size(max = 80) String motherOccupation, @Min(10) @Max(60) Integer motherAgeAtMarriage,
                                  @Size(max = 150) String informantName,
                                  @Valid @NotEmpty @Size(max = 4) List<@jakarta.validation.constraints.NotNull NewbornRequest> babies,
                                  @Size(max = 500) String correctionReason) {
    }

    // ------------------------------------------------------------------ views

    public record VisitView(UUID id, LocalDate visitDate, int gaDays, String gaLabel, BigDecimal weightKg,
                            Integer bpSystolic, Integer bpDiastolic, Integer fundalHeightCm, Integer fetalHeartRate,
                            BigDecimal haemoglobin, String urineAlbumin, String urineSugar, Boolean oedema,
                            String presentation, String notes, LocalDate nextVisitDate, String recordedByName,
                            Instant createdAt, int amendmentCount, List<Flag> flags) {
    }

    public record PregnancySummary(UUID id, String status, UUID patientId, String patientName, String uhid, int age,
                                   String phone, LocalDate lmp, LocalDate eddByLmp, LocalDate eddByUsg, LocalDate edd,
                                   int gaDays, String gaLabel, String obstetricScore, String doctorName,
                                   boolean highRisk, List<String> riskReasons, LocalDate lastVisitDate,
                                   LocalDate nextVisitDate, int visitCount, UUID deliveryId) {
    }

    public record PregnancyDetail(PregnancySummary pregnancy, UUID doctorId, int gravida, int para, int abortions,
                                  int living, String bloodGroup, String riskFactors, LocalDate usgDate,
                                  String endReason, String allergies, List<VisitView> visits) {
    }

    public record NewbornView(UUID id, int birthOrder, String registerNumber, String sex, int weightGrams, Integer apgar1,
                              Integer apgar5, String birthStatus, String resuscitation, String notes,
                              UUID babyPatientId, String babyUhid) {
    }

    public record DeliveryView(UUID id, UUID admissionId, String admissionNumber, UUID patientId, String motherName,
                               String uhid, int motherAge, UUID pregnancyId, UUID surgeryId, String surgeryNumber,
                               String labourOnset, Instant labourOnsetAt, Instant deliveredAt, String mode,
                               String lscsIndication, Integer gaWeeks, String perineum, String placenta,
                               Integer bloodLossMl, boolean pph, String complications, String motherCondition,
                               UUID attendantDoctorId, String attendantName, String attendantType, String fatherName,
                               String permanentAddress, String religion, String fatherEducation, String motherEducation,
                               String fatherOccupation, String motherOccupation, Integer motherAgeAtMarriage,
                               String informantName, String recordedByName, Instant createdAt, int amendmentCount,
                               List<NewbornView> babies) {
    }

    public record BirthRow(UUID newbornId, String registerNumber, Instant deliveredAt, String sex, int weightGrams,
                           String birthStatus, String mode, String motherName, String motherUhid, String fatherName,
                           String attendantName, UUID deliveryId, UUID babyPatientId, String babyUhid) {
    }

    /** Everything the civil registration birth report (Form 1) asks for, for one baby. */
    public record BirthReport(NewbornView baby, DeliveryView delivery, String hospitalName, String hospitalAddress,
                              String motherAddress, String motherCity, int liveChildrenIncludingThis, Integer gaWeeks) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final ClinicalAmendments amendments;
    private final PatientRepository patients;
    private final HospitalRepository hospitals;

    public MaternityService(JdbcTemplate jdbc, CounterService counters, AuditService audit, ClinicalAmendments amendments,
                            PatientRepository patients, HospitalRepository hospitals) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.amendments = amendments;
        this.patients = patients;
        this.hospitals = hospitals;
    }

    // ------------------------------------------------------------------ pregnancies

    @Transactional(readOnly = true)
    public List<PregnancySummary> list(String status, UUID patientId) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder(PREGNANCY_SQL).append(" WHERE g.hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (patientId != null) {
            sql.append(" AND g.patient_id = ?");
            args.add(patientId);
        } else if (status != null && !status.isBlank() && !status.equals("ALL")) {
            sql.append(" AND g.status = ?");
            args.add(status);
        } else if (status == null || status.isBlank()) {
            sql.append(" AND g.status = 'ONGOING'");
        }
        sql.append(" ORDER BY COALESCE(g.edd_by_usg, g.edd_by_lmp) LIMIT 300");
        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
        Map<UUID, List<VisitView>> visits = visitsFor(h, rows.stream().map(r -> (UUID) r.get("id")).toList());
        return rows.stream().map(r -> summary(r, visits.getOrDefault((UUID) r.get("id"), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public PregnancyDetail detail(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList(PREGNANCY_SQL + " WHERE g.id = ? AND g.hospital_id = ?", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Pregnancy record not found");
        Map<String, Object> r = rows.get(0);
        List<VisitView> visits = visitsFor(h, List.of(id)).getOrDefault(id, List.of());
        return new PregnancyDetail(summary(r, visits), (UUID) r.get("doctor_id"), (Integer) r.get("gravida"),
                (Integer) r.get("para"), (Integer) r.get("abortions"), (Integer) r.get("living"),
                (String) r.get("blood_group"), (String) r.get("risk_factors"), date(r.get("usg_date")),
                (String) r.get("end_reason"), (String) r.get("allergies"), visits);
    }

    @Transactional
    public PregnancyDetail register(PregnancyRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> p = jdbc.queryForList(
                "SELECT gender, blood_group FROM patients WHERE id = ? AND hospital_id = ?", r.patientId(), h);
        if (p.isEmpty()) throw new NotFoundException("Patient not found");
        if (!"FEMALE".equals(p.get(0).get("gender"))) {
            throw new BadRequestException("An antenatal record can only be opened for a female patient");
        }
        validateBooking(r);
        requireDoctor(h, r.doctorId());
        counters.lock("pregnancy:" + r.patientId());
        Integer open = jdbc.queryForObject(
                "SELECT count(*) FROM pregnancies WHERE hospital_id = ? AND patient_id = ? AND status = 'ONGOING'",
                Integer.class, h, r.patientId());
        if (open != null && open > 0) {
            throw new ConflictException("This patient already has an ongoing pregnancy record. Open it instead.");
        }
        UUID id = UUID.randomUUID();
        String blood = blankToNull(r.bloodGroup()) != null ? r.bloodGroup().trim() : (String) p.get(0).get("blood_group");
        jdbc.update("""
                INSERT INTO pregnancies (id, hospital_id, patient_id, doctor_id, lmp, edd_by_lmp, edd_by_usg, usg_date, gravida,
                    para, abortions, living, blood_group, risk_factors, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, r.patientId(), r.doctorId(), r.lmp(), PregnancyMaths.eddByNaegele(r.lmp()), r.eddByUsg(),
                r.eddByUsg() == null ? null : r.usgDate(), r.gravida(), r.para(), r.abortions(), r.living(), blood,
                blankToNull(r.riskFactors()), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "PREGNANCY_REGISTERED", "PREGNANCY", id, "EDD " + PregnancyMaths.workingEdd(r.lmp(), r.eddByUsg()));
        return detail(id);
    }

    /** Changes the booking details. Once visits are on record this is a correction: it needs a reason and keeps the old version. */
    @Transactional
    public PregnancyDetail update(UUID id, PregnancyRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> g = lockPregnancy(h, id);
        if (!r.patientId().equals(g.get("patient_id"))) {
            throw new BadRequestException("A pregnancy record cannot be moved to another patient");
        }
        if (!"ONGOING".equals(g.get("status"))) {
            throw new BadRequestException("This pregnancy record is closed");
        }
        validateBooking(r);
        requireDoctor(h, r.doctorId());
        Integer visits = jdbc.queryForObject("SELECT count(*) FROM antenatal_visits WHERE pregnancy_id = ?", Integer.class, id);
        boolean datingChanged = !r.lmp().equals(date(g.get("lmp")))
                || (date(g.get("edd_by_usg")) != null && !date(g.get("edd_by_usg")).equals(r.eddByUsg()));
        if ((visits != null && visits > 0) || datingChanged) {
            String reason = ClinicalAmendments.requireReason(r.correctionReason(), "antenatal record");
            Map<String, Object> previous = new LinkedHashMap<>();
            for (String k : List.of("lmp", "edd_by_lmp", "edd_by_usg", "usg_date", "gravida", "para", "abortions", "living",
                    "blood_group", "risk_factors")) {
                previous.put(k, g.get(k) == null ? null : String.valueOf(g.get(k)));
            }
            amendments.record(me, "PREGNANCY", id, reason, previous);
            audit.record(h, me.userId(), "PREGNANCY_CORRECTED", "PREGNANCY", id, reason);
        }
        jdbc.update("""
                UPDATE pregnancies SET doctor_id = ?, lmp = ?, edd_by_lmp = ?, edd_by_usg = ?, usg_date = ?, gravida = ?, para = ?,
                    abortions = ?, living = ?, blood_group = ?, risk_factors = ?, updated_at = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, r.doctorId(), r.lmp(), PregnancyMaths.eddByNaegele(r.lmp()), r.eddByUsg(),
                r.eddByUsg() == null ? null : r.usgDate(), r.gravida(), r.para(), r.abortions(), r.living(),
                blankToNull(r.bloodGroup()), blankToNull(r.riskFactors()), Db.ts(Instant.now()), id, h);
        return detail(id);
    }

    /** The pregnancy ended without a delivery here: miscarriage, termination, or care moved elsewhere. */
    @Transactional
    public PregnancyDetail end(UUID id, EndRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> g = lockPregnancy(h, id);
        if (!"ONGOING".equals(g.get("status"))) throw new BadRequestException("This pregnancy record is already closed");
        jdbc.update("UPDATE pregnancies SET status = 'ENDED', end_reason = ?, updated_at = ?, version = version + 1 WHERE id = ? AND hospital_id = ?",
                r.reason().trim(), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "PREGNANCY_CLOSED", "PREGNANCY", id, r.reason().trim());
        return detail(id);
    }

    private void validateBooking(PregnancyRequest r) {
        LocalDate today = IndiaTime.today();
        if (r.lmp().isAfter(today)) throw new BadRequestException("The LMP cannot be in the future");
        if (r.lmp().isBefore(today.minusDays(44 * 7))) {
            throw new BadRequestException("That LMP is more than 44 weeks ago. Check the date.");
        }
        if (r.para() + r.abortions() > r.gravida() - 1) {
            throw new BadRequestException("Para plus abortions must be less than gravida (gravida counts this pregnancy too)");
        }
        if (r.eddByUsg() != null) {
            if (r.usgDate() == null) throw new BadRequestException("Give the date of the scan that corrected the EDD");
            if (r.usgDate().isAfter(today) || r.usgDate().isBefore(r.lmp())) {
                throw new BadRequestException("The scan date must be between the LMP and today");
            }
            long shift = Math.abs(java.time.temporal.ChronoUnit.DAYS.between(PregnancyMaths.eddByNaegele(r.lmp()), r.eddByUsg()));
            if (shift > 42) {
                throw new BadRequestException("The scan EDD is more than 6 weeks from the LMP EDD. Check both dates.");
            }
        }
    }

    private void requireDoctor(UUID h, UUID doctorId) {
        if (doctorId == null) return;
        Integer ok = jdbc.queryForObject("SELECT count(*) FROM doctors WHERE id = ? AND hospital_id = ?", Integer.class, doctorId, h);
        if (ok == null || ok == 0) throw new BadRequestException("Choose a doctor of this hospital");
    }

    // ------------------------------------------------------------------ visits

    @Transactional
    public PregnancyDetail addVisit(UUID pregnancyId, VisitRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> g = lockPregnancy(h, pregnancyId);
        if (!"ONGOING".equals(g.get("status"))) throw new BadRequestException("This pregnancy record is closed");
        LocalDate visitDate = r.visitDate() == null ? IndiaTime.today() : r.visitDate();
        int ga = checkVisit(g, r, visitDate);
        jdbc.update("""
                INSERT INTO antenatal_visits (id, hospital_id, pregnancy_id, visit_date, ga_days, weight_kg, bp_systolic, bp_diastolic,
                    fundal_height_cm, fetal_heart_rate, haemoglobin, urine_albumin, urine_sugar, oedema, presentation, notes,
                    next_visit_date, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, pregnancyId, visitDate, ga, r.weightKg(), r.bpSystolic(), r.bpDiastolic(),
                r.fundalHeightCm(), r.fetalHeartRate(), r.haemoglobin(), r.urineAlbumin(), r.urineSugar(), r.oedema(),
                blankToNull(r.presentation()), blankToNull(r.notes()), r.nextVisitDate(), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "ANTENATAL_VISIT_RECORDED", "PREGNANCY", pregnancyId, visitDate + " " + PregnancyMaths.gaLabel(ga));
        return detail(pregnancyId);
    }

    /** A recorded visit is corrected, never overwritten: the reason and the old values are kept. */
    @Transactional
    public PregnancyDetail correctVisit(UUID visitId, VisitRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM antenatal_visits WHERE id = ? AND hospital_id = ? FOR UPDATE", visitId, h);
        if (rows.isEmpty()) throw new NotFoundException("Visit not found");
        Map<String, Object> v = rows.get(0);
        UUID pregnancyId = (UUID) v.get("pregnancy_id");
        Map<String, Object> g = lockPregnancy(h, pregnancyId);
        String reason = ClinicalAmendments.requireReason(r.correctionReason(), "visit");
        LocalDate visitDate = r.visitDate() == null ? date(v.get("visit_date")) : r.visitDate();
        int ga = checkVisit(g, r, visitDate);
        Map<String, Object> previous = new LinkedHashMap<>();
        for (String k : List.of("visit_date", "weight_kg", "bp_systolic", "bp_diastolic", "fundal_height_cm", "fetal_heart_rate",
                "haemoglobin", "urine_albumin", "urine_sugar", "oedema", "presentation", "notes", "next_visit_date")) {
            previous.put(k, v.get(k) == null ? null : String.valueOf(v.get(k)));
        }
        amendments.record(me, "ANTENATAL_VISIT", visitId, reason, previous);
        jdbc.update("""
                UPDATE antenatal_visits SET visit_date = ?, ga_days = ?, weight_kg = ?, bp_systolic = ?, bp_diastolic = ?,
                    fundal_height_cm = ?, fetal_heart_rate = ?, haemoglobin = ?, urine_albumin = ?, urine_sugar = ?, oedema = ?,
                    presentation = ?, notes = ?, next_visit_date = ?, amendment_count = amendment_count + 1
                WHERE id = ? AND hospital_id = ?
                """, visitDate, ga, r.weightKg(), r.bpSystolic(), r.bpDiastolic(), r.fundalHeightCm(), r.fetalHeartRate(),
                r.haemoglobin(), r.urineAlbumin(), r.urineSugar(), r.oedema(), blankToNull(r.presentation()),
                blankToNull(r.notes()), r.nextVisitDate(), visitId, h);
        audit.record(h, me.userId(), "ANTENATAL_VISIT_CORRECTED", "PREGNANCY", pregnancyId, reason);
        return detail(pregnancyId);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> visitAmendments(UUID visitId) {
        UUID h = CurrentUser.get().hospitalId();
        Integer ok = jdbc.queryForObject("SELECT count(*) FROM antenatal_visits WHERE id = ? AND hospital_id = ?", Integer.class, visitId, h);
        if (ok == null || ok == 0) throw new NotFoundException("Visit not found");
        return amendments.list(h, "ANTENATAL_VISIT", visitId);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> pregnancyAmendments(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        lockless(h, "pregnancies", id, "Pregnancy record not found");
        return amendments.list(h, "PREGNANCY", id);
    }

    private int checkVisit(Map<String, Object> g, VisitRequest r, LocalDate visitDate) {
        LocalDate lmp = date(g.get("lmp"));
        if (visitDate.isAfter(IndiaTime.today())) throw new BadRequestException("The visit date cannot be in the future");
        if (visitDate.isBefore(lmp)) throw new BadRequestException("The visit date is before the LMP");
        if (r.nextVisitDate() != null && !r.nextVisitDate().isAfter(visitDate)) {
            throw new BadRequestException("The next visit must be after this visit");
        }
        if ((r.bpSystolic() == null) != (r.bpDiastolic() == null)) {
            throw new BadRequestException("Enter both BP readings, upper and lower");
        }
        if (r.bpSystolic() != null && r.bpSystolic() <= r.bpDiastolic()) {
            throw new BadRequestException("The upper BP reading must be higher than the lower one");
        }
        return PregnancyMaths.gestationalAgeDays(lmp, date(g.get("edd_by_usg")), visitDate);
    }

    private Map<UUID, List<VisitView>> visitsFor(UUID h, List<UUID> pregnancyIds) {
        Map<UUID, List<VisitView>> out = new LinkedHashMap<>();
        if (pregnancyIds.isEmpty()) return out;
        String in = String.join(",", pregnancyIds.stream().map(x -> "?").toList());
        List<Object> args = new ArrayList<>(pregnancyIds);
        args.add(h);
        jdbc.query("""
                SELECT v.*, g.lmp, g.edd_by_usg, u.full_name FROM antenatal_visits v JOIN pregnancies g ON g.id = v.pregnancy_id
                LEFT JOIN user_accounts u ON u.id = v.recorded_by
                WHERE v.pregnancy_id IN (%s) AND v.hospital_id = ? ORDER BY v.visit_date, v.created_at
                """.formatted(in), rs -> {
            LocalDate visitDate = Db.date(rs, "visit_date");
            // Shown by the pregnancy's current dating, so a later scan correction carries through to every visit.
            int ga = PregnancyMaths.gestationalAgeDays(Db.date(rs, "lmp"), Db.date(rs, "edd_by_usg"), visitDate);
            BigDecimal hb = rs.getBigDecimal("haemoglobin");
            Integer sys = Db.integer(rs, "bp_systolic");
            Integer dia = Db.integer(rs, "bp_diastolic");
            Integer fhr = Db.integer(rs, "fetal_heart_rate");
            Integer fh = Db.integer(rs, "fundal_height_cm");
            Object oedema = rs.getObject("oedema");
            out.computeIfAbsent(Db.uuid(rs, "pregnancy_id"), k -> new ArrayList<>()).add(new VisitView(Db.uuid(rs, "id"),
                    visitDate, ga, PregnancyMaths.gaLabel(ga), rs.getBigDecimal("weight_kg"), sys, dia, fh, fhr, hb,
                    rs.getString("urine_albumin"), rs.getString("urine_sugar"), (Boolean) oedema,
                    rs.getString("presentation"), rs.getString("notes"), Db.date(rs, "next_visit_date"),
                    rs.getString("full_name"), Db.instant(rs, "created_at"), rs.getInt("amendment_count"),
                    PregnancyMaths.visitFlags(sys, dia, hb, fhr, fh, rs.getString("urine_albumin"), rs.getString("urine_sugar"), ga)));
        }, args.toArray());
        return out;
    }

    private static final String PREGNANCY_SQL = """
            SELECT g.*, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth, p.phone, p.allergies,
                   d.full_name AS doctor_name,
                   (SELECT dl.id FROM deliveries dl WHERE dl.pregnancy_id = g.id LIMIT 1) AS delivery_id
            FROM pregnancies g JOIN patients p ON p.id = g.patient_id LEFT JOIN doctors d ON d.id = g.doctor_id
            """;

    private static PregnancySummary summary(Map<String, Object> r, List<VisitView> visits) {
        LocalDate lmp = date(r.get("lmp"));
        LocalDate usg = date(r.get("edd_by_usg"));
        LocalDate today = IndiaTime.today();
        int age = Db.ageOn(date(r.get("date_of_birth")), today);
        int ga = PregnancyMaths.gestationalAgeDays(lmp, usg, today);
        List<String> reasons = new ArrayList<>(PregnancyMaths.bookingRisks(age, (Integer) r.get("gravida"), (String) r.get("risk_factors")));
        for (VisitView v : visits) {
            for (Flag f : v.flags()) {
                if (!reasons.contains(f.label())) reasons.add(f.label());
            }
        }
        VisitView last = visits.isEmpty() ? null : visits.get(visits.size() - 1);
        String score = "G" + r.get("gravida") + " P" + r.get("para") + " A" + r.get("abortions") + " L" + r.get("living");
        return new PregnancySummary((UUID) r.get("id"), (String) r.get("status"), (UUID) r.get("patient_id"),
                (String) r.get("patient_name"), (String) r.get("uhid"), age, (String) r.get("phone"), lmp,
                date(r.get("edd_by_lmp")), usg, PregnancyMaths.workingEdd(lmp, usg), ga, PregnancyMaths.gaLabel(ga), score,
                (String) r.get("doctor_name"), !reasons.isEmpty(), reasons, last == null ? null : last.visitDate(),
                last == null ? null : last.nextVisitDate(), visits.size(), (UUID) r.get("delivery_id"));
    }

    // ------------------------------------------------------------------ delivery

    @Transactional
    public DeliveryView recordDelivery(DeliveryRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> adm = jdbc.queryForList("""
                SELECT a.patient_id, a.status, p.gender FROM admissions a JOIN patients p ON p.id = a.patient_id
                WHERE a.id = ? AND a.hospital_id = ? FOR UPDATE OF a
                """, r.admissionId(), h);
        if (adm.isEmpty()) throw new NotFoundException("Admission not found");
        UUID mother = (UUID) adm.get(0).get("patient_id");
        if (!"FEMALE".equals(adm.get(0).get("gender"))) throw new BadRequestException("The admission is not of a female patient");
        if (!"ADMITTED".equals(adm.get(0).get("status"))) {
            throw new BadRequestException("Record the delivery while the mother is admitted");
        }
        UUID pregnancyId = r.pregnancyId();
        if (pregnancyId == null) {
            List<UUID> open = jdbc.queryForList(
                    "SELECT id FROM pregnancies WHERE hospital_id = ? AND patient_id = ? AND status = 'ONGOING'", UUID.class, h, mother);
            pregnancyId = open.isEmpty() ? null : open.get(0);
        }
        Integer gaWeeks = null;
        if (pregnancyId != null) {
            Map<String, Object> g = lockPregnancy(h, pregnancyId);
            if (!mother.equals(g.get("patient_id"))) throw new BadRequestException("This pregnancy record is of another patient");
            if (!"ONGOING".equals(g.get("status"))) throw new ConflictException("A delivery is already recorded for this pregnancy");
            gaWeeks = PregnancyMaths.gestationalAgeDays(date(g.get("lmp")), date(g.get("edd_by_usg")),
                    IndiaTime.dateOf(r.deliveredAt())) / 7;
        }
        checkDelivery(h, r, mother);
        Attendant att = attendant(h, r);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO deliveries (id, hospital_id, patient_id, admission_id, pregnancy_id, surgery_id, labour_onset,
                    labour_onset_at, delivered_at, mode, lscs_indication, ga_weeks, perineum, placenta, blood_loss_ml,
                    complications, mother_condition, attendant_doctor_id, attendant_name, attendant_type, father_name,
                    permanent_address, religion, father_education, mother_education, father_occupation, mother_occupation,
                    mother_age_at_marriage, informant_name, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, mother, r.admissionId(), pregnancyId, r.surgeryId(), r.labourOnset(), Db.ts(r.labourOnsetAt()),
                Db.ts(r.deliveredAt()), r.mode(), blankToNull(r.lscsIndication()), gaWeeks, r.perineum(),
                blankToNull(r.placenta()), r.bloodLossMl(), blankToNull(r.complications()), blankToNull(r.motherCondition()),
                att.doctorId(), att.name(), att.type(), blankToNull(r.fatherName()), blankToNull(r.permanentAddress()),
                blankToNull(r.religion()), blankToNull(r.fatherEducation()), blankToNull(r.motherEducation()),
                blankToNull(r.fatherOccupation()), blankToNull(r.motherOccupation()), r.motherAgeAtMarriage(),
                blankToNull(r.informantName()), me.userId(), Db.ts(Instant.now()));
        int order = 1;
        int year = IndiaTime.dateOf(r.deliveredAt()).getYear();
        for (NewbornRequest b : r.babies()) {
            checkBaby(b);
            String number = "BR/" + year + "/" + String.format("%04d", counters.next(h, "BIRTH:" + year));
            jdbc.update("""
                    INSERT INTO newborns (id, hospital_id, delivery_id, birth_order, register_number, sex, weight_grams, apgar_1,
                        apgar_5, birth_status, resuscitation, notes, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, order++, number, b.sex(), b.weightGrams(), b.apgar1(), b.apgar5(),
                    b.birthStatus(), b.resuscitation() == null ? "NONE" : b.resuscitation(), blankToNull(b.notes()),
                    Db.ts(Instant.now()));
        }
        if (pregnancyId != null) {
            jdbc.update("UPDATE pregnancies SET status = 'DELIVERED', updated_at = ?, version = version + 1 WHERE id = ? AND hospital_id = ?",
                    Db.ts(Instant.now()), pregnancyId, h);
        }
        audit.record(h, me.userId(), "DELIVERY_RECORDED", "ADMISSION", r.admissionId(), r.mode() + ", " + r.babies().size() + " baby/babies");
        return delivery(id);
    }

    /** Corrects the delivery record and the babies' details. Needs a reason; the old version is kept. */
    @Transactional
    public DeliveryView correctDelivery(UUID id, DeliveryRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM deliveries WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Delivery record not found");
        Map<String, Object> d = rows.get(0);
        if (!r.admissionId().equals(d.get("admission_id"))) {
            throw new BadRequestException("A delivery record cannot be moved to another admission");
        }
        String reason = ClinicalAmendments.requireReason(r.correctionReason(), "delivery record");
        List<Map<String, Object>> babies = jdbc.queryForList(
                "SELECT * FROM newborns WHERE delivery_id = ? AND hospital_id = ? ORDER BY birth_order", id, h);
        if (babies.size() != r.babies().size()) {
            throw new BadRequestException("The number of babies cannot change in a correction. Ask the admin to review the record.");
        }
        checkDelivery(h, r, (UUID) d.get("patient_id"));
        Attendant att = attendant(h, r);
        Map<String, Object> previous = new LinkedHashMap<>();
        d.forEach((k, v) -> previous.put(k, v == null ? null : String.valueOf(v)));
        List<Map<String, String>> prevBabies = new ArrayList<>();
        for (Map<String, Object> b : babies) {
            Map<String, String> m = new LinkedHashMap<>();
            b.forEach((k, v) -> m.put(k, v == null ? null : String.valueOf(v)));
            prevBabies.add(m);
        }
        previous.put("babies", prevBabies);
        amendments.record(me, "DELIVERY", id, reason, previous);
        Integer gaWeeks = (Integer) d.get("ga_weeks");
        if (d.get("pregnancy_id") != null) {
            Map<String, Object> g = jdbc.queryForMap("SELECT lmp, edd_by_usg FROM pregnancies WHERE id = ?", d.get("pregnancy_id"));
            gaWeeks = PregnancyMaths.gestationalAgeDays(date(g.get("lmp")), date(g.get("edd_by_usg")), IndiaTime.dateOf(r.deliveredAt())) / 7;
        }
        jdbc.update("""
                UPDATE deliveries SET surgery_id = ?, labour_onset = ?, labour_onset_at = ?, delivered_at = ?, mode = ?,
                    lscs_indication = ?, ga_weeks = ?, perineum = ?, placenta = ?, blood_loss_ml = ?, complications = ?,
                    mother_condition = ?, attendant_doctor_id = ?, attendant_name = ?, attendant_type = ?, father_name = ?,
                    permanent_address = ?, religion = ?, father_education = ?, mother_education = ?, father_occupation = ?,
                    mother_occupation = ?, mother_age_at_marriage = ?, informant_name = ?, amendment_count = amendment_count + 1
                WHERE id = ? AND hospital_id = ?
                """, r.surgeryId(), r.labourOnset(), Db.ts(r.labourOnsetAt()), Db.ts(r.deliveredAt()), r.mode(),
                blankToNull(r.lscsIndication()), gaWeeks, r.perineum(), blankToNull(r.placenta()), r.bloodLossMl(),
                blankToNull(r.complications()), blankToNull(r.motherCondition()), att.doctorId(), att.name(), att.type(),
                blankToNull(r.fatherName()), blankToNull(r.permanentAddress()), blankToNull(r.religion()),
                blankToNull(r.fatherEducation()), blankToNull(r.motherEducation()), blankToNull(r.fatherOccupation()),
                blankToNull(r.motherOccupation()), r.motherAgeAtMarriage(), blankToNull(r.informantName()), id, h);
        for (int i = 0; i < babies.size(); i++) {
            NewbornRequest b = r.babies().get(i);
            checkBaby(b);
            Map<String, Object> old = babies.get(i);
            if (old.get("baby_patient_id") != null && !"LIVE".equals(b.birthStatus())) {
                throw new BadRequestException("This baby is registered as a patient, so cannot be changed to a stillbirth here");
            }
            jdbc.update("""
                    UPDATE newborns SET sex = ?, weight_grams = ?, apgar_1 = ?, apgar_5 = ?, birth_status = ?, resuscitation = ?, notes = ?
                    WHERE id = ? AND hospital_id = ?
                    """, b.sex(), b.weightGrams(), b.apgar1(), b.apgar5(), b.birthStatus(),
                    b.resuscitation() == null ? "NONE" : b.resuscitation(), blankToNull(b.notes()), old.get("id"), h);
        }
        audit.record(h, me.userId(), "DELIVERY_CORRECTED", "ADMISSION", r.admissionId(), reason);
        return delivery(id);
    }

    private void checkDelivery(UUID h, DeliveryRequest r, UUID mother) {
        if (r.deliveredAt().isAfter(Instant.now().plusSeconds(300))) {
            throw new BadRequestException("The time of birth cannot be in the future");
        }
        if (r.labourOnsetAt() != null && r.labourOnsetAt().isAfter(r.deliveredAt())) {
            throw new BadRequestException("Labour cannot start after the birth");
        }
        if ("NO_LABOUR".equals(r.labourOnset()) && !"LSCS".equals(r.mode())) {
            throw new BadRequestException("Without labour, the baby can only be born by caesarean section");
        }
        if ("LSCS".equals(r.mode()) && (r.lscsIndication() == null || r.lscsIndication().isBlank())) {
            throw new BadRequestException("Write the indication for the caesarean section");
        }
        if (r.surgeryId() != null) {
            if (!"LSCS".equals(r.mode())) throw new BadRequestException("Only a caesarean delivery links to a theatre record");
            List<Map<String, Object>> s = jdbc.queryForList(
                    "SELECT patient_id, status FROM surgeries WHERE id = ? AND hospital_id = ?", r.surgeryId(), h);
            if (s.isEmpty()) throw new NotFoundException("Surgery not found");
            if (!mother.equals(s.get(0).get("patient_id"))) throw new BadRequestException("That surgery is of another patient");
            if ("CANCELLED".equals(s.get(0).get("status"))) throw new BadRequestException("That surgery was cancelled");
        }
    }

    private static void checkBaby(NewbornRequest b) {
        if ("STILLBIRTH".equals(b.birthStatus()) && ((b.apgar1() != null && b.apgar1() > 0) || (b.apgar5() != null && b.apgar5() > 0))) {
            throw new BadRequestException("A stillborn baby has an APGAR score of 0");
        }
        if ("LIVE".equals(b.birthStatus()) && (b.apgar1() == null || b.apgar5() == null)) {
            throw new BadRequestException("Enter the APGAR scores at 1 and 5 minutes for a live birth");
        }
    }

    private record Attendant(UUID doctorId, String name, String type) {
    }

    private Attendant attendant(UUID h, DeliveryRequest r) {
        if (r.attendantDoctorId() != null) {
            List<String> name = jdbc.queryForList("SELECT full_name FROM doctors WHERE id = ? AND hospital_id = ?",
                    String.class, r.attendantDoctorId(), h);
            if (name.isEmpty()) throw new BadRequestException("Choose a doctor of this hospital");
            return new Attendant(r.attendantDoctorId(), name.get(0), "DOCTOR");
        }
        if (r.attendantName() == null || r.attendantName().isBlank()) {
            throw new BadRequestException("Say who conducted the delivery");
        }
        return new Attendant(null, r.attendantName().trim(), r.attendantType() == null ? "NURSE_MIDWIFE" : r.attendantType());
    }

    @Transactional(readOnly = true)
    public DeliveryView delivery(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        List<DeliveryView> found = deliveries(h, " AND d.id = ?", id);
        if (found.isEmpty()) throw new NotFoundException("Delivery record not found");
        return found.get(0);
    }

    @Transactional(readOnly = true)
    public List<DeliveryView> deliveriesFor(UUID admissionId, UUID patientId) {
        UUID h = CurrentUser.get().hospitalId();
        if (admissionId != null) return deliveries(h, " AND d.admission_id = ?", admissionId);
        if (patientId != null) return deliveries(h, " AND d.patient_id = ?", patientId);
        return deliveries(h, " AND d.delivered_at >= ?", Db.ts(Instant.now().minusSeconds(30L * 86400)));
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> deliveryAmendments(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        lockless(h, "deliveries", id, "Delivery record not found");
        return amendments.list(h, "DELIVERY", id);
    }

    private List<DeliveryView> deliveries(UUID h, String where, Object arg) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT d.*, a.admission_number, p.first_name || ' ' || p.last_name AS mother_name, p.uhid, p.date_of_birth,
                       s.surgery_number, u.full_name AS recorded_by_name
                FROM deliveries d JOIN admissions a ON a.id = d.admission_id JOIN patients p ON p.id = d.patient_id
                LEFT JOIN surgeries s ON s.id = d.surgery_id LEFT JOIN user_accounts u ON u.id = d.recorded_by
                WHERE d.hospital_id = ?""" + where + " ORDER BY d.delivered_at DESC", h, arg);
        List<DeliveryView> out = new ArrayList<>();
        for (Map<String, Object> d : rows) {
            Instant delivered = instant(d.get("delivered_at"));
            List<NewbornView> babies = jdbc.query("""
                    SELECT n.*, p.uhid AS baby_uhid FROM newborns n LEFT JOIN patients p ON p.id = n.baby_patient_id
                    WHERE n.delivery_id = ? AND n.hospital_id = ? ORDER BY n.birth_order
                    """, (rs, i) -> newborn(rs), d.get("id"), h);
            out.add(new DeliveryView((UUID) d.get("id"), (UUID) d.get("admission_id"), (String) d.get("admission_number"),
                    (UUID) d.get("patient_id"), (String) d.get("mother_name"), (String) d.get("uhid"),
                    Db.ageOn(date(d.get("date_of_birth")), IndiaTime.dateOf(delivered)), (UUID) d.get("pregnancy_id"),
                    (UUID) d.get("surgery_id"), (String) d.get("surgery_number"), (String) d.get("labour_onset"),
                    instant(d.get("labour_onset_at")), delivered, (String) d.get("mode"), (String) d.get("lscs_indication"),
                    (Integer) d.get("ga_weeks"), (String) d.get("perineum"), (String) d.get("placenta"),
                    (Integer) d.get("blood_loss_ml"),
                    PregnancyMaths.postpartumHaemorrhage((String) d.get("mode"), (Integer) d.get("blood_loss_ml")),
                    (String) d.get("complications"), (String) d.get("mother_condition"), (UUID) d.get("attendant_doctor_id"),
                    (String) d.get("attendant_name"), (String) d.get("attendant_type"), (String) d.get("father_name"),
                    (String) d.get("permanent_address"), (String) d.get("religion"), (String) d.get("father_education"),
                    (String) d.get("mother_education"), (String) d.get("father_occupation"),
                    (String) d.get("mother_occupation"), (Integer) d.get("mother_age_at_marriage"),
                    (String) d.get("informant_name"), (String) d.get("recorded_by_name"), instant(d.get("created_at")),
                    (Integer) d.get("amendment_count"), babies));
        }
        return out;
    }

    private static NewbornView newborn(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new NewbornView(Db.uuid(rs, "id"), rs.getInt("birth_order"), rs.getString("register_number"),
                rs.getString("sex"), rs.getInt("weight_grams"), Db.integer(rs, "apgar_1"), Db.integer(rs, "apgar_5"),
                rs.getString("birth_status"), rs.getString("resuscitation"), rs.getString("notes"),
                Db.uuid(rs, "baby_patient_id"), rs.getString("baby_uhid"));
    }

    // ------------------------------------------------------------------ newborn registration and the birth register

    /** Gives a live-born baby their own UHID, once. The mother's mobile and address are copied. */
    @Transactional
    public DeliveryView registerBaby(UUID newbornId) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT n.id, n.delivery_id, n.sex, n.birth_status, n.baby_patient_id, n.birth_order, d.delivered_at, d.father_name,
                       p.first_name, p.last_name, p.phone, p.address, p.city, (SELECT count(*) FROM newborns x WHERE x.delivery_id = d.id) AS babies
                FROM newborns n JOIN deliveries d ON d.id = n.delivery_id JOIN patients p ON p.id = d.patient_id
                WHERE n.id = ? AND n.hospital_id = ? FOR UPDATE OF n
                """, newbornId, h);
        if (rows.isEmpty()) throw new NotFoundException("Newborn not found");
        Map<String, Object> n = rows.get(0);
        if (n.get("baby_patient_id") != null) throw new ConflictException("This baby is already registered as a patient");
        if (!"LIVE".equals(n.get("birth_status"))) throw new BadRequestException("Only a live-born baby is registered as a patient");
        Hospital hospital = hospitals.findById(h).orElseThrow();
        String uhid = hospital.getCode() + "-" + String.format("%06d", counters.next(h, "UHID"));
        Patient baby = new Patient(h, uhid, me.userId());
        long count = ((Number) n.get("babies")).longValue();
        String twin = count > 1 ? " (" + (char) ('A' + ((Integer) n.get("birth_order")) - 1) + ")" : "";
        baby.setFirstName(("Baby of " + n.get("first_name") + twin));
        baby.setLastName((String) n.get("last_name"));
        baby.setGender(switch ((String) n.get("sex")) {
            case "MALE" -> Gender.MALE;
            case "FEMALE" -> Gender.FEMALE;
            default -> Gender.OTHER;
        });
        baby.setDateOfBirth(IndiaTime.dateOf(instant(n.get("delivered_at"))));
        baby.setPhone((String) n.get("phone"));
        baby.setAddress((String) n.get("address"));
        baby.setCity((String) n.get("city"));
        baby.setEmergencyContactName(n.get("first_name") + " " + n.get("last_name") + " (mother)");
        baby.setEmergencyContactPhone((String) n.get("phone"));
        Patient saved = patients.saveAndFlush(baby);
        jdbc.update("UPDATE newborns SET baby_patient_id = ? WHERE id = ? AND hospital_id = ?", saved.getId(), newbornId, h);
        audit.record(h, me.userId(), "NEWBORN_REGISTERED", "PATIENT", saved.getId(), uhid);
        return delivery((UUID) n.get("delivery_id"));
    }

    @Transactional(readOnly = true)
    public List<BirthRow> births(LocalDate from, LocalDate to) {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate end = to == null ? IndiaTime.today() : to;
        LocalDate start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) throw new BadRequestException("The start date is after the end date");
        return jdbc.query("""
                SELECT n.id, n.register_number, d.delivered_at, n.sex, n.weight_grams, n.birth_status, d.mode,
                       m.first_name || ' ' || m.last_name AS mother_name, m.uhid AS mother_uhid, d.father_name, d.attendant_name,
                       d.id AS delivery_id, n.baby_patient_id, b.uhid AS baby_uhid
                FROM newborns n JOIN deliveries d ON d.id = n.delivery_id JOIN patients m ON m.id = d.patient_id
                LEFT JOIN patients b ON b.id = n.baby_patient_id
                WHERE n.hospital_id = ? AND d.delivered_at >= ? AND d.delivered_at < ?
                ORDER BY d.delivered_at, n.birth_order
                """, (rs, i) -> new BirthRow(Db.uuid(rs, "id"), rs.getString("register_number"), Db.instant(rs, "delivered_at"),
                rs.getString("sex"), rs.getInt("weight_grams"), rs.getString("birth_status"), rs.getString("mode"),
                rs.getString("mother_name"), rs.getString("mother_uhid"), rs.getString("father_name"),
                rs.getString("attendant_name"), Db.uuid(rs, "delivery_id"), Db.uuid(rs, "baby_patient_id"),
                rs.getString("baby_uhid")), h, Db.ts(IndiaTime.startOf(start)), Db.ts(IndiaTime.startOf(end.plusDays(1))));
    }

    @Transactional(readOnly = true)
    public BirthReport birthReport(UUID newbornId) {
        UUID h = CurrentUser.get().hospitalId();
        List<UUID> delivery = jdbc.queryForList("SELECT delivery_id FROM newborns WHERE id = ? AND hospital_id = ?", UUID.class, newbornId, h);
        if (delivery.isEmpty()) throw new NotFoundException("Newborn not found");
        DeliveryView d = delivery(delivery.get(0));
        NewbornView baby = d.babies().stream().filter(b -> b.id().equals(newbornId)).findFirst().orElseThrow();
        Hospital hospital = hospitals.findById(h).orElseThrow();
        Map<String, Object> mother = jdbc.queryForMap("SELECT address, city FROM patients WHERE id = ?", d.patientId());
        int living = 0;
        if (d.pregnancyId() != null) {
            Integer l = jdbc.queryForObject("SELECT living FROM pregnancies WHERE id = ?", Integer.class, d.pregnancyId());
            living = l == null ? 0 : l;
        }
        int liveNow = (int) d.babies().stream().filter(b -> "LIVE".equals(b.birthStatus())).count();
        return new BirthReport(baby, d, hospital.getName(), hospital.getAddress(), (String) mother.get("address"),
                (String) mother.get("city"), living + liveNow, d.gaWeeks());
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> lockPregnancy(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM pregnancies WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Pregnancy record not found");
        return rows.get(0);
    }

    private void lockless(UUID h, String table, UUID id, String message) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ? AND hospital_id = ?", Integer.class, id, h);
        if (n == null || n == 0) throw new NotFoundException(message);
    }

    static LocalDate date(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDate d) return d;
        return LocalDate.parse(v.toString());
    }

    static Instant instant(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Timestamp t) return t.toInstant();
        if (v instanceof java.time.OffsetDateTime o) return o.toInstant();
        return (Instant) v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
