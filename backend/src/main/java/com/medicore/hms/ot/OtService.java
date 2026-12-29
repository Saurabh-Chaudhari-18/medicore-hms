package com.medicore.hms.ot;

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
import com.medicore.hms.identity.Role;
import com.medicore.hms.ipd.IpdService;
import com.medicore.hms.legal.ConsentService;
import com.medicore.hms.legal.ConsentService.SurgeryConsentGate;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Operation theatre: rooms, the procedure list with charges, surgery bookings, the day's schedule board,
 * consent, the WHO surgical safety checklist, the operation note, and the theatre charge on the IPD bill.
 */
@Service
public class OtService {

    // ------------------------------------------------------------------ WHO checklist

    public record ChecklistItem(String key, String label, List<String> options) {
    }

    public record ChecklistPhaseSpec(String phase, String title, List<ChecklistItem> items) {
    }

    public static final Map<String, String> OPTION_LABELS = Map.of(
            "YES", "Yes", "NO", "No", "NOT_APPLICABLE", "Not applicable",
            "YES_EQUIPMENT_READY", "Yes, and equipment and help are available",
            "YES_ACCESS_PLANNED", "Yes, and two IV lines or central access and fluids are planned",
            "NONE", "None", "REPORTED", "Yes, written in remarks");

    /** The WHO surgical safety checklist (2009), in the order the theatre team says it. */
    public static final List<ChecklistPhaseSpec> CHECKLIST = List.of(
            new ChecklistPhaseSpec("SIGN_IN", "Sign in: before induction of anaesthesia", List.of(
                    new ChecklistItem("identity", "Patient has confirmed identity, site, procedure and consent", List.of("YES")),
                    new ChecklistItem("site_marked", "Site marked", List.of("YES", "NOT_APPLICABLE")),
                    new ChecklistItem("anaesthesia_check", "Anaesthesia machine and medication check complete", List.of("YES")),
                    new ChecklistItem("pulse_oximeter", "Pulse oximeter on the patient and working", List.of("YES")),
                    new ChecklistItem("allergy", "Does the patient have a known allergy?", List.of("NO", "YES")),
                    new ChecklistItem("airway", "Difficult airway or aspiration risk?", List.of("NO", "YES_EQUIPMENT_READY")),
                    new ChecklistItem("blood_loss", "Risk of more than 500 ml blood loss (7 ml/kg in children)?",
                            List.of("NO", "YES_ACCESS_PLANNED")))),
            new ChecklistPhaseSpec("TIME_OUT", "Time out: before skin incision", List.of(
                    new ChecklistItem("team_introduced", "All team members have introduced themselves by name and role", List.of("YES")),
                    new ChecklistItem("confirm_patient", "Surgeon, anaesthetist and nurse confirm patient, site and procedure", List.of("YES")),
                    new ChecklistItem("antibiotic", "Antibiotic prophylaxis given within the last 60 minutes", List.of("YES", "NOT_APPLICABLE")),
                    new ChecklistItem("surgeon_review", "Surgeon: critical or unexpected steps, case duration, expected blood loss", List.of("YES")),
                    new ChecklistItem("anaesthetist_review", "Anaesthetist: any patient-specific concerns", List.of("YES")),
                    new ChecklistItem("nursing_review", "Nursing team: sterility confirmed (with indicator results), equipment issues or concerns", List.of("YES")),
                    new ChecklistItem("imaging", "Essential imaging displayed", List.of("YES", "NOT_APPLICABLE")))),
            new ChecklistPhaseSpec("SIGN_OUT", "Sign out: before the patient leaves the theatre", List.of(
                    new ChecklistItem("procedure_recorded", "Nurse confirms the name of the procedure as recorded", List.of("YES")),
                    new ChecklistItem("counts", "Instrument, sponge and needle counts are correct", List.of("YES", "NOT_APPLICABLE")),
                    new ChecklistItem("specimen", "Specimen labelled, with the patient's name", List.of("YES", "NOT_APPLICABLE")),
                    new ChecklistItem("equipment", "Any equipment problems to be addressed?", List.of("NONE", "REPORTED")),
                    new ChecklistItem("recovery", "Surgeon, anaesthetist and nurse reviewed key concerns for recovery", List.of("YES")))));

    private static final List<String> PHASES = List.of("SIGN_IN", "TIME_OUT", "SIGN_OUT");

    // ------------------------------------------------------------------ requests

    public record RoomRequest(@NotBlank @Size(max = 60) String name, @Size(max = 200) String description, Boolean active) {
    }

    public record ProcedureRequest(@NotBlank @Size(max = 150) String name, @NotBlank @Size(max = 100) String speciality,
                                   @NotNull @Min(5) @Max(720) Integer typicalMinutes,
                                   @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal defaultCharge,
                                   Boolean active) {
    }

    public record BookRequest(@NotNull UUID patientId, UUID admissionId, @NotNull UUID otRoomId, @NotNull UUID procedureId,
                              @Size(max = 200) String plannedProcedure, @NotNull LocalDate scheduledDate,
                              @NotNull LocalTime startTime, @Min(5) @Max(720) Integer expectedMinutes,
                              @NotNull UUID surgeonId, @Size(max = 150) String assistantName,
                              @Size(max = 150) String anaesthetistName,
                              @NotBlank @Pattern(regexp = "GENERAL|SPINAL|EPIDURAL|COMBINED_SPINAL_EPIDURAL|REGIONAL_BLOCK|LOCAL|SEDATION") String anaesthesiaType,
                              @NotBlank @Pattern(regexp = "ELECTIVE|EMERGENCY") String priority,
                              @Size(max = 300) String preOpDiagnosis) {
    }

    public record CancelRequest(@NotBlank @Size(max = 300) String reason) {
    }

    public record ChargeUpdateRequest(@NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal chargeAmount) {
    }

    public record ConsentRequest(@NotBlank @Size(max = 150) String givenBy,
                                 @NotBlank @Size(max = 40) String relationship,
                                 @NotNull Instant consentAt,
                                 @NotBlank @Size(max = 150) String witness,
                                 @Size(max = 500) String correctionReason) {
    }

    /** Going into theatre. Without both signed consents, only the operating surgeon may go ahead in an emergency, with a reason. */
    public record StartRequest(@Size(max = 500) String emergencyOverrideReason) {
    }

    public record ChecklistRequest(@NotNull Map<String, String> answers, @Size(max = 500) String remarks) {
    }

    public record NoteRequest(@Size(max = 300) String procedureDone, @Size(max = 200) String incision,
                              @Size(max = 6000) String findings, @Size(max = 8000) String steps,
                              @Size(max = 500) String implants, @Min(0) @Max(10000) Integer bloodLossMl,
                              @Size(max = 200) String drains, @Size(max = 300) String specimens,
                              @Size(max = 1000) String complications, @Size(max = 6000) String postOpInstructions,
                              @Size(max = 500) String amendmentReason) {
    }

    // ------------------------------------------------------------------ views

    public record RoomView(UUID id, String name, String description, boolean active) {
    }

    public record ProcedureView(UUID id, String name, String speciality, int typicalMinutes, BigDecimal defaultCharge,
                                boolean active) {
    }

    public record SurgerySummary(UUID id, String surgeryNumber, String status, String priority, LocalDate scheduledDate,
                                 LocalTime startTime, LocalTime endTime, int expectedMinutes, UUID otRoomId,
                                 String otRoomName, UUID patientId, String patientName, String uhid, int age,
                                 String gender, UUID admissionId, String bedCode, UUID procedureId,
                                 String procedureName, String plannedProcedure, UUID surgeonId, String surgeonName,
                                 String assistantName, String anaesthetistName, String anaesthesiaType,
                                 boolean consentRecorded, int checklistDone, BigDecimal chargeAmount,
                                 Instant startedAt, Instant completedAt, String cancelReason) {
    }

    public record RoomDay(RoomView room, List<SurgerySummary> surgeries) {
    }

    public record Schedule(LocalDate date, int scheduled, int inTheatre, int completed, int cancelled,
                           List<RoomDay> rooms) {
    }

    public record Consent(String givenBy, String relationship, Instant consentAt, String witness, String recordedByName) {
    }

    public record ChecklistPhaseView(String phase, String title, List<ChecklistItem> items, Map<String, String> answers,
                                     String remarks, String completedByName, Instant completedAt) {
    }

    public record NoteView(String status, String procedureDone, String incision, String findings, String steps,
                           String implants, Integer bloodLossMl, String drains, String specimens, String complications,
                           String postOpInstructions, String writtenByName, String signedByName, Instant signedAt,
                           int amendmentCount, Instant updatedAt) {
    }

    /** What an operation note holds, kept whole in every correction. */
    public record NoteSnapshot(String procedureDone, String incision, String findings, String steps, String implants,
                               Integer bloodLossMl, String drains, String specimens, String complications,
                               String postOpInstructions) {
    }

    public record ConsentOverride(String reason, String byName, Instant at) {
    }

    public record SurgeryDetail(SurgerySummary surgery, String preOpDiagnosis, String allergies, String bloodGroup,
                                String surgeonQualification, String surgeonRegistration, Consent consent,
                                List<ChecklistPhaseView> checklist, NoteView note, boolean chargePosted,
                                Instant chargePostedAt, String completedByName, String cancelledByName,
                                boolean canWriteNote, SurgeryConsentGate consentForms, ConsentOverride consentOverride,
                                boolean canOverrideConsent) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final IpdService ipd;
    private final ClinicalAmendments amendments;
    private final ObjectMapper json;
    private final ConsentService consents;

    public OtService(JdbcTemplate jdbc, CounterService counters, AuditService audit, IpdService ipd,
                     ClinicalAmendments amendments, ObjectMapper json, ConsentService consents) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.ipd = ipd;
        this.amendments = amendments;
        this.json = json;
        this.consents = consents;
    }

    // ------------------------------------------------------------------ rooms and procedures

    @Transactional(readOnly = true)
    public List<RoomView> rooms(boolean includeInactive) {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("SELECT id, name, description, active FROM ot_rooms WHERE hospital_id = ?"
                        + (includeInactive ? "" : " AND active") + " ORDER BY sort_order, name",
                (rs, i) -> new RoomView(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("description"),
                        rs.getBoolean("active")), h);
    }

    @Transactional
    public RoomView saveRoom(UUID id, RoomRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        String name = r.name().trim();
        Integer clash = jdbc.queryForObject(
                "SELECT count(*) FROM ot_rooms WHERE hospital_id = ? AND lower(name) = lower(?) AND id <> ?",
                Integer.class, h, name, id == null ? new UUID(0, 0) : id);
        if (clash != null && clash > 0) {
            throw new ConflictException("There is already a theatre called " + name);
        }
        boolean active = r.active() == null || r.active();
        if (id == null) {
            id = UUID.randomUUID();
            Integer order = jdbc.queryForObject("SELECT COALESCE(max(sort_order), 0) + 1 FROM ot_rooms WHERE hospital_id = ?",
                    Integer.class, h);
            jdbc.update("INSERT INTO ot_rooms (id, hospital_id, name, description, active, sort_order) VALUES (?, ?, ?, ?, ?, ?)",
                    id, h, name, blankToNull(r.description()), active, order);
            audit.record(h, me.userId(), "OT_ROOM_ADDED", "OT_ROOM", id, name);
        } else {
            int n = jdbc.update("UPDATE ot_rooms SET name = ?, description = ?, active = ? WHERE id = ? AND hospital_id = ?",
                    name, blankToNull(r.description()), active, id, h);
            if (n == 0) throw new NotFoundException("Theatre not found");
            audit.record(h, me.userId(), "OT_ROOM_UPDATED", "OT_ROOM", id, name + (active ? "" : " (inactive)"));
        }
        return new RoomView(id, name, blankToNull(r.description()), active);
    }

    @Transactional(readOnly = true)
    public List<ProcedureView> procedures(boolean includeInactive) {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("SELECT id, name, speciality, typical_minutes, default_charge, active FROM ot_procedures "
                        + "WHERE hospital_id = ?" + (includeInactive ? "" : " AND active") + " ORDER BY speciality, name",
                (rs, i) -> procedure(rs), h);
    }

    private static ProcedureView procedure(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ProcedureView(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("speciality"),
                rs.getInt("typical_minutes"), Db.money(rs, "default_charge"), rs.getBoolean("active"));
    }

    @Transactional
    public ProcedureView saveProcedure(UUID id, ProcedureRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        String name = r.name().trim();
        Integer clash = jdbc.queryForObject(
                "SELECT count(*) FROM ot_procedures WHERE hospital_id = ? AND lower(name) = lower(?) AND id <> ?",
                Integer.class, h, name, id == null ? new UUID(0, 0) : id);
        if (clash != null && clash > 0) {
            throw new ConflictException("The procedure list already has " + name);
        }
        boolean active = r.active() == null || r.active();
        BigDecimal charge = r.defaultCharge().setScale(2, java.math.RoundingMode.HALF_UP);
        if (id == null) {
            id = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO ot_procedures (id, hospital_id, name, speciality, typical_minutes, default_charge, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, id, h, name, r.speciality().trim(), r.typicalMinutes(), charge, active);
            audit.record(h, me.userId(), "OT_PROCEDURE_ADDED", "OT_PROCEDURE", id, name + " ₹" + charge);
        } else {
            List<Map<String, Object>> old = jdbc.queryForList(
                    "SELECT default_charge FROM ot_procedures WHERE id = ? AND hospital_id = ?", id, h);
            if (old.isEmpty()) throw new NotFoundException("Procedure not found");
            jdbc.update("""
                    UPDATE ot_procedures SET name = ?, speciality = ?, typical_minutes = ?, default_charge = ?, active = ?
                    WHERE id = ? AND hospital_id = ?
                    """, name, r.speciality().trim(), r.typicalMinutes(), charge, active, id, h);
            audit.record(h, me.userId(), "OT_PROCEDURE_UPDATED", "OT_PROCEDURE", id,
                    name + " ₹" + old.get(0).get("default_charge") + " → ₹" + charge + (active ? "" : " (inactive)"));
        }
        return new ProcedureView(id, name, r.speciality().trim(), r.typicalMinutes(), charge, active);
    }

    // ------------------------------------------------------------------ schedule

    @Transactional(readOnly = true)
    public Schedule schedule(LocalDate date) {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate day = date == null ? IndiaTime.today() : date;
        List<SurgerySummary> all = jdbc.query(SUMMARY_SQL + " WHERE s.hospital_id = ? AND s.scheduled_date = ? ORDER BY s.start_time",
                (rs, i) -> summary(rs), h, day);
        Map<UUID, RoomDay> rooms = new LinkedHashMap<>();
        for (RoomView room : rooms(true)) {
            rooms.put(room.id(), new RoomDay(room, new ArrayList<>()));
        }
        for (SurgerySummary s : all) {
            RoomDay rd = rooms.get(s.otRoomId());
            if (rd != null) rd.surgeries().add(s);
        }
        // An inactive theatre with nothing booked that day is left off the board.
        List<RoomDay> shown = rooms.values().stream().filter(rd -> rd.room().active() || !rd.surgeries().isEmpty()).toList();
        return new Schedule(day, count(all, "SCHEDULED"), count(all, "IN_THEATRE"), count(all, "COMPLETED"),
                count(all, "CANCELLED"), shown);
    }

    private static int count(List<SurgerySummary> list, String status) {
        return (int) list.stream().filter(s -> s.status().equals(status)).count();
    }

    @Transactional(readOnly = true)
    public List<SurgerySummary> list(UUID patientId, UUID admissionId) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder(SUMMARY_SQL).append(" WHERE s.hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (admissionId != null) {
            sql.append(" AND s.admission_id = ?");
            args.add(admissionId);
        } else if (patientId != null) {
            sql.append(" AND s.patient_id = ?");
            args.add(patientId);
        } else {
            sql.append(" AND s.scheduled_date >= ? AND s.status IN ('SCHEDULED', 'IN_THEATRE')");
            args.add(IndiaTime.today());
        }
        sql.append(" ORDER BY s.scheduled_date DESC, s.start_time DESC LIMIT 200");
        return jdbc.query(sql.toString(), (rs, i) -> summary(rs), args.toArray());
    }

    // ------------------------------------------------------------------ booking

    @Transactional
    public SurgeryDetail book(BookRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Integer patientOk = jdbc.queryForObject("SELECT count(*) FROM patients WHERE id = ? AND hospital_id = ?",
                Integer.class, r.patientId(), h);
        if (patientOk == null || patientOk == 0) {
            throw new NotFoundException("Patient not found");
        }
        UUID admissionId = r.admissionId();
        if (admissionId != null) {
            List<Map<String, Object>> adm = jdbc.queryForList(
                    "SELECT patient_id, status FROM admissions WHERE id = ? AND hospital_id = ?", admissionId, h);
            if (adm.isEmpty()) throw new NotFoundException("Admission not found");
            if (!r.patientId().equals(adm.get(0).get("patient_id"))) {
                throw new BadRequestException("This admission belongs to another patient");
            }
            if (!"ADMITTED".equals(adm.get(0).get("status"))) {
                throw new BadRequestException("This admission is closed. Book the surgery on the patient's current admission.");
            }
        } else {
            // An inpatient's surgery always goes on the current stay, so the theatre charge reaches the bill.
            List<UUID> open = jdbc.queryForList(
                    "SELECT id FROM admissions WHERE hospital_id = ? AND patient_id = ? AND status = 'ADMITTED'",
                    UUID.class, h, r.patientId());
            admissionId = open.isEmpty() ? null : open.get(0);
        }
        List<Map<String, Object>> proc = jdbc.queryForList(
                "SELECT name, typical_minutes, default_charge FROM ot_procedures WHERE id = ? AND hospital_id = ? AND active",
                r.procedureId(), h);
        if (proc.isEmpty()) throw new BadRequestException("Choose a procedure from the hospital's list");
        requireRoom(h, r.otRoomId());
        requireSurgeon(h, r.surgeonId());
        if (r.scheduledDate().isBefore(IndiaTime.today())) {
            throw new BadRequestException("The surgery date cannot be in the past");
        }
        int minutes = r.expectedMinutes() != null ? r.expectedMinutes() : (Integer) proc.get(0).get("typical_minutes");
        counters.lock("ot-room:" + r.otRoomId() + ":" + r.scheduledDate());
        checkClashes(h, null, r.otRoomId(), r.surgeonId(), r.scheduledDate(), r.startTime(), minutes);

        String fy = IndiaTime.financialYear(IndiaTime.today());
        String number = "OT/" + fy + "/" + String.format("%05d", counters.next(h, "OT:" + fy));
        UUID id = UUID.randomUUID();
        String planned = r.plannedProcedure() == null || r.plannedProcedure().isBlank()
                ? (String) proc.get(0).get("name") : r.plannedProcedure().trim();
        jdbc.update("""
                INSERT INTO surgeries (id, hospital_id, surgery_number, patient_id, admission_id, ot_room_id, procedure_id,
                    planned_procedure, scheduled_date, start_time, expected_minutes, surgeon_id, assistant_name,
                    anaesthetist_name, anaesthesia_type, priority, pre_op_diagnosis, charge_amount, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, r.patientId(), admissionId, r.otRoomId(), r.procedureId(), planned,
                r.scheduledDate(), r.startTime(), minutes, r.surgeonId(), blankToNull(r.assistantName()),
                blankToNull(r.anaesthetistName()), r.anaesthesiaType(), r.priority(), blankToNull(r.preOpDiagnosis()),
                proc.get(0).get("default_charge"), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "SURGERY_BOOKED", "SURGERY", id, number + " " + planned + " on " + r.scheduledDate());
        return detail(id);
    }

    /** Changes the booking (date, time, theatre, team) while it is still only scheduled. */
    @Transactional
    public SurgeryDetail reschedule(UUID id, BookRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        if (!"SCHEDULED".equals(s.get("status"))) {
            throw new BadRequestException("Only a scheduled surgery can be changed");
        }
        if (!r.patientId().equals(s.get("patient_id"))) {
            throw new BadRequestException("A booking cannot be moved to another patient. Cancel it and book again.");
        }
        List<Map<String, Object>> proc = jdbc.queryForList(
                "SELECT name, typical_minutes FROM ot_procedures WHERE id = ? AND hospital_id = ?", r.procedureId(), h);
        if (proc.isEmpty()) throw new BadRequestException("Choose a procedure from the hospital's list");
        requireRoom(h, r.otRoomId());
        requireSurgeon(h, r.surgeonId());
        if (r.scheduledDate().isBefore(IndiaTime.today())) {
            throw new BadRequestException("The surgery date cannot be in the past");
        }
        int minutes = r.expectedMinutes() != null ? r.expectedMinutes() : (Integer) proc.get(0).get("typical_minutes");
        counters.lock("ot-room:" + r.otRoomId() + ":" + r.scheduledDate());
        checkClashes(h, id, r.otRoomId(), r.surgeonId(), r.scheduledDate(), r.startTime(), minutes);
        String planned = r.plannedProcedure() == null || r.plannedProcedure().isBlank()
                ? (String) proc.get(0).get("name") : r.plannedProcedure().trim();
        jdbc.update("""
                UPDATE surgeries SET ot_room_id = ?, procedure_id = ?, planned_procedure = ?, scheduled_date = ?, start_time = ?,
                    expected_minutes = ?, surgeon_id = ?, assistant_name = ?, anaesthetist_name = ?, anaesthesia_type = ?,
                    priority = ?, pre_op_diagnosis = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, r.otRoomId(), r.procedureId(), planned, r.scheduledDate(), r.startTime(), minutes, r.surgeonId(),
                blankToNull(r.assistantName()), blankToNull(r.anaesthetistName()), r.anaesthesiaType(), r.priority(),
                blankToNull(r.preOpDiagnosis()), id, h);
        audit.record(h, me.userId(), "SURGERY_RESCHEDULED", "SURGERY", id,
                s.get("surgery_number") + " to " + r.scheduledDate() + " " + r.startTime());
        return detail(id);
    }

    private void requireRoom(UUID h, UUID roomId) {
        Integer ok = jdbc.queryForObject("SELECT count(*) FROM ot_rooms WHERE id = ? AND hospital_id = ? AND active",
                Integer.class, roomId, h);
        if (ok == null || ok == 0) throw new BadRequestException("Choose a theatre that is in use");
    }

    private void requireSurgeon(UUID h, UUID doctorId) {
        Integer ok = jdbc.queryForObject("SELECT count(*) FROM doctors WHERE id = ? AND hospital_id = ? AND active",
                Integer.class, doctorId, h);
        if (ok == null || ok == 0) throw new BadRequestException("Choose an active doctor as the surgeon");
    }

    /** The same theatre, or the same surgeon, cannot have two surgeries that overlap. */
    private void checkClashes(UUID h, UUID self, UUID roomId, UUID surgeonId, LocalDate date, LocalTime start, int minutes) {
        int from = start.toSecondOfDay() / 60;
        int to = from + minutes;
        if (to > 24 * 60) {
            throw new BadRequestException("The surgery would run past midnight. Choose an earlier start time.");
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT s.surgery_number, s.ot_room_id, s.surgeon_id, s.start_time, s.expected_minutes, s.planned_procedure,
                       r.name AS room_name
                FROM surgeries s JOIN ot_rooms r ON r.id = s.ot_room_id
                WHERE s.hospital_id = ? AND s.scheduled_date = ? AND s.status IN ('SCHEDULED', 'IN_THEATRE')
                  AND s.id <> ? AND (s.ot_room_id = ? OR s.surgeon_id = ?)
                """, h, date, self == null ? new UUID(0, 0) : self, roomId, surgeonId);
        for (Map<String, Object> row : rows) {
            LocalTime otherStart = ((java.sql.Time) row.get("start_time")).toLocalTime();
            int oFrom = otherStart.toSecondOfDay() / 60;
            int oTo = oFrom + (Integer) row.get("expected_minutes");
            if (from < oTo && oFrom < to) {
                String when = otherStart + " to " + LocalTime.ofSecondOfDay((long) (oTo % (24 * 60)) * 60);
                if (roomId.equals(row.get("ot_room_id"))) {
                    throw new ConflictException(row.get("room_name") + " is booked from " + when + " ("
                            + row.get("planned_procedure") + "). Choose another time or theatre.");
                }
                throw new ConflictException("The surgeon is operating from " + when + " (" + row.get("planned_procedure")
                        + "). Choose another time.");
            }
        }
    }

    // ------------------------------------------------------------------ the surgery itself

    @Transactional
    public SurgeryDetail recordConsent(UUID id, ConsentRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        if ("CANCELLED".equals(s.get("status")) || "COMPLETED".equals(s.get("status"))) {
            throw new BadRequestException("Consent can only be recorded before the surgery is finished");
        }
        if (r.consentAt().isAfter(Instant.now().plusSeconds(300))) {
            throw new BadRequestException("The consent time cannot be in the future");
        }
        if (s.get("consent_at") != null) {
            String reason = ClinicalAmendments.requireReason(r.correctionReason(), "consent");
            amendments.record(me, "SURGERY_CONSENT", id, reason, Map.of(
                    "givenBy", s.get("consent_given_by"), "relationship", s.get("consent_relationship"),
                    "consentAt", String.valueOf(s.get("consent_at")), "witness", s.get("consent_witness")));
        }
        jdbc.update("""
                UPDATE surgeries SET consent_given_by = ?, consent_relationship = ?, consent_at = ?, consent_witness = ?,
                    consent_recorded_by = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, r.givenBy().trim(), r.relationship().trim(), Db.ts(r.consentAt()), r.witness().trim(), me.userId(), id, h);
        audit.record(h, me.userId(), s.get("consent_at") == null ? "SURGERY_CONSENT_RECORDED" : "SURGERY_CONSENT_CORRECTED",
                "SURGERY", id, r.givenBy().trim() + " (" + r.relationship().trim() + ")");
        return detail(id);
    }

    /**
     * The patient is wheeled into theatre. A signed consent for the surgery and a signed consent for anaesthesia,
     * made for this surgery, must be on record. Without them only the operating surgeon can go ahead, for an
     * emergency booking, giving a reason; the override is kept on the surgery and audited.
     */
    @Transactional
    public SurgeryDetail start(UUID id, StartRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        if (!"SCHEDULED".equals(s.get("status"))) {
            throw new BadRequestException("Only a scheduled surgery can be moved into theatre");
        }
        LocalDate date = ((java.sql.Date) s.get("scheduled_date")).toLocalDate();
        if (date.isAfter(IndiaTime.today())) {
            throw new BadRequestException("This surgery is booked for " + date + ". Change the booking to today first.");
        }
        SurgeryConsentGate gate = consents.surgeryGate(h, id);
        String override = r == null || r.emergencyOverrideReason() == null || r.emergencyOverrideReason().isBlank()
                ? null : r.emergencyOverrideReason().trim();
        if (!gate.ready()) {
            if (override == null) {
                List<String> missing = new ArrayList<>();
                if (gate.surgeryConsent() == null || !"SIGNED".equals(gate.surgeryConsent().status())) missing.add("the operation");
                if (gate.anaesthesiaConsent() == null || !"SIGNED".equals(gate.anaesthesiaConsent().status())) missing.add("anaesthesia");
                throw new BadRequestException("Record the signed consent for " + String.join(" and for ", missing)
                        + " before taking the patient into theatre");
            }
            requireSurgeon(me, s, "Only the operating surgeon can go ahead without signed consent");
            if (!"EMERGENCY".equals(s.get("priority"))) {
                throw new BadRequestException("Going ahead without signed consent is only for emergencies. Change the booking to an emergency first.");
            }
            if (override.length() < 10) {
                throw new BadRequestException("Write why the operation cannot wait for signed consent");
            }
            jdbc.update("""
                    UPDATE surgeries SET consent_override_reason = ?, consent_override_by = ?, consent_override_at = ?
                    WHERE id = ? AND hospital_id = ?
                    """, override, me.userId(), Db.ts(Instant.now()), id, h);
            audit.record(h, me.userId(), "SURGERY_CONSENT_OVERRIDE", "SURGERY", id, s.get("surgery_number") + ": "
                    + (override.length() > 400 ? override.substring(0, 400) : override));
        }
        jdbc.update("UPDATE surgeries SET status = 'IN_THEATRE', started_at = ?, version = version + 1 WHERE id = ? AND hospital_id = ?",
                Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "SURGERY_STARTED", "SURGERY", id, s.get("surgery_number")
                + (gate.ready() ? ", consents " + gate.surgeryConsent().consentNumber() + " and " + gate.anaesthesiaConsent().consentNumber()
                : ", emergency override"));
        return detail(id);
    }

    @Transactional
    public SurgeryDetail recordChecklist(UUID id, String phase, ChecklistRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        ChecklistPhaseSpec spec = CHECKLIST.stream().filter(p -> p.phase().equals(phase)).findFirst()
                .orElseThrow(() -> new NotFoundException("Unknown checklist part"));
        Map<String, Object> s = lock(h, id);
        if (!"IN_THEATRE".equals(s.get("status"))) {
            throw new BadRequestException("The safety checklist is done in theatre. Move the patient into theatre first.");
        }
        List<String> done = jdbc.queryForList("SELECT phase FROM surgery_checklists WHERE surgery_id = ? AND hospital_id = ?",
                String.class, id, h);
        if (done.contains(phase)) {
            throw new ConflictException(spec.title().split(":")[0] + " is already recorded for this surgery");
        }
        int index = PHASES.indexOf(phase);
        if (index > 0 && !done.contains(PHASES.get(index - 1))) {
            throw new BadRequestException("Complete " + CHECKLIST.get(index - 1).title().split(":")[0].toLowerCase()
                    + " first");
        }
        Map<String, String> answers = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        boolean needsRemarks = false;
        for (ChecklistItem item : spec.items()) {
            String a = r.answers().get(item.key());
            if (a == null || !item.options().contains(a)) {
                missing.add(item.label());
            } else {
                answers.put(item.key(), a);
                if (a.equals("REPORTED") || (item.key().equals("allergy") && a.equals("YES"))) needsRemarks = true;
            }
        }
        if (!missing.isEmpty()) {
            throw new BadRequestException("Every item must be checked. Still open: " + String.join("; ", missing));
        }
        if (needsRemarks && (r.remarks() == null || r.remarks().isBlank())) {
            throw new BadRequestException("Write the allergy or the equipment problem in the remarks");
        }
        jdbc.update("""
                INSERT INTO surgery_checklists (id, hospital_id, surgery_id, phase, answers, remarks, completed_by, completed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, id, phase, toJson(answers), blankToNull(r.remarks()), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "SURGERY_CHECKLIST_" + phase, "SURGERY", id, (String) s.get("surgery_number"));
        return detail(id);
    }

    /**
     * The surgery is over. All three parts of the safety checklist must be on record. The theatre charge goes on the
     * patient's IPD bill once: the status change is made under a row lock, and a unique index on the charge backs it up.
     */
    @Transactional
    public SurgeryDetail complete(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        if ("COMPLETED".equals(s.get("status"))) {
            throw new ConflictException("This surgery is already marked completed");
        }
        if (!"IN_THEATRE".equals(s.get("status"))) {
            throw new BadRequestException("Only a surgery in theatre can be marked completed");
        }
        List<String> done = jdbc.queryForList("SELECT phase FROM surgery_checklists WHERE surgery_id = ? AND hospital_id = ?",
                String.class, id, h);
        List<String> open = new ArrayList<>();
        for (ChecklistPhaseSpec p : CHECKLIST) {
            if (!done.contains(p.phase())) open.add(p.title().split(":")[0].toLowerCase());
        }
        if (!open.isEmpty()) {
            throw new BadRequestException("Complete the safety checklist first: " + String.join(", ", open) + " still to do");
        }
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE surgeries SET status = 'COMPLETED', completed_at = ?, completed_by = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(now), me.userId(), id, h);
        UUID admissionId = (UUID) s.get("admission_id");
        if (admissionId != null && s.get("charge_posted_at") == null) {
            BigDecimal amount = (BigDecimal) s.get("charge_amount");
            String room = jdbc.queryForObject("SELECT name FROM ot_rooms WHERE id = ?", String.class, s.get("ot_room_id"));
            String description = "OT: " + s.get("planned_procedure") + " (" + room + ")";
            if (description.length() > 200) description = description.substring(0, 200);
            ipd.chargeFromModule(h, admissionId, "OT", description, 1, amount, id, me.userId());
            jdbc.update("UPDATE surgeries SET charge_posted_at = ? WHERE id = ? AND hospital_id = ?", Db.ts(now), id, h);
            audit.record(h, me.userId(), "OT_CHARGE_POSTED", "ADMISSION", admissionId, description + " ₹" + amount);
        }
        audit.record(h, me.userId(), "SURGERY_COMPLETED", "SURGERY", id, (String) s.get("surgery_number"));
        return detail(id);
    }

    @Transactional
    public SurgeryDetail cancel(UUID id, CancelRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        if (!"SCHEDULED".equals(s.get("status")) && !"IN_THEATRE".equals(s.get("status"))) {
            throw new BadRequestException("Only a scheduled surgery, or one not yet started in theatre, can be cancelled");
        }
        if ("IN_THEATRE".equals(s.get("status"))) {
            Integer timeOut = jdbc.queryForObject(
                    "SELECT count(*) FROM surgery_checklists WHERE surgery_id = ? AND phase = 'TIME_OUT'", Integer.class, id);
            if (timeOut != null && timeOut > 0) {
                throw new BadRequestException("The time out is done and the operation has begun. Complete the surgery and record what happened in the operation note.");
            }
        }
        jdbc.update("""
                UPDATE surgeries SET status = 'CANCELLED', cancelled_at = ?, cancelled_by = ?, cancel_reason = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(Instant.now()), me.userId(), r.reason().trim(), id, h);
        audit.record(h, me.userId(), "SURGERY_CANCELLED", "SURGERY", id, s.get("surgery_number") + ": " + r.reason().trim());
        return detail(id);
    }

    /** The admin can change the agreed theatre charge until the surgery is completed. */
    @Transactional
    public SurgerySummary updateCharge(UUID id, ChargeUpdateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        if (s.get("charge_posted_at") != null || "COMPLETED".equals(s.get("status"))) {
            throw new BadRequestException("The theatre charge is already on the bill. Adjust the bill instead.");
        }
        if ("CANCELLED".equals(s.get("status"))) {
            throw new BadRequestException("This surgery was cancelled");
        }
        BigDecimal amount = r.chargeAmount().setScale(2, java.math.RoundingMode.HALF_UP);
        jdbc.update("UPDATE surgeries SET charge_amount = ?, version = version + 1 WHERE id = ? AND hospital_id = ?", amount, id, h);
        audit.record(h, me.userId(), "OT_CHARGE_CHANGED", "SURGERY", id,
                s.get("surgery_number") + " ₹" + s.get("charge_amount") + " → ₹" + amount);
        return jdbc.queryForObject(SUMMARY_SQL + " WHERE s.id = ? AND s.hospital_id = ?", (rs, i) -> summary(rs), id, h);
    }

    // ------------------------------------------------------------------ operation note

    /**
     * The surgeon writes the operation note. A draft is simply saved. A signed note is never overwritten: a change
     * needs a reason, and the version it replaces is kept.
     */
    @Transactional
    public SurgeryDetail saveNote(UUID id, NoteRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        requireSurgeon(me, s);
        if (!"IN_THEATRE".equals(s.get("status")) && !"COMPLETED".equals(s.get("status"))) {
            throw new BadRequestException("The operation note is written once the patient is in theatre");
        }
        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT * FROM operation_notes WHERE surgery_id = ? AND hospital_id = ?", id, h);
        Instant now = Instant.now();
        if (existing.isEmpty()) {
            jdbc.update("""
                    INSERT INTO operation_notes (id, hospital_id, surgery_id, procedure_done, incision, findings, steps, implants,
                        blood_loss_ml, drains, specimens, complications, post_op_instructions, written_by, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, blankToNull(r.procedureDone()), blankToNull(r.incision()),
                    blankToNull(r.findings()), blankToNull(r.steps()), blankToNull(r.implants()), r.bloodLossMl(),
                    blankToNull(r.drains()), blankToNull(r.specimens()), blankToNull(r.complications()),
                    blankToNull(r.postOpInstructions()), me.userId(), Db.ts(now));
            audit.record(h, me.userId(), "OPERATION_NOTE_STARTED", "SURGERY", id, null);
            return detail(id);
        }
        Map<String, Object> n = existing.get(0);
        boolean signed = "SIGNED".equals(n.get("status"));
        if (signed) {
            String reason = ClinicalAmendments.requireReason(r.amendmentReason(), "operation note is signed and");
            if (r.procedureDone() == null || r.procedureDone().isBlank()) {
                throw new BadRequestException("A signed operation note must keep the procedure done");
            }
            amendments.record(me, "OPERATION_NOTE", id, reason, snapshot(n));
            audit.record(h, me.userId(), "OPERATION_NOTE_AMENDED", "SURGERY", id, reason);
        }
        jdbc.update("""
                UPDATE operation_notes SET procedure_done = ?, incision = ?, findings = ?, steps = ?, implants = ?,
                    blood_loss_ml = ?, drains = ?, specimens = ?, complications = ?, post_op_instructions = ?,
                    updated_at = ?, amendment_count = amendment_count + ?
                WHERE surgery_id = ? AND hospital_id = ?
                """, blankToNull(r.procedureDone()), blankToNull(r.incision()), blankToNull(r.findings()),
                blankToNull(r.steps()), blankToNull(r.implants()), r.bloodLossMl(), blankToNull(r.drains()),
                blankToNull(r.specimens()), blankToNull(r.complications()), blankToNull(r.postOpInstructions()),
                Db.ts(now), signed ? 1 : 0, id, h);
        return detail(id);
    }

    @Transactional
    public SurgeryDetail signNote(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> s = lock(h, id);
        requireSurgeon(me, s);
        if (!"COMPLETED".equals(s.get("status"))) {
            throw new BadRequestException("Sign the operation note after the surgery is marked completed");
        }
        List<Map<String, Object>> n = jdbc.queryForList(
                "SELECT status, procedure_done FROM operation_notes WHERE surgery_id = ? AND hospital_id = ?", id, h);
        if (n.isEmpty() || n.get(0).get("procedure_done") == null) {
            throw new BadRequestException("Write the procedure done and save the note before signing");
        }
        if ("SIGNED".equals(n.get(0).get("status"))) {
            throw new BadRequestException("This operation note is already signed");
        }
        jdbc.update("""
                UPDATE operation_notes SET status = 'SIGNED', signed_by = ?, signed_at = ? WHERE surgery_id = ? AND hospital_id = ?
                """, me.userId(), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "OPERATION_NOTE_SIGNED", "SURGERY", id, (String) n.get(0).get("procedure_done"));
        return detail(id);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> noteAmendments(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        lockless(h, id);
        List<AmendmentView> out = new ArrayList<>(amendments.list(h, "OPERATION_NOTE", id));
        out.addAll(amendments.list(h, "SURGERY_CONSENT", id));
        out.sort((a, b) -> b.createdAt().compareTo(a.createdAt()));
        return out;
    }

    private void requireSurgeon(CurrentUser me, Map<String, Object> s) {
        requireSurgeon(me, s, "Only the operating surgeon can write or sign the operation note");
    }

    private void requireSurgeon(CurrentUser me, Map<String, Object> s, String message) {
        List<UUID> doctor = jdbc.queryForList("SELECT id FROM doctors WHERE user_id = ? AND hospital_id = ?",
                UUID.class, me.userId(), me.hospitalId());
        if (doctor.isEmpty() || !doctor.get(0).equals(s.get("surgeon_id"))) {
            throw new AccessDeniedException(message);
        }
    }

    private static NoteSnapshot snapshot(Map<String, Object> n) {
        return new NoteSnapshot((String) n.get("procedure_done"), (String) n.get("incision"), (String) n.get("findings"),
                (String) n.get("steps"), (String) n.get("implants"), (Integer) n.get("blood_loss_ml"),
                (String) n.get("drains"), (String) n.get("specimens"), (String) n.get("complications"),
                (String) n.get("post_op_instructions"));
    }

    // ------------------------------------------------------------------ detail

    @Transactional(readOnly = true)
    public SurgeryDetail detail(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<SurgerySummary> found = jdbc.query(SUMMARY_SQL + " WHERE s.id = ? AND s.hospital_id = ?", (rs, i) -> summary(rs), id, h);
        if (found.isEmpty()) {
            throw new NotFoundException("Surgery not found");
        }
        SurgerySummary summary = found.get(0);
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT s.pre_op_diagnosis, s.consent_given_by, s.consent_relationship, s.consent_at, s.consent_witness,
                       cu.full_name AS consent_by_name, s.charge_posted_at, du.full_name AS completed_by_name,
                       xu.full_name AS cancelled_by_name, p.allergies, p.blood_group, d.qualification,
                       d.registration_number, d.user_id AS surgeon_user_id, s.consent_override_reason,
                       s.consent_override_at, ou.full_name AS override_by_name
                FROM surgeries s JOIN patients p ON p.id = s.patient_id JOIN doctors d ON d.id = s.surgeon_id
                LEFT JOIN user_accounts ou ON ou.id = s.consent_override_by
                LEFT JOIN user_accounts cu ON cu.id = s.consent_recorded_by
                LEFT JOIN user_accounts du ON du.id = s.completed_by
                LEFT JOIN user_accounts xu ON xu.id = s.cancelled_by
                WHERE s.id = ? AND s.hospital_id = ?
                """, id, h);
        Consent consent = row.get("consent_at") == null ? null
                : new Consent((String) row.get("consent_given_by"), (String) row.get("consent_relationship"),
                ((java.sql.Timestamp) row.get("consent_at")).toInstant(), (String) row.get("consent_witness"),
                (String) row.get("consent_by_name"));
        Map<String, Map<String, Object>> phases = new LinkedHashMap<>();
        for (Map<String, Object> c : jdbc.queryForList("""
                SELECT c.phase, c.answers, c.remarks, c.completed_at, u.full_name FROM surgery_checklists c
                LEFT JOIN user_accounts u ON u.id = c.completed_by WHERE c.surgery_id = ? AND c.hospital_id = ?
                """, id, h)) {
            phases.put((String) c.get("phase"), c);
        }
        List<ChecklistPhaseView> checklist = new ArrayList<>();
        for (ChecklistPhaseSpec p : CHECKLIST) {
            Map<String, Object> c = phases.get(p.phase());
            checklist.add(new ChecklistPhaseView(p.phase(), p.title(), p.items(),
                    c == null ? Map.of() : fromJson((String) c.get("answers")), c == null ? null : (String) c.get("remarks"),
                    c == null ? null : (String) c.get("full_name"),
                    c == null ? null : ((java.sql.Timestamp) c.get("completed_at")).toInstant()));
        }
        List<NoteView> notes = jdbc.query("""
                SELECT n.*, w.full_name AS written_by_name, sg.full_name AS signed_by_name FROM operation_notes n
                LEFT JOIN user_accounts w ON w.id = n.written_by LEFT JOIN user_accounts sg ON sg.id = n.signed_by
                WHERE n.surgery_id = ? AND n.hospital_id = ?
                """, (rs, i) -> new NoteView(rs.getString("status"), rs.getString("procedure_done"), rs.getString("incision"),
                rs.getString("findings"), rs.getString("steps"), rs.getString("implants"), Db.integer(rs, "blood_loss_ml"),
                rs.getString("drains"), rs.getString("specimens"), rs.getString("complications"),
                rs.getString("post_op_instructions"), rs.getString("written_by_name"), rs.getString("signed_by_name"),
                Db.instant(rs, "signed_at"), rs.getInt("amendment_count"), Db.instant(rs, "updated_at")), id, h);
        boolean canWrite = me.role() == Role.DOCTOR && me.userId().equals(row.get("surgeon_user_id"))
                && ("IN_THEATRE".equals(summary.status()) || "COMPLETED".equals(summary.status()));
        Object posted = row.get("charge_posted_at");
        ConsentOverride override = row.get("consent_override_at") == null ? null
                : new ConsentOverride((String) row.get("consent_override_reason"), (String) row.get("override_by_name"),
                ((java.sql.Timestamp) row.get("consent_override_at")).toInstant());
        boolean canOverride = me.role() == Role.DOCTOR && me.userId().equals(row.get("surgeon_user_id"))
                && "SCHEDULED".equals(summary.status()) && "EMERGENCY".equals(summary.priority());
        return new SurgeryDetail(summary, (String) row.get("pre_op_diagnosis"), (String) row.get("allergies"),
                (String) row.get("blood_group"), (String) row.get("qualification"), (String) row.get("registration_number"),
                consent, checklist, notes.isEmpty() ? null : notes.get(0), posted != null,
                posted == null ? null : ((java.sql.Timestamp) posted).toInstant(), (String) row.get("completed_by_name"),
                (String) row.get("cancelled_by_name"), canWrite, consents.surgeryGate(h, id), override, canOverride);
    }

    // ------------------------------------------------------------------ helpers

    private static final String SUMMARY_SQL = """
            SELECT s.id, s.surgery_number, s.status, s.priority, s.scheduled_date, s.start_time, s.expected_minutes,
                   s.ot_room_id, r.name AS room_name, s.patient_id, p.first_name || ' ' || p.last_name AS patient_name,
                   p.uhid, p.date_of_birth, p.gender, s.admission_id, b.code AS bed_code, s.procedure_id,
                   pr.name AS procedure_name, s.planned_procedure, s.surgeon_id, d.full_name AS surgeon_name,
                   s.assistant_name, s.anaesthetist_name, s.anaesthesia_type, s.consent_at, s.charge_amount,
                   s.started_at, s.completed_at, s.cancel_reason,
                   (SELECT count(*) FROM surgery_checklists c WHERE c.surgery_id = s.id) AS checklist_done,
                   (s.consent_override_at IS NOT NULL OR (
                       EXISTS (SELECT 1 FROM patient_consents pc WHERE pc.surgery_id = s.id AND pc.kind = 'SURGERY' AND pc.status = 'SIGNED')
                       AND EXISTS (SELECT 1 FROM patient_consents pc WHERE pc.surgery_id = s.id AND pc.kind = 'ANAESTHESIA' AND pc.status = 'SIGNED')
                   )) AS consent_ready
            FROM surgeries s
            JOIN ot_rooms r ON r.id = s.ot_room_id
            JOIN patients p ON p.id = s.patient_id
            JOIN ot_procedures pr ON pr.id = s.procedure_id
            JOIN doctors d ON d.id = s.surgeon_id
            LEFT JOIN admissions a ON a.id = s.admission_id
            LEFT JOIN beds b ON b.id = a.bed_id
            """;

    private static SurgerySummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        LocalTime start = rs.getObject("start_time", LocalTime.class);
        int minutes = rs.getInt("expected_minutes");
        return new SurgerySummary(Db.uuid(rs, "id"), rs.getString("surgery_number"), rs.getString("status"),
                rs.getString("priority"), Db.date(rs, "scheduled_date"), start, start.plusMinutes(minutes), minutes,
                Db.uuid(rs, "ot_room_id"), rs.getString("room_name"), Db.uuid(rs, "patient_id"),
                rs.getString("patient_name"), rs.getString("uhid"), Db.ageOn(Db.date(rs, "date_of_birth"), IndiaTime.today()),
                rs.getString("gender"), Db.uuid(rs, "admission_id"), rs.getString("bed_code"), Db.uuid(rs, "procedure_id"),
                rs.getString("procedure_name"), rs.getString("planned_procedure"), Db.uuid(rs, "surgeon_id"),
                rs.getString("surgeon_name"), rs.getString("assistant_name"), rs.getString("anaesthetist_name"),
                rs.getString("anaesthesia_type"), rs.getBoolean("consent_ready"), rs.getInt("checklist_done"),
                Db.money(rs, "charge_amount"), Db.instant(rs, "started_at"), Db.instant(rs, "completed_at"),
                rs.getString("cancel_reason"));
    }

    private Map<String, Object> lock(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM surgeries WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Surgery not found");
        }
        return rows.get(0);
    }

    private void lockless(UUID h, UUID id) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM surgeries WHERE id = ? AND hospital_id = ?", Integer.class, id, h);
        if (n == null || n == 0) throw new NotFoundException("Surgery not found");
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, String> fromJson(String value) {
        try {
            return json.readValue(value, new TypeReference<LinkedHashMap<String, String>>() { });
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
