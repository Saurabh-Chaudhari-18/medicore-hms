package com.medicore.hms.ward;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.medication.MedicationSchedule;
import com.medicore.hms.ward.DietService.DietView;
import com.medicore.hms.ward.WardSupport.Admission;
import com.medicore.hms.ward.WardVitalsService.FluidEntry;
import com.medicore.hms.ward.WardVitalsService.News2View;
import com.medicore.hms.ward.WardVitalsService.VitalsEntry;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Nurse shift handover, per ward: every patient with the latest vitals and NEWS2, medicines due or missed this shift
 * (from the medication chart), the diet, pending tasks, and the outgoing nurse's SBAR note, which the incoming nurse
 * marks received. Notes are corrected by amendment; tasks are ticked off, never deleted.
 */
@Service
public class HandoverService {

    // ------------------------------------------------------------------ requests

    public record NoteRequest(LocalDate shiftDate, @Pattern(regexp = "MORNING|EVENING|NIGHT") String shift,
                              @NotBlank(message = "Write the situation: how the patient is now") @Size(max = 1000) String situation,
                              @Size(max = 1000) String background, @Size(max = 1000) String assessment,
                              @Size(max = 1000) String recommendation) {
    }

    public record AmendNoteRequest(@NotBlank(message = "Write the situation: how the patient is now") @Size(max = 1000) String situation,
                                   @Size(max = 1000) String background, @Size(max = 1000) String assessment,
                                   @Size(max = 1000) String recommendation,
                                   @NotBlank(message = "Give a reason for the correction") @Size(max = 300) String reason) {
    }

    public record ReceiveAllRequest(LocalDate shiftDate, @Pattern(regexp = "MORNING|EVENING|NIGHT") String shift) {
    }

    public record TaskRequest(@NotBlank(message = "Write what needs doing") @Size(max = 300) String description, Instant dueAt) {
    }

    // ------------------------------------------------------------------ views

    public record NoteView(UUID id, UUID admissionId, LocalDate shiftDate, String shift, String bedCode, String wardName,
                           String situation, String background, String assessment, String recommendation,
                           String writtenByName, Instant writtenAt, String receivedByName, Instant receivedAt,
                           int amendmentCount, boolean canReceive) {
    }

    /** The latest observations: from the ward chart, or from the ICU chart for a patient in an ICU bed (no NEWS2 there). */
    public record LatestVitals(String source, Instant takenAt, BigDecimal temperatureC, Integer pulse, Integer bpSystolic,
                               Integer bpDiastolic, Integer respRate, Integer spo2, Boolean onOxygen, String consciousness,
                               Integer bloodSugar, News2View news2) {
    }

    public record DoseItem(UUID orderId, String medicineName, String dose, String route, Instant scheduledAt, String state,
                           String note) {
    }

    public record TaskView(UUID id, String description, Instant dueAt, boolean overdue, String createdByName, Instant createdAt,
                           String doneByName, Instant doneAt) {
    }

    public record HandoverPatient(UUID admissionId, String bedCode, String patientName, String uhid, int age, String gender,
                                  String diagnosis, String doctorName, String allergies, Instant admittedAt, boolean inIcu,
                                  LatestVitals latest, News2View lastFullNews2, String news2Note, Instant nextVitalsDueAt,
                                  boolean vitalsOverdue,
                                  List<DoseItem> medicines, int dosesNextShift, DietView diet, List<TaskView> tasks,
                                  List<String> pending, FluidEntry fluids, NoteView note, NoteView previousNote) {
    }

    public record HandoverBoard(UUID wardId, String wardName, String wardType, Shifts.Slot shift, Shifts.Slot nextShift,
                                Shifts.Slot currentShift, boolean canWrite, boolean canReceive, int written, int received,
                                List<HandoverPatient> patients) {
    }

    public record WardInfo(UUID id, String name, String wardType, int patients) {
    }

    public record WatchItem(UUID admissionId, String bedCode, String wardName, String patientName, String uhid,
                            Integer news2Score, String risk, Instant takenAt, Instant nextDueAt, boolean overdue) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ClinicalAmendments amendments;
    private final WardSupport support;
    private final WardVitalsService vitals;
    private final DietService diets;

    public HandoverService(JdbcTemplate jdbc, AuditService audit, ClinicalAmendments amendments, WardSupport support,
                           WardVitalsService vitals, DietService diets) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.amendments = amendments;
        this.support = support;
        this.vitals = vitals;
        this.diets = diets;
    }

    // ------------------------------------------------------------------ wards

    @Transactional(readOnly = true)
    public List<WardInfo> wards() {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("""
                SELECT w.id, w.name, w.ward_type, count(a.id) AS patients FROM wards w
                LEFT JOIN beds b ON b.ward_id = w.id LEFT JOIN admissions a ON a.bed_id = b.id AND a.status = 'ADMITTED'
                WHERE w.hospital_id = ? GROUP BY w.id, w.name, w.ward_type, w.sort_order ORDER BY w.sort_order, w.name
                """, (rs, i) -> new WardInfo(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("ward_type"), rs.getInt("patients")), h);
    }

    // ------------------------------------------------------------------ the handover board

    @Transactional(readOnly = true)
    public HandoverBoard board(UUID wardId, LocalDate date, String shift) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> w = jdbc.queryForList("SELECT id, name, ward_type FROM wards WHERE id = ? AND hospital_id = ?", wardId, h);
        if (w.isEmpty()) throw new NotFoundException("Ward not found");
        Shifts shifts = support.shifts(h);
        Instant now = Instant.now();
        Shifts.Slot current = shifts.at(now);
        Shifts.Slot slot = date == null || shift == null ? current : shifts.slot(date, checkShift(shift));
        if (slot.start().isAfter(now)) throw new BadRequestException("That shift has not started yet");
        Shifts.Slot next = shifts.next(slot);
        boolean writable = writable(shifts, slot, now);
        int written = 0, received = 0;
        List<HandoverPatient> patients = new ArrayList<>();
        for (Admission a : support.inpatients(h, wardId)) {
            NoteView note = note(h, me, a.id(), slot);
            if (note != null) {
                written++;
                if (note.receivedAt() != null) received++;
            }
            patients.add(patient(h, me, a, slot, next, now, note));
        }
        return new HandoverBoard(wardId, (String) w.get(0).get("name"), (String) w.get(0).get("ward_type"), slot, next, current,
                writable && me.role() == Role.NURSE, me.role() == Role.NURSE, written, received, patients);
    }

    private HandoverPatient patient(UUID h, CurrentUser me, Admission a, Shifts.Slot slot, Shifts.Slot next, Instant now, NoteView note) {
        LatestVitals latest;
        News2View lastFull = null;
        String exclusion = null;
        Instant nextDue = null;
        boolean overdue = false;
        if (a.inIcu()) {
            latest = latestIcu(h, a.id());
        } else {
            VitalsEntry v = vitals.latest(h, a.id());
            VitalsEntry full = vitals.latestFullSet(h, a.id());
            latest = v == null ? null : new LatestVitals("WARD", v.takenAt(), v.temperatureC(), v.pulse(), v.bpSystolic(), v.bpDiastolic(),
                    v.respRate(), v.spo2(), v.onOxygen(), v.consciousness(), v.bloodSugar(), v.news2());
            lastFull = full == null ? null : full.news2();
            exclusion = vitals.news2Exclusion(h, a);
            nextDue = WardVitalsService.nextDue(a, full, exclusion == null);
            overdue = nextDue.isBefore(now);
        }
        List<DoseItem> doses = new ArrayList<>();
        int nextCount = medicines(h, a.id(), slot, next, now, doses);
        List<TaskView> tasks = tasks(h, a.id(), now);
        List<String> pending = pending(h, a.id());
        FluidEntry fluids = a.inIcu() ? null : vitals.fluidsFor(h, a.id(), slot);
        return new HandoverPatient(a.id(), a.bedCode(), a.patientName(), a.uhid(), a.age(), a.gender(), a.diagnosis(), a.doctorName(),
                a.allergies(), a.admittedAt(), a.inIcu(), latest, lastFull, exclusion, nextDue, overdue, doses, nextCount, diets.current(h, a.id()),
                tasks, pending, fluids, note, previousNote(h, me, a.id(), slot));
    }

    private LatestVitals latestIcu(UUID h, UUID admissionId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM icu_hourly WHERE admission_id = ? AND hospital_id = ? ORDER BY chart_hour DESC LIMIT 1", admissionId, h);
        if (rows.isEmpty()) return null;
        Map<String, Object> o = rows.get(0);
        Integer fio2 = WardSupport.integer(o.get("fio2"));
        Boolean oxygen = fio2 == null && o.get("vent_mode") == null ? null : (fio2 != null && fio2 > 21) || o.get("vent_mode") != null;
        return new LatestVitals("ICU", WardSupport.ts(o.get("chart_hour")), (BigDecimal) o.get("temperature_c"),
                WardSupport.integer(o.get("heart_rate")), WardSupport.integer(o.get("bp_systolic")), WardSupport.integer(o.get("bp_diastolic")),
                WardSupport.integer(o.get("resp_rate")), WardSupport.integer(o.get("spo2")), oxygen, null, null, null);
    }

    /** Fills the doses scheduled in this shift (with their state) and returns how many fall in the next shift. */
    private int medicines(UUID h, UUID admissionId, Shifts.Slot slot, Shifts.Slot next, Instant now, List<DoseItem> out) {
        int nextCount = 0;
        for (Map<String, Object> o : jdbc.queryForList("""
                SELECT * FROM medication_orders WHERE admission_id = ? AND hospital_id = ? AND frequency <> 'SOS' AND start_at < ?
                  AND (COALESCE(stopped_at, stop_at) IS NULL OR COALESCE(stopped_at, stop_at) > ?) ORDER BY start_at
                """, admissionId, h, Db.ts(next.end()), Db.ts(slot.start()))) {
            UUID id = (UUID) o.get("id");
            String freq = (String) o.get("frequency");
            Instant start = WardSupport.ts(o.get("start_at"));
            Instant stopped = WardSupport.ts(o.get("stopped_at"));
            Instant stop = stopped != null ? stopped : WardSupport.ts(o.get("stop_at"));
            Map<Instant, Map<String, Object>> charted = new LinkedHashMap<>();
            for (Map<String, Object> m : jdbc.queryForList("""
                    SELECT scheduled_at, status, note FROM medication_administrations
                    WHERE order_id = ? AND hospital_id = ? AND scheduled_at >= ? AND scheduled_at < ?
                    """, id, h, Db.ts(slot.start()), Db.ts(slot.end()))) {
                charted.put(WardSupport.ts(m.get("scheduled_at")), m);
            }
            for (Instant d : MedicationSchedule.doses(freq, start, stop, slot.start(), slot.end())) {
                Map<String, Object> m = charted.get(d);
                String state = m != null ? (String) m.get("status") : MedicationSchedule.state(d, now);
                out.add(new DoseItem(id, (String) o.get("medicine_name"), (String) o.get("dose"), (String) o.get("route"), d, state,
                        m == null ? null : (String) m.get("note")));
            }
            nextCount += MedicationSchedule.doses(freq, start, stop, next.start(), next.end()).size();
        }
        out.sort(Comparator.comparing(DoseItem::scheduledAt));
        return nextCount;
    }

    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd-MM-yyyy 'at' h:mm a");

    /** Work waiting elsewhere in the hospital: lab samples and results, operations booked for today or tomorrow. */
    private List<String> pending(UUID h, UUID admissionId) {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> l : jdbc.queryForList("""
                SELECT o.status, o.priority, string_agg(i.test_name, ', ' ORDER BY i.sort_order) AS tests
                FROM lab_orders o JOIN lab_order_items i ON i.order_id = o.id
                WHERE o.admission_id = ? AND o.hospital_id = ? AND o.status IN ('ORDERED', 'COLLECTED')
                GROUP BY o.id, o.status, o.priority, o.ordered_at ORDER BY o.ordered_at
                """, admissionId, h)) {
            String urgent = "URGENT".equals(l.get("priority")) ? " (urgent)" : "";
            out.add(("ORDERED".equals(l.get("status")) ? "Lab sample to be sent" : "Lab result awaited") + urgent + ": " + l.get("tests"));
        }
        LocalDate today = IndiaTime.today();
        for (Map<String, Object> s : jdbc.queryForList("""
                SELECT planned_procedure, scheduled_date, start_time FROM surgeries
                WHERE admission_id = ? AND hospital_id = ? AND status = 'SCHEDULED' AND scheduled_date BETWEEN ? AND ?
                ORDER BY scheduled_date, start_time
                """, admissionId, h, today, today.plusDays(1))) {
            LocalDateTime at = WardSupport.date(s.get("scheduled_date")).atTime(WardSupport.time(s.get("start_time")));
            out.add("Operation: " + s.get("planned_procedure") + " on " + at.format(DAY_TIME).replace("AM", "am").replace("PM", "pm"));
        }
        return out;
    }

    // ------------------------------------------------------------------ notes

    @Transactional
    public NoteView write(UUID admissionId, NoteRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Admission a = support.openAdmission(h, admissionId);
        Shifts shifts = support.shifts(h);
        Instant now = Instant.now();
        Shifts.Slot slot = r.shiftDate() == null || r.shift() == null ? shifts.at(now) : shifts.slot(r.shiftDate(), r.shift());
        if (!writable(shifts, slot, now)) {
            throw new BadRequestException("A handover note can be written for the current shift or the one just ended");
        }
        Integer done = jdbc.queryForObject("SELECT count(*) FROM ward_handovers WHERE admission_id = ? AND shift_date = ? AND shift = ?",
                Integer.class, admissionId, slot.date(), slot.shift());
        if (done != null && done > 0) {
            throw new ConflictException("A handover note for this patient and shift is already written. Correct it with a reason instead.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ward_handovers (id, hospital_id, admission_id, ward_id, bed_code, shift_date, shift, situation, background,
                    assessment, recommendation, written_by, written_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, admissionId, a.wardId(), a.bedCode(), slot.date(), slot.shift(), r.situation().trim(),
                WardSupport.blankToNull(r.background()), WardSupport.blankToNull(r.assessment()), WardSupport.blankToNull(r.recommendation()),
                me.userId(), Db.ts(now));
        audit.record(h, me.userId(), "HANDOVER_WRITTEN", "ADMISSION", admissionId, slot.shift() + " " + slot.date());
        return noteById(h, me, id);
    }

    /** The incoming nurse confirms she has read the note. Not the nurse who wrote it; once only. */
    @Transactional
    public NoteView receive(UUID noteId) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> n = lockNote(h, noteId);
        receiveOne(h, me, n);
        return noteById(h, me, noteId);
    }

    /** Marks every note of a ward's shift received, except the ones this nurse wrote. Returns how many were marked. */
    @Transactional
    public int receiveAll(UUID wardId, ReceiveAllRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Integer ward = jdbc.queryForObject("SELECT count(*) FROM wards WHERE id = ? AND hospital_id = ?", Integer.class, wardId, h);
        if (ward == null || ward == 0) throw new NotFoundException("Ward not found");
        Shifts shifts = support.shifts(h);
        Shifts.Slot slot = r.shiftDate() == null || r.shift() == null ? shifts.at(Instant.now()) : shifts.slot(r.shiftDate(), r.shift());
        int count = 0;
        for (Map<String, Object> n : jdbc.queryForList("""
                SELECT * FROM ward_handovers WHERE hospital_id = ? AND ward_id = ? AND shift_date = ? AND shift = ?
                  AND received_at IS NULL AND written_by <> ? ORDER BY bed_code FOR UPDATE
                """, h, wardId, slot.date(), slot.shift(), me.userId())) {
            receiveOne(h, me, n);
            count++;
        }
        return count;
    }

    private void receiveOne(UUID h, CurrentUser me, Map<String, Object> n) {
        if (n.get("received_at") != null) throw new ConflictException("This handover is already marked received");
        if (me.userId().equals(n.get("written_by"))) {
            throw new BadRequestException("You wrote this handover. The nurse taking over marks it received.");
        }
        jdbc.update("UPDATE ward_handovers SET received_by = ?, received_at = ? WHERE id = ? AND hospital_id = ?",
                me.userId(), Db.ts(Instant.now()), n.get("id"), h);
        audit.record(h, me.userId(), "HANDOVER_RECEIVED", "ADMISSION", (UUID) n.get("admission_id"), n.get("shift") + " " + n.get("shift_date"));
    }

    @Transactional
    public NoteView amend(UUID noteId, AmendNoteRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> old = lockNote(h, noteId);
        String reason = ClinicalAmendments.requireReason(r.reason(), "handover note");
        String s = r.situation().trim(), b = WardSupport.blankToNull(r.background()), as = WardSupport.blankToNull(r.assessment()),
                rec = WardSupport.blankToNull(r.recommendation());
        if (s.equals(old.get("situation")) && java.util.Objects.equals(b, old.get("background"))
                && java.util.Objects.equals(as, old.get("assessment")) && java.util.Objects.equals(rec, old.get("recommendation"))) {
            throw new BadRequestException("Nothing has changed in this note");
        }
        Map<String, Object> previous = new LinkedHashMap<>();
        for (String k : List.of("situation", "background", "assessment", "recommendation")) previous.put(k, old.get(k));
        previous.put("received", old.get("received_at") != null);
        amendments.record(me, "WARD_HANDOVER", noteId, reason, previous);
        jdbc.update("""
                UPDATE ward_handovers SET situation = ?, background = ?, assessment = ?, recommendation = ?, amendment_count = amendment_count + 1
                WHERE id = ? AND hospital_id = ?
                """, s, b, as, rec, noteId, h);
        audit.record(h, me.userId(), "HANDOVER_CORRECTED", "ADMISSION", (UUID) old.get("admission_id"), reason);
        return noteById(h, me, noteId);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> noteAmendments(UUID noteId) {
        UUID h = CurrentUser.get().hospitalId();
        Integer n = jdbc.queryForObject("SELECT count(*) FROM ward_handovers WHERE id = ? AND hospital_id = ?", Integer.class, noteId, h);
        if (n == null || n == 0) throw new NotFoundException("Handover note not found");
        return amendments.list(h, "WARD_HANDOVER", noteId);
    }

    /** Every handover note for one admission, newest first. */
    @Transactional(readOnly = true)
    public List<NoteView> history(UUID admissionId) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        support.admission(h, admissionId);
        return notes(h, me, "n.admission_id = ?", admissionId);
    }

    private NoteView note(UUID h, CurrentUser me, UUID admissionId, Shifts.Slot slot) {
        List<NoteView> rows = notes(h, me, "n.admission_id = ? AND n.shift_date = ? AND n.shift = ?", admissionId, slot.date(), slot.shift());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private NoteView previousNote(UUID h, CurrentUser me, UUID admissionId, Shifts.Slot slot) {
        List<NoteView> rows = notes(h, me, "n.admission_id = ? AND n.written_at < ? AND NOT (n.shift_date = ? AND n.shift = ?)",
                admissionId, Db.ts(slot.start().plus(Duration.ofHours(1))), slot.date(), slot.shift());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private NoteView noteById(UUID h, CurrentUser me, UUID id) {
        List<NoteView> rows = notes(h, me, "n.id = ?", id);
        if (rows.isEmpty()) throw new NotFoundException("Handover note not found");
        return rows.get(0);
    }

    private List<NoteView> notes(UUID h, CurrentUser me, String where, Object... args) {
        List<Object> all = new ArrayList<>(List.of(args));
        all.add(h);
        return jdbc.query("""
                SELECT n.*, w.name AS ward_name, wb.full_name AS written_by_name, rb.full_name AS received_by_name
                FROM ward_handovers n JOIN wards w ON w.id = n.ward_id LEFT JOIN user_accounts wb ON wb.id = n.written_by
                LEFT JOIN user_accounts rb ON rb.id = n.received_by
                WHERE %s AND n.hospital_id = ? ORDER BY n.shift_date DESC, n.written_at DESC LIMIT 200
                """.formatted(where), (rs, i) -> new NoteView(Db.uuid(rs, "id"), Db.uuid(rs, "admission_id"), Db.date(rs, "shift_date"),
                rs.getString("shift"), rs.getString("bed_code"), rs.getString("ward_name"), rs.getString("situation"),
                rs.getString("background"), rs.getString("assessment"), rs.getString("recommendation"), rs.getString("written_by_name"),
                Db.instant(rs, "written_at"), rs.getString("received_by_name"), Db.instant(rs, "received_at"), rs.getInt("amendment_count"),
                me.role() == Role.NURSE && rs.getObject("received_at") == null && !me.userId().equals(Db.uuid(rs, "written_by"))),
                all.toArray());
    }

    private Map<String, Object> lockNote(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM ward_handovers WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Handover note not found");
        return rows.get(0);
    }

    /** Notes are written for the shift now running, or for the one that has just ended (a late handover). */
    private static boolean writable(Shifts shifts, Shifts.Slot slot, Instant now) {
        Shifts.Slot current = shifts.at(now);
        return slot.equals(current) || slot.equals(shifts.previous(current));
    }

    private static String checkShift(String shift) {
        if (!Shifts.NAMES.contains(shift)) throw new BadRequestException("Choose the morning, evening or night shift");
        return shift;
    }

    // ------------------------------------------------------------------ tasks

    @Transactional
    public TaskView addTask(UUID admissionId, TaskRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        support.openAdmission(h, admissionId);
        Instant now = Instant.now();
        if (r.dueAt() != null && (r.dueAt().isBefore(now.minus(Duration.ofHours(24))) || r.dueAt().isAfter(now.plus(Duration.ofDays(7))))) {
            throw new BadRequestException("Choose a time within the next week");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO ward_tasks (id, hospital_id, admission_id, description, due_at, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, h, admissionId, r.description().trim(), Db.ts(r.dueAt()), me.userId(), Db.ts(now));
        return task(h, id, now);
    }

    @Transactional
    public TaskView doneTask(UUID taskId) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT done_at FROM ward_tasks WHERE id = ? AND hospital_id = ? FOR UPDATE", taskId, h);
        if (rows.isEmpty()) throw new NotFoundException("Task not found");
        if (rows.get(0).get("done_at") != null) throw new ConflictException("This task is already marked done");
        jdbc.update("UPDATE ward_tasks SET done_by = ?, done_at = ? WHERE id = ? AND hospital_id = ?", me.userId(), Db.ts(Instant.now()), taskId, h);
        return task(h, taskId, Instant.now());
    }

    /** Open tasks, and the ones done in the last 12 hours, so the handover shows what was finished. */
    private List<TaskView> tasks(UUID h, UUID admissionId, Instant now) {
        return jdbc.query(TASK_SQL + " WHERE t.admission_id = ? AND t.hospital_id = ? AND (t.done_at IS NULL OR t.done_at > ?) "
                + "ORDER BY t.done_at NULLS FIRST, t.due_at NULLS LAST, t.created_at", (rs, i) -> taskView(rs, now),
                admissionId, h, Db.ts(now.minus(Duration.ofHours(12))));
    }

    private TaskView task(UUID h, UUID id, Instant now) {
        return jdbc.query(TASK_SQL + " WHERE t.id = ? AND t.hospital_id = ?", (rs, i) -> taskView(rs, now), id, h).get(0);
    }

    private static final String TASK_SQL = """
            SELECT t.*, c.full_name AS created_by_name, d.full_name AS done_by_name FROM ward_tasks t
            LEFT JOIN user_accounts c ON c.id = t.created_by LEFT JOIN user_accounts d ON d.id = t.done_by
            """;

    private static TaskView taskView(java.sql.ResultSet rs, Instant now) throws java.sql.SQLException {
        Instant due = Db.instant(rs, "due_at");
        Instant done = Db.instant(rs, "done_at");
        return new TaskView(Db.uuid(rs, "id"), rs.getString("description"), due, done == null && due != null && due.isBefore(now),
                rs.getString("created_by_name"), Db.instant(rs, "created_at"), rs.getString("done_by_name"), done);
    }

    // ------------------------------------------------------------------ the watch list for the nurse's home

    /** Ward patients whose last full set scored low-medium, medium or high, or whose next set is overdue. */
    @Transactional(readOnly = true)
    public List<WatchItem> watch() {
        UUID h = CurrentUser.get().hospitalId();
        Instant now = Instant.now();
        List<WatchItem> out = new ArrayList<>();
        for (Admission a : support.inpatients(h, null)) {
            if (a.inIcu()) continue;
            VitalsEntry full = vitals.latestFullSet(h, a.id());
            boolean applies = vitals.news2Exclusion(h, a) == null;
            Instant due = WardVitalsService.nextDue(a, full, applies);
            String risk = full == null || !applies ? null : full.news2().risk();
            boolean overdue = due.isBefore(now);
            boolean flagged = risk != null && !risk.equals("LOW");
            if (!flagged && !overdue) continue;
            out.add(new WatchItem(a.id(), a.bedCode(), a.wardName(), a.patientName(), a.uhid(), full == null ? null : full.news2().score(),
                    risk, full == null ? null : full.takenAt(), due, overdue));
        }
        out.sort(Comparator.comparingInt((WatchItem x) -> rank(x.risk())).thenComparing(WatchItem::nextDueAt));
        return out;
    }

    private static int rank(String risk) {
        if (risk == null) return 4;
        return switch (risk) {
            case "HIGH" -> 0;
            case "MEDIUM" -> 1;
            case "LOW_MEDIUM" -> 2;
            default -> 3;
        };
    }
}
