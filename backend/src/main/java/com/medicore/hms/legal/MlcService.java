package com.medicore.hms.legal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.audit.AuditService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.patient.Gender;
import com.medicore.hms.patient.Patient;
import com.medicore.hms.patient.PatientRepository;
import com.medicore.hms.tenant.HospitalRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The medico-legal case (MLC) register. Casualty registers the case, the examining doctor records the findings and
 * signs, the police are informed, and the outcome is noted. A signed MLC is never edited or deleted: a change is an
 * amendment with a reason, and the whole previous version is kept. Every create, sign, amend, view and print is audited.
 *
 * <p>Who sees what: reception registers cases and keeps the register and the police letter, so it sees the arrival,
 * police and outcome details but not the doctor's examination findings and injuries. Doctors and the admin see the
 * whole record. Nurses see only that a patient is an MLC (the badge), which is what they need to keep clothes and
 * samples and to tell the doctor before a discharge or a death is recorded.
 */
@Service
public class MlcService {

    public static final List<String> CASE_TYPES = List.of("ROAD_ACCIDENT", "ASSAULT", "BURNS", "POISONING", "FALL",
            "DOG_BITE", "SNAKE_BITE", "SEXUAL_ASSAULT", "UNKNOWN_UNCONSCIOUS", "BROUGHT_DEAD", "HANGING", "DROWNING",
            "ELECTRIC_SHOCK", "OTHER");

    public static final Map<String, String> CASE_TYPE_LABELS = Map.ofEntries(
            Map.entry("ROAD_ACCIDENT", "Road traffic accident"), Map.entry("ASSAULT", "Assault"),
            Map.entry("BURNS", "Burns"), Map.entry("POISONING", "Poisoning"), Map.entry("FALL", "Fall"),
            Map.entry("DOG_BITE", "Dog bite"), Map.entry("SNAKE_BITE", "Snake bite"),
            Map.entry("SEXUAL_ASSAULT", "Sexual assault"), Map.entry("UNKNOWN_UNCONSCIOUS", "Unknown or unconscious patient"),
            Map.entry("BROUGHT_DEAD", "Brought dead"), Map.entry("HANGING", "Hanging"), Map.entry("DROWNING", "Drowning"),
            Map.entry("ELECTRIC_SHOCK", "Electric shock"), Map.entry("OTHER", "Other"));

    // ------------------------------------------------------------------ requests

    public record InjuryRequest(@NotBlank @Size(max = 120) String site, @Size(max = 60) String size,
                                @NotBlank @Pattern(regexp = "ABRASION|LACERATION|CONTUSION|INCISED|STAB|PUNCTURE|BURN|FRACTURE|BITE|OTHER") String nature,
                                @Size(max = 300) String notes) {
    }

    /** A patient nobody could name: registered with a placeholder name so treatment and the MLC can start. */
    public record UnknownPatientRequest(@NotNull Gender gender, @NotNull @Min(0) @Max(110) Integer approximateAge,
                                        @Size(max = 500) String description) {
    }

    public record MlcRequest(UUID patientId, @Valid UnknownPatientRequest unknownPatient,
                             UUID appointmentId, UUID admissionId,
                             @NotNull Instant arrivedAt,
                             @NotBlank @Pattern(regexp = "POLICE|RELATIVE|AMBULANCE_108|SELF|PASSER_BY|OTHER") String broughtBy,
                             @Size(max = 150) String broughtByName,
                             @Pattern(regexp = "^$|^[0-9]{10}$", message = "Enter a 10-digit number") String broughtByPhone,
                             @NotBlank @Pattern(regexp = "ROAD_ACCIDENT|ASSAULT|BURNS|POISONING|FALL|DOG_BITE|SNAKE_BITE|SEXUAL_ASSAULT|UNKNOWN_UNCONSCIOUS|BROUGHT_DEAD|HANGING|DROWNING|ELECTRIC_SHOCK|OTHER") String caseType,
                             @Size(max = 150) String caseTypeOther,
                             Instant incidentAt, @Size(max = 200) String incidentPlace,
                             @Size(max = 3000) String history,
                             @Size(max = 6000) String findings,
                             @Size(max = 40) List<@NotNull @Valid InjuryRequest> injuries,
                             UUID examiningDoctorId,
                             @Size(max = 150) String policeStation,
                             @Pattern(regexp = "^$|PHONE|WRITTEN|IN_PERSON") String intimationMode,
                             Instant intimatedAt,
                             @Size(max = 150) String policeOfficerName,
                             @Size(max = 30) String policeBuckleNumber,
                             @Pattern(regexp = "^$|ADMITTED|REFERRED|DISCHARGED|DIED|ABSCONDED") String outcome,
                             Instant outcomeAt,
                             @Size(max = 300) String outcomeNote,
                             @Size(max = 500) String amendmentReason) {
    }

    // ------------------------------------------------------------------ views

    public record Injury(String site, String size, String nature, String notes) {
    }

    public record MlcSummary(UUID id, String mlcNumber, String status, Instant arrivedAt, UUID patientId, String patientName,
                             String uhid, int age, String gender, boolean unknownPatient, String caseType,
                             String caseTypeLabel, String broughtBy, String broughtByName, String policeStation,
                             Instant intimatedAt, String outcome, String examiningDoctorName, UUID admissionId,
                             int amendmentCount) {
    }

    public record MlcDetail(UUID id, String mlcNumber, String status, UUID patientId, String patientName, String uhid,
                            int age, String gender, String patientAddress, String patientCity, String patientPhone,
                            boolean unknownPatient, UUID appointmentId, LocalDate visitDate, Integer tokenNumber,
                            UUID admissionId, String admissionNumber, Instant arrivedAt, String broughtBy,
                            String broughtByName, String broughtByPhone, String caseType, String caseTypeLabel,
                            String caseTypeOther, Instant incidentAt, String incidentPlace, String history,
                            String findings, List<Injury> injuries, boolean clinicalHidden, UUID examiningDoctorId,
                            String examiningDoctorName, String examiningDoctorQualification,
                            String examiningDoctorRegistration, String policeStation, String intimationMode,
                            Instant intimatedAt, String policeOfficerName, String policeBuckleNumber, String outcome,
                            Instant outcomeAt, String outcomeNote, String signedByName, Instant signedAt,
                            int amendmentCount, String createdByName, Instant createdAt, boolean canSign,
                            boolean canWriteFindings) {
    }

    /** What a record holds, kept whole in every amendment. */
    public record MlcSnapshot(Instant arrivedAt, String broughtBy, String broughtByName, String broughtByPhone,
                              String caseType, String caseTypeOther, Instant incidentAt, String incidentPlace,
                              String history, String findings, List<Injury> injuries, UUID examiningDoctorId,
                              String policeStation, String intimationMode, Instant intimatedAt,
                              String policeOfficerName, String policeBuckleNumber, String outcome, Instant outcomeAt,
                              String outcomeNote, UUID appointmentId, UUID admissionId) {
    }

    /** Only that the patient is an MLC: shown as a badge on the patient and the admission. */
    public record MlcFlag(UUID id, String mlcNumber, String caseTypeLabel, String status, Instant arrivedAt,
                          boolean policeInformed) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final ClinicalAmendments amendments;
    private final PatientRepository patients;
    private final HospitalRepository hospitals;
    private final ObjectMapper json;

    public MlcService(JdbcTemplate jdbc, CounterService counters, AuditService audit, ClinicalAmendments amendments,
                      PatientRepository patients, HospitalRepository hospitals, ObjectMapper json) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.amendments = amendments;
        this.patients = patients;
        this.hospitals = hospitals;
        this.json = json;
    }

    // ------------------------------------------------------------------ create and change

    @Transactional
    public MlcDetail create(MlcRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        if ((r.patientId() == null) == (r.unknownPatient() == null)) {
            throw new BadRequestException("Choose the registered patient, or register an unknown patient, not both");
        }
        checkTimes(r);
        boolean doctor = me.role() == Role.DOCTOR;
        UUID examining = r.examiningDoctorId();
        if (examining == null && doctor) examining = myDoctorId(me);
        if (examining != null) requireDoctor(h, examining);

        String fy = IndiaTime.financialYear(IndiaTime.dateOf(r.arrivedAt()));
        String number = "MLC/" + fy + "/" + String.format("%04d", counters.next(h, "MLC:" + fy));
        UUID patientId;
        boolean unknown = r.unknownPatient() != null;
        if (unknown) {
            patientId = registerUnknown(me, r.unknownPatient(), number);
        } else {
            patientId = r.patientId();
            Integer ok = jdbc.queryForObject("SELECT count(*) FROM patients WHERE id = ? AND hospital_id = ?",
                    Integer.class, patientId, h);
            if (ok == null || ok == 0) throw new NotFoundException("Patient not found");
        }
        checkLinks(h, patientId, r.appointmentId(), r.admissionId());

        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO medico_legal_cases (id, hospital_id, mlc_number, patient_id, appointment_id, admission_id,
                    unknown_patient, arrived_at, brought_by, brought_by_name, brought_by_phone, case_type, case_type_other,
                    incident_at, incident_place, history, findings, injuries, examining_doctor_id, police_station,
                    intimation_mode, intimated_at, police_officer_name, police_buckle_number, outcome, outcome_at,
                    outcome_note, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, patientId, r.appointmentId(), r.admissionId(), unknown, Db.ts(r.arrivedAt()),
                r.broughtBy(), clean(r.broughtByName()), clean(r.broughtByPhone()), r.caseType(), otherType(r),
                Db.ts(r.incidentAt()), clean(r.incidentPlace()), clean(r.history()),
                doctor ? clean(r.findings()) : null, toJson(doctor ? injuries(r) : List.of()), examining,
                clean(r.policeStation()), clean(r.intimationMode()), Db.ts(r.intimatedAt()), clean(r.policeOfficerName()),
                clean(r.policeBuckleNumber()), clean(r.outcome()), Db.ts(outcomeAt(r)), clean(r.outcomeNote()),
                me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "MLC_CREATED", "MLC", id, number + " " + CASE_TYPE_LABELS.get(r.caseType())
                + (unknown ? ", unknown patient" : ""));
        return detail(h, me, id);
    }

    /**
     * Changes a record. A draft is simply saved. A signed record needs a reason and keeps the version it replaces.
     * Only a doctor writes or changes the examination findings and injuries; for others they stay as they are.
     */
    @Transactional
    public MlcDetail update(UUID id, MlcRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> row = lock(h, id);
        if (r.patientId() != null && !r.patientId().equals(row.get("patient_id"))) {
            throw new BadRequestException("An MLC cannot be moved to another patient. Correct the patient's details instead.");
        }
        if (r.unknownPatient() != null) {
            throw new BadRequestException("The patient is already registered for this MLC. Correct the patient's details instead.");
        }
        checkTimes(r);
        UUID patientId = (UUID) row.get("patient_id");
        checkLinks(h, patientId, r.appointmentId(), r.admissionId());
        boolean doctor = me.role() == Role.DOCTOR;
        boolean signed = "SIGNED".equals(row.get("status"));
        MlcSnapshot before = snapshot(row);
        String findings = doctor ? clean(r.findings()) : before.findings();
        List<Injury> injuries = doctor ? injuries(r) : before.injuries();
        UUID examining = r.examiningDoctorId() == null ? before.examiningDoctorId() : r.examiningDoctorId();
        if (examining != null && !examining.equals(before.examiningDoctorId())) {
            if (signed) throw new BadRequestException("The examining doctor of a signed MLC cannot be changed");
            requireDoctor(h, examining);
        }
        MlcSnapshot after = new MlcSnapshot(r.arrivedAt(), r.broughtBy(), clean(r.broughtByName()), clean(r.broughtByPhone()),
                r.caseType(), otherType(r), r.incidentAt(), clean(r.incidentPlace()), clean(r.history()), findings,
                injuries, examining, clean(r.policeStation()), clean(r.intimationMode()), r.intimatedAt(),
                clean(r.policeOfficerName()), clean(r.policeBuckleNumber()), clean(r.outcome()), outcomeAt(r, before),
                clean(r.outcomeNote()), r.appointmentId(), r.admissionId());
        if (sameContent(before, after)) {
            throw new BadRequestException("Nothing has changed");
        }
        String reason = null;
        if (signed) {
            reason = ClinicalAmendments.requireReason(r.amendmentReason(), "MLC is signed and");
            amendments.record(me, "MLC", id, reason, before);
        }
        jdbc.update("""
                UPDATE medico_legal_cases SET appointment_id = ?, admission_id = ?, arrived_at = ?, brought_by = ?,
                    brought_by_name = ?, brought_by_phone = ?, case_type = ?, case_type_other = ?, incident_at = ?,
                    incident_place = ?, history = ?, findings = ?, injuries = ?, examining_doctor_id = ?, police_station = ?,
                    intimation_mode = ?, intimated_at = ?, police_officer_name = ?, police_buckle_number = ?, outcome = ?,
                    outcome_at = ?, outcome_note = ?, amendment_count = amendment_count + ?, updated_by = ?, updated_at = ?
                WHERE id = ? AND hospital_id = ?
                """, after.appointmentId(), after.admissionId(), Db.ts(after.arrivedAt()), after.broughtBy(),
                after.broughtByName(), after.broughtByPhone(), after.caseType(), after.caseTypeOther(),
                Db.ts(after.incidentAt()), after.incidentPlace(), after.history(), after.findings(),
                toJson(after.injuries()), after.examiningDoctorId(), after.policeStation(), after.intimationMode(),
                Db.ts(after.intimatedAt()), after.policeOfficerName(), after.policeBuckleNumber(), after.outcome(),
                Db.ts(after.outcomeAt()), after.outcomeNote(), signed ? 1 : 0, me.userId(), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), signed ? "MLC_AMENDED" : "MLC_UPDATED", "MLC", id,
                row.get("mlc_number") + (reason == null ? "" : ": " + shorten(reason, 400)));
        return detail(h, me, id);
    }

    /** The examining doctor signs. From then on the record changes only by amendment. */
    @Transactional
    public MlcDetail sign(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> row = lock(h, id);
        if ("SIGNED".equals(row.get("status"))) {
            throw new BadRequestException("This MLC is already signed. Make an amendment with a reason to change it.");
        }
        UUID myDoctor = myDoctorId(me);
        UUID examining = (UUID) row.get("examining_doctor_id");
        if (examining != null && !examining.equals(myDoctor)) {
            String name = jdbc.queryForObject("SELECT full_name FROM doctors WHERE id = ?", String.class, examining);
            throw new AccessDeniedException("Only the examining doctor (" + name + ") signs this MLC");
        }
        String findings = (String) row.get("findings");
        List<Injury> injuries = readInjuries((String) row.get("injuries"));
        if ((findings == null || findings.isBlank()) && injuries.isEmpty()) {
            throw new BadRequestException("Write the examination findings or the injuries before signing");
        }
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE medico_legal_cases SET status = 'SIGNED', examining_doctor_id = ?, signed_by = ?, signed_at = ?,
                    updated_by = ?, updated_at = ?
                WHERE id = ? AND hospital_id = ?
                """, myDoctor, me.userId(), Db.ts(now), me.userId(), Db.ts(now), id, h);
        audit.record(h, me.userId(), "MLC_SIGNED", "MLC", id, (String) row.get("mlc_number"));
        return detail(h, me, id);
    }

    // ------------------------------------------------------------------ reading

    /** Opening a record is recorded in the audit log. */
    @Transactional
    public MlcDetail view(UUID id) {
        CurrentUser me = CurrentUser.get();
        MlcDetail d = detail(me.hospitalId(), me, id);
        audit.record(me.hospitalId(), me.userId(), "MLC_VIEWED", "MLC", id, d.mlcNumber());
        return d;
    }

    /**
     * The record for printing: the full MLC record (doctors and the admin), or the police intimation letter. The
     * print is recorded in the audit log.
     */
    @Transactional
    public MlcDetail print(UUID id, String document) {
        CurrentUser me = CurrentUser.get();
        if (!"RECORD".equals(document) && !"POLICE_LETTER".equals(document)) {
            throw new BadRequestException("Choose the MLC record or the police letter");
        }
        if ("RECORD".equals(document) && me.role() != Role.DOCTOR && me.role() != Role.ADMIN) {
            throw new AccessDeniedException("The MLC record with the examination findings is printed by a doctor or the admin");
        }
        MlcDetail d = detail(me.hospitalId(), me, id);
        audit.record(me.hospitalId(), me.userId(), "MLC_PRINTED", "MLC", id,
                d.mlcNumber() + ("RECORD".equals(document) ? ", MLC record" : ", police intimation letter"));
        return d;
    }

    @Transactional
    public List<MlcSummary> register(YearMonth month, String type, String status, boolean forPrint) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        YearMonth m = month == null ? YearMonth.from(IndiaTime.today()) : month;
        StringBuilder sql = new StringBuilder(SUMMARY_SQL).append(" WHERE m.hospital_id = ? AND m.arrived_at >= ? AND m.arrived_at < ?");
        List<Object> args = new ArrayList<>(List.of(h, Db.ts(IndiaTime.startOf(m.atDay(1))),
                Db.ts(IndiaTime.startOf(m.plusMonths(1).atDay(1)))));
        if (type != null && !type.isBlank()) {
            if (!CASE_TYPES.contains(type)) throw new BadRequestException("Unknown type of case");
            sql.append(" AND m.case_type = ?");
            args.add(type);
        }
        if (status != null && !status.isBlank()) {
            switch (status) {
                case "DRAFT", "SIGNED" -> {
                    sql.append(" AND m.status = ?");
                    args.add(status);
                }
                case "POLICE_PENDING" -> sql.append(" AND m.intimated_at IS NULL");
                case "OUTCOME_PENDING" -> sql.append(" AND m.outcome IS NULL");
                default -> throw new BadRequestException("Unknown status");
            }
        }
        sql.append(" ORDER BY m.arrived_at, m.mlc_number LIMIT 1000");
        List<MlcSummary> rows = jdbc.query(sql.toString(), (rs, i) -> summary(rs), args.toArray());
        String what = m + (type == null || type.isBlank() ? "" : ", " + CASE_TYPE_LABELS.get(type))
                + (status == null || status.isBlank() ? "" : ", " + status) + ", " + rows.size() + " cases";
        audit.record(h, me.userId(), forPrint ? "MLC_REGISTER_PRINTED" : "MLC_REGISTER_VIEWED", "MLC", null, what);
        return rows;
    }

    /** The MLCs of a patient, or of an admission (linked to it, or arriving up to two days before it). */
    @Transactional(readOnly = true)
    public List<MlcFlag> flags(UUID patientId, UUID admissionId) {
        UUID h = CurrentUser.get().hospitalId();
        if (admissionId != null) {
            return jdbc.query("""
                    SELECT m.id, m.mlc_number, m.case_type, m.status, m.arrived_at, m.intimated_at FROM medico_legal_cases m
                    JOIN admissions a ON a.id = ? AND a.hospital_id = m.hospital_id
                    WHERE m.hospital_id = ? AND (m.admission_id = a.id OR (m.patient_id = a.patient_id
                        AND m.arrived_at >= a.admitted_at - interval '2 days'
                        AND m.arrived_at <= COALESCE(a.discharged_at, now())))
                    ORDER BY m.arrived_at DESC
                    """, (rs, i) -> flag(rs), admissionId, h);
        }
        if (patientId != null) {
            return jdbc.query("""
                    SELECT m.id, m.mlc_number, m.case_type, m.status, m.arrived_at, m.intimated_at FROM medico_legal_cases m
                    WHERE m.hospital_id = ? AND m.patient_id = ? ORDER BY m.arrived_at DESC
                    """, (rs, i) -> flag(rs), h, patientId);
        }
        throw new BadRequestException("Give a patient or an admission");
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> amendmentsOf(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        Integer n = jdbc.queryForObject("SELECT count(*) FROM medico_legal_cases WHERE id = ? AND hospital_id = ?",
                Integer.class, id, h);
        if (n == null || n == 0) throw new NotFoundException("MLC not found");
        return amendments.list(h, "MLC", id);
    }

    private MlcDetail detail(UUID h, CurrentUser me, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT m.*, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth, p.gender,
                       p.address, p.city, p.phone, ap.appointment_date, ap.token_number, a.admission_number,
                       d.full_name AS doctor_name, d.qualification, d.registration_number, d.user_id AS doctor_user_id,
                       su.full_name AS signed_by_name, cu.full_name AS created_by_name
                FROM medico_legal_cases m
                JOIN patients p ON p.id = m.patient_id
                LEFT JOIN appointments ap ON ap.id = m.appointment_id
                LEFT JOIN admissions a ON a.id = m.admission_id
                LEFT JOIN doctors d ON d.id = m.examining_doctor_id
                LEFT JOIN user_accounts su ON su.id = m.signed_by
                LEFT JOIN user_accounts cu ON cu.id = m.created_by
                WHERE m.id = ? AND m.hospital_id = ?
                """, id, h);
        if (rows.isEmpty()) throw new NotFoundException("MLC not found");
        Map<String, Object> m = rows.get(0);
        boolean clinicalView = me.role() == Role.DOCTOR || me.role() == Role.ADMIN;
        boolean signed = "SIGNED".equals(m.get("status"));
        UUID doctorUser = (UUID) m.get("doctor_user_id");
        boolean canSign = !signed && me.role() == Role.DOCTOR && (doctorUser == null || doctorUser.equals(me.userId()));
        String caseType = (String) m.get("case_type");
        LocalDate dob = ((java.sql.Date) m.get("date_of_birth")).toLocalDate();
        return new MlcDetail(id, (String) m.get("mlc_number"), (String) m.get("status"), (UUID) m.get("patient_id"),
                (String) m.get("patient_name"), (String) m.get("uhid"), Db.ageOn(dob, IndiaTime.today()),
                (String) m.get("gender"), (String) m.get("address"), (String) m.get("city"), (String) m.get("phone"),
                (Boolean) m.get("unknown_patient"), (UUID) m.get("appointment_id"),
                m.get("appointment_date") == null ? null : ((java.sql.Date) m.get("appointment_date")).toLocalDate(),
                (Integer) m.get("token_number"), (UUID) m.get("admission_id"), (String) m.get("admission_number"),
                instant(m.get("arrived_at")), (String) m.get("brought_by"), (String) m.get("brought_by_name"),
                (String) m.get("brought_by_phone"), caseType, CASE_TYPE_LABELS.get(caseType),
                (String) m.get("case_type_other"), instant(m.get("incident_at")), (String) m.get("incident_place"),
                (String) m.get("history"), clinicalView ? (String) m.get("findings") : null,
                clinicalView ? readInjuries((String) m.get("injuries")) : List.of(), !clinicalView,
                (UUID) m.get("examining_doctor_id"), (String) m.get("doctor_name"), (String) m.get("qualification"),
                (String) m.get("registration_number"), (String) m.get("police_station"),
                (String) m.get("intimation_mode"), instant(m.get("intimated_at")), (String) m.get("police_officer_name"),
                (String) m.get("police_buckle_number"), (String) m.get("outcome"), instant(m.get("outcome_at")),
                (String) m.get("outcome_note"), (String) m.get("signed_by_name"), instant(m.get("signed_at")),
                (Integer) m.get("amendment_count"), (String) m.get("created_by_name"), instant(m.get("created_at")),
                canSign, me.role() == Role.DOCTOR);
    }

    // ------------------------------------------------------------------ helpers

    private static final String SUMMARY_SQL = """
            SELECT m.id, m.mlc_number, m.status, m.arrived_at, m.patient_id, p.first_name || ' ' || p.last_name AS patient_name,
                   p.uhid, p.date_of_birth, p.gender, m.unknown_patient, m.case_type, m.case_type_other, m.brought_by,
                   m.brought_by_name, m.police_station, m.intimated_at, m.outcome, d.full_name AS doctor_name,
                   m.admission_id, m.amendment_count
            FROM medico_legal_cases m
            JOIN patients p ON p.id = m.patient_id
            LEFT JOIN doctors d ON d.id = m.examining_doctor_id
            """;

    private static MlcSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        String type = rs.getString("case_type");
        String other = rs.getString("case_type_other");
        return new MlcSummary(Db.uuid(rs, "id"), rs.getString("mlc_number"), rs.getString("status"),
                Db.instant(rs, "arrived_at"), Db.uuid(rs, "patient_id"), rs.getString("patient_name"), rs.getString("uhid"),
                Db.ageOn(Db.date(rs, "date_of_birth"), IndiaTime.today()), rs.getString("gender"),
                rs.getBoolean("unknown_patient"), type, "OTHER".equals(type) && other != null ? other : CASE_TYPE_LABELS.get(type),
                rs.getString("brought_by"), rs.getString("brought_by_name"), rs.getString("police_station"),
                Db.instant(rs, "intimated_at"), rs.getString("outcome"), rs.getString("doctor_name"),
                Db.uuid(rs, "admission_id"), rs.getInt("amendment_count"));
    }

    private static MlcFlag flag(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new MlcFlag(Db.uuid(rs, "id"), rs.getString("mlc_number"), CASE_TYPE_LABELS.get(rs.getString("case_type")),
                rs.getString("status"), Db.instant(rs, "arrived_at"), Db.instant(rs, "intimated_at") != null);
    }

    private UUID registerUnknown(CurrentUser me, UnknownPatientRequest u, String mlcNumber) {
        UUID h = me.hospitalId();
        String code = hospitals.findById(h).orElseThrow().getCode();
        String uhid = code + "-" + String.format("%06d", counters.next(h, "UHID"));
        Patient p = new Patient(h, uhid, me.userId());
        p.setFirstName("Unknown");
        String sex = switch (u.gender()) {
            case MALE -> "male";
            case FEMALE -> "female";
            default -> "person";
        };
        p.setLastName(sex + " (" + mlcNumber + ")");
        p.setGender(u.gender());
        p.setDateOfBirth(IndiaTime.today().minusYears(u.approximateAge()));
        // No number is known yet: reception enters the family's mobile once someone comes forward.
        p.setPhone("0000000000");
        p.setMedicalHistory(shorten("Unknown patient registered for " + mlcNumber + ", age about " + u.approximateAge()
                + " years." + (u.description() == null || u.description().isBlank() ? "" : " Identification: " + u.description().trim()), 2000));
        Patient saved = patients.saveAndFlush(p);
        audit.record(h, me.userId(), "PATIENT_REGISTERED", "PATIENT", saved.getId(), uhid + " unknown patient for " + mlcNumber);
        return saved.getId();
    }

    private void checkTimes(MlcRequest r) {
        Instant soon = Instant.now().plusSeconds(300);
        if (r.arrivedAt().isAfter(soon)) throw new BadRequestException("The arrival time cannot be in the future");
        if (r.incidentAt() != null && r.incidentAt().isAfter(r.arrivedAt().plusSeconds(60))) {
            throw new BadRequestException("The incident happened before the patient arrived. Check the incident time.");
        }
        if (r.intimatedAt() != null) {
            if (r.intimatedAt().isAfter(soon)) throw new BadRequestException("The police intimation time cannot be in the future");
            if (r.intimatedAt().isBefore(r.arrivedAt().minusSeconds(3600))) {
                throw new BadRequestException("The police were informed after the patient arrived. Check the intimation time.");
            }
            if (r.policeStation() == null || r.policeStation().isBlank()) {
                throw new BadRequestException("Write which police station was informed");
            }
        }
        if (r.outcomeAt() != null && r.outcomeAt().isAfter(soon)) {
            throw new BadRequestException("The outcome time cannot be in the future");
        }
        if ("OTHER".equals(r.caseType()) && (r.caseTypeOther() == null || r.caseTypeOther().isBlank())) {
            throw new BadRequestException("Write what kind of case it is");
        }
        if ("REFERRED".equals(r.outcome()) && (r.outcomeNote() == null || r.outcomeNote().isBlank())) {
            throw new BadRequestException("Write where the patient was referred");
        }
    }

    private void checkLinks(UUID h, UUID patientId, UUID appointmentId, UUID admissionId) {
        if (appointmentId != null) {
            List<UUID> p = jdbc.queryForList("SELECT patient_id FROM appointments WHERE id = ? AND hospital_id = ?",
                    UUID.class, appointmentId, h);
            if (p.isEmpty()) throw new NotFoundException("OPD visit not found");
            if (!p.get(0).equals(patientId)) throw new BadRequestException("This OPD visit belongs to another patient");
        }
        if (admissionId != null) {
            List<UUID> p = jdbc.queryForList("SELECT patient_id FROM admissions WHERE id = ? AND hospital_id = ?",
                    UUID.class, admissionId, h);
            if (p.isEmpty()) throw new NotFoundException("Admission not found");
            if (!p.get(0).equals(patientId)) throw new BadRequestException("This admission belongs to another patient");
        }
    }

    private UUID myDoctorId(CurrentUser me) {
        List<UUID> d = jdbc.queryForList("SELECT id FROM doctors WHERE user_id = ? AND hospital_id = ?", UUID.class,
                me.userId(), me.hospitalId());
        if (d.isEmpty()) throw new AccessDeniedException("Only a doctor on the hospital's list signs an MLC");
        return d.get(0);
    }

    private void requireDoctor(UUID h, UUID doctorId) {
        Integer ok = jdbc.queryForObject("SELECT count(*) FROM doctors WHERE id = ? AND hospital_id = ?", Integer.class, doctorId, h);
        if (ok == null || ok == 0) throw new BadRequestException("Choose the examining doctor from the hospital's doctors");
    }

    private Map<String, Object> lock(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM medico_legal_cases WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("MLC not found");
        return rows.get(0);
    }

    private MlcSnapshot snapshot(Map<String, Object> m) {
        return new MlcSnapshot(instant(m.get("arrived_at")), (String) m.get("brought_by"), (String) m.get("brought_by_name"),
                (String) m.get("brought_by_phone"), (String) m.get("case_type"), (String) m.get("case_type_other"),
                instant(m.get("incident_at")), (String) m.get("incident_place"), (String) m.get("history"),
                (String) m.get("findings"), readInjuries((String) m.get("injuries")), (UUID) m.get("examining_doctor_id"),
                (String) m.get("police_station"), (String) m.get("intimation_mode"), instant(m.get("intimated_at")),
                (String) m.get("police_officer_name"), (String) m.get("police_buckle_number"), (String) m.get("outcome"),
                instant(m.get("outcome_at")), (String) m.get("outcome_note"), (UUID) m.get("appointment_id"),
                (UUID) m.get("admission_id"));
    }

    private static boolean sameContent(MlcSnapshot a, MlcSnapshot b) {
        return Objects.equals(second(a.arrivedAt()), second(b.arrivedAt())) && Objects.equals(a.broughtBy(), b.broughtBy())
                && Objects.equals(a.broughtByName(), b.broughtByName()) && Objects.equals(a.broughtByPhone(), b.broughtByPhone())
                && Objects.equals(a.caseType(), b.caseType()) && Objects.equals(a.caseTypeOther(), b.caseTypeOther())
                && Objects.equals(second(a.incidentAt()), second(b.incidentAt())) && Objects.equals(a.incidentPlace(), b.incidentPlace())
                && Objects.equals(a.history(), b.history()) && Objects.equals(a.findings(), b.findings())
                && Objects.equals(a.injuries(), b.injuries()) && Objects.equals(a.examiningDoctorId(), b.examiningDoctorId())
                && Objects.equals(a.policeStation(), b.policeStation()) && Objects.equals(a.intimationMode(), b.intimationMode())
                && Objects.equals(second(a.intimatedAt()), second(b.intimatedAt()))
                && Objects.equals(a.policeOfficerName(), b.policeOfficerName())
                && Objects.equals(a.policeBuckleNumber(), b.policeBuckleNumber()) && Objects.equals(a.outcome(), b.outcome())
                && Objects.equals(second(a.outcomeAt()), second(b.outcomeAt())) && Objects.equals(a.outcomeNote(), b.outcomeNote())
                && Objects.equals(a.appointmentId(), b.appointmentId()) && Objects.equals(a.admissionId(), b.admissionId());
    }

    private static Long second(Instant i) {
        return i == null ? null : i.getEpochSecond();
    }

    private static String otherType(MlcRequest r) {
        return "OTHER".equals(r.caseType()) ? clean(r.caseTypeOther()) : null;
    }

    private static Instant outcomeAt(MlcRequest r) {
        if (r.outcome() == null || r.outcome().isBlank()) return null;
        return r.outcomeAt() != null ? r.outcomeAt() : Instant.now();
    }

    private static Instant outcomeAt(MlcRequest r, MlcSnapshot before) {
        if (r.outcome() == null || r.outcome().isBlank()) return null;
        if (r.outcomeAt() != null) return r.outcomeAt();
        return r.outcome().equals(before.outcome()) && before.outcomeAt() != null ? before.outcomeAt() : Instant.now();
    }

    private static List<Injury> injuries(MlcRequest r) {
        if (r.injuries() == null) return List.of();
        return r.injuries().stream().map(i -> new Injury(i.site().trim(), clean(i.size()), i.nature(), clean(i.notes()))).toList();
    }

    private List<Injury> readInjuries(String value) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return json.readValue(value, new TypeReference<List<Injury>>() { });
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Instant instant(Object ts) {
        return ts == null ? null : ((java.sql.Timestamp) ts).toInstant();
    }

    static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
