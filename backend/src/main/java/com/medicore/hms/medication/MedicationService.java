package com.medicore.hms.medication;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The inpatient medication chart (MAR): the doctor's medicine orders, the doses they schedule at the ward's round
 * times, and the nurse's record of each dose given, held or refused. Orders are never edited: a change is a stop and
 * a new order, so the chart always shows what was ordered when.
 */
@Service
public class MedicationService {

    // ------------------------------------------------------------------ requests

    public record OrderRequest(@NotNull UUID medicineId, @NotBlank @Size(max = 60) String dose,
                               @NotBlank @Pattern(regexp = "PO|IV|IM|SC|SL|PR|NEB|INH|TOP|NG") String route,
                               @NotBlank @Pattern(regexp = "OD|BD|TDS|QID|Q4H|Q6H|Q8H|Q12H|HS|STAT|SOS") String frequency,
                               Instant startAt, @Min(1) @Max(60) Integer days, @Size(max = 300) String instructions) {
    }

    public record StopRequest(@NotBlank @Size(max = 300) String reason) {
    }

    public record DoseRequest(Instant scheduledAt, @NotBlank @Pattern(regexp = "GIVEN|HELD|REFUSED") String status,
                              Instant givenAt, @Size(max = 300) String note) {
    }

    // ------------------------------------------------------------------ views

    public record DoseView(Instant scheduledAt, String state, UUID administrationId, String status, Instant givenAt,
                           String note, String recordedByName) {
    }

    public record OrderView(UUID id, UUID medicineId, String medicineName, String dose, String route, String frequency,
                            String instructions, Instant startAt, Instant stopAt, boolean active, String orderedByName,
                            Instant createdAt, Instant stoppedAt, String stoppedByName, String stopReason,
                            List<DoseView> doses, List<DoseView> asNeeded) {
    }

    public record Mar(UUID admissionId, LocalDate date, boolean open, int dueNow, int overdue, List<OrderView> orders) {
    }

    public record DueDose(UUID admissionId, String bedCode, String wardName, String patientName, String uhid, UUID orderId,
                          String medicineName, String dose, String route, Instant scheduledAt, String state) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public MedicationService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ the chart

    /** One calendar day (India time) of an admission's medication chart. */
    @Transactional(readOnly = true)
    public Mar chart(UUID admissionId, LocalDate date) {
        UUID h = CurrentUser.get().hospitalId();
        Map<String, Object> a = admission(h, admissionId);
        LocalDate day = date == null ? IndiaTime.today() : date;
        Instant start = IndiaTime.startOf(day);
        Instant end = IndiaTime.startOf(day.plusDays(1));
        Instant now = Instant.now();
        boolean open = "ADMITTED".equals(a.get("status"));
        List<OrderView> orders = new ArrayList<>();
        int due = 0, overdue = 0;
        for (Map<String, Object> o : jdbc.queryForList("""
                SELECT o.*, u.full_name AS ordered_by_name, s.full_name AS stopped_by_name FROM medication_orders o
                LEFT JOIN user_accounts u ON u.id = o.ordered_by LEFT JOIN user_accounts s ON s.id = o.stopped_by
                WHERE o.admission_id = ? AND o.hospital_id = ? AND o.start_at < ?
                  AND (COALESCE(o.stopped_at, o.stop_at) IS NULL OR COALESCE(o.stopped_at, o.stop_at) > ? OR o.frequency = 'STAT')
                ORDER BY o.start_at
                """, admissionId, h, Db.ts(end), Db.ts(start))) {
            OrderView view = view(h, o, start, end, now, open);
            if ("STAT".equals(view.frequency()) && view.doses().isEmpty() && view.startAt().isBefore(start)) continue;
            for (DoseView d : view.doses()) {
                if (d.status() != null) continue;
                if ("DUE".equals(d.state())) due++;
                if ("OVERDUE".equals(d.state())) overdue++;
            }
            orders.add(view);
        }
        return new Mar(admissionId, day, open, due, overdue, orders);
    }

    private OrderView view(UUID h, Map<String, Object> o, Instant start, Instant end, Instant now, boolean open) {
        UUID id = (UUID) o.get("id");
        Instant startAt = ts(o.get("start_at"));
        Instant stopAt = ts(o.get("stop_at"));
        Instant stoppedAt = ts(o.get("stopped_at"));
        Instant effectiveStop = stoppedAt != null ? stoppedAt : stopAt;
        Map<Instant, Map<String, Object>> given = new LinkedHashMap<>();
        List<DoseView> asNeeded = new ArrayList<>();
        for (Map<String, Object> m : jdbc.queryForList("""
                SELECT m.*, u.full_name FROM medication_administrations m LEFT JOIN user_accounts u ON u.id = m.recorded_by
                WHERE m.order_id = ? AND m.hospital_id = ? ORDER BY m.given_at
                """, id, h)) {
            Instant sched = ts(m.get("scheduled_at"));
            if (sched != null) {
                given.put(sched, m);
            } else {
                Instant at = ts(m.get("given_at"));
                if (!at.isBefore(start) && at.isBefore(end)) {
                    asNeeded.add(new DoseView(null, null, (UUID) m.get("id"), (String) m.get("status"), at,
                            (String) m.get("note"), (String) m.get("full_name")));
                }
            }
        }
        List<DoseView> doses = new ArrayList<>();
        for (Instant d : MedicationSchedule.doses((String) o.get("frequency"), startAt, effectiveStop, start, end)) {
            Map<String, Object> m = given.get(d);
            if (m != null) {
                doses.add(new DoseView(d, (String) m.get("status"), (UUID) m.get("id"), (String) m.get("status"),
                        ts(m.get("given_at")), (String) m.get("note"), (String) m.get("full_name")));
            } else {
                doses.add(new DoseView(d, open ? MedicationSchedule.state(d, now) : "NOT_CHARTED", null, null, null, null, null));
            }
        }
        boolean active = open && stoppedAt == null && (stopAt == null || stopAt.isAfter(now))
                && !("STAT".equals(o.get("frequency")) && !given.isEmpty());
        return new OrderView(id, (UUID) o.get("medicine_id"), (String) o.get("medicine_name"), (String) o.get("dose"),
                (String) o.get("route"), (String) o.get("frequency"), (String) o.get("instructions"), startAt, stopAt, active,
                (String) o.get("ordered_by_name"), ts(o.get("created_at")), stoppedAt, (String) o.get("stopped_by_name"),
                (String) o.get("stop_reason"), doses, asNeeded);
    }

    /** Doses not yet charted for every inpatient: overdue ones from the last 12 hours, and those due within the hour. */
    @Transactional(readOnly = true)
    public List<DueDose> due() {
        UUID h = CurrentUser.get().hospitalId();
        Instant now = Instant.now();
        Instant from = now.minus(Duration.ofHours(12));
        Instant to = now.plus(Duration.ofHours(1));
        List<DueDose> out = new ArrayList<>();
        for (Map<String, Object> o : jdbc.queryForList("""
                SELECT o.*, a.id AS adm_id, b.code AS bed_code, w.name AS ward_name, p.first_name || ' ' || p.last_name AS patient_name, p.uhid
                FROM medication_orders o JOIN admissions a ON a.id = o.admission_id JOIN beds b ON b.id = a.bed_id
                JOIN wards w ON w.id = b.ward_id JOIN patients p ON p.id = a.patient_id
                WHERE o.hospital_id = ? AND a.status = 'ADMITTED' AND o.stopped_at IS NULL AND o.start_at < ?
                  AND (o.stop_at IS NULL OR o.stop_at > ?) AND o.frequency <> 'SOS'
                ORDER BY w.sort_order, b.sort_order, b.code
                """, h, Db.ts(to), Db.ts(from))) {
            List<Instant> charted = jdbc.queryForList(
                    "SELECT scheduled_at FROM medication_administrations WHERE order_id = ? AND scheduled_at IS NOT NULL",
                    java.sql.Timestamp.class, o.get("id")).stream().map(java.sql.Timestamp::toInstant).toList();
            for (Instant d : MedicationSchedule.doses((String) o.get("frequency"), ts(o.get("start_at")), ts(o.get("stop_at")), from, to)) {
                if (charted.contains(d)) continue;
                String state = MedicationSchedule.state(d, now);
                if (state.equals("UPCOMING")) continue;
                out.add(new DueDose((UUID) o.get("adm_id"), (String) o.get("bed_code"), (String) o.get("ward_name"),
                        (String) o.get("patient_name"), (String) o.get("uhid"), (UUID) o.get("id"), (String) o.get("medicine_name"),
                        (String) o.get("dose"), (String) o.get("route"), d, state));
            }
        }
        out.sort((x, y) -> x.scheduledAt().compareTo(y.scheduledAt()));
        return out;
    }

    // ------------------------------------------------------------------ orders

    @Transactional
    public Mar order(UUID admissionId, OrderRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> a = admission(h, admissionId);
        if (!"ADMITTED".equals(a.get("status"))) throw new BadRequestException("This patient has been discharged");
        List<Map<String, Object>> med = jdbc.queryForList(
                "SELECT name, form, strength FROM medicines WHERE id = ? AND hospital_id = ? AND active", r.medicineId(), h);
        if (med.isEmpty()) throw new BadRequestException("Choose a medicine from the hospital's catalogue");
        Instant now = Instant.now();
        Instant start = r.startAt() == null ? now : r.startAt();
        if (start.isBefore(now.minus(Duration.ofHours(24)))) throw new BadRequestException("An order cannot start more than a day ago");
        if (start.isAfter(now.plus(Duration.ofDays(7)))) throw new BadRequestException("An order can start at most a week ahead");
        Instant stop = r.days() == null || "STAT".equals(r.frequency()) ? null : start.plus(Duration.ofDays(r.days()));
        String name = med.get(0).get("name") + (med.get(0).get("strength") == null ? "" : " " + med.get(0).get("strength"));
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO medication_orders (id, hospital_id, admission_id, medicine_id, medicine_name, dose, route, frequency,
                    instructions, start_at, stop_at, ordered_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, admissionId, r.medicineId(), name, r.dose().trim(), r.route(), r.frequency(),
                blankToNull(r.instructions()), Db.ts(start), Db.ts(stop), me.userId(), Db.ts(now));
        audit.record(h, me.userId(), "MEDICINE_ORDERED", "ADMISSION", admissionId,
                name + " " + r.dose().trim() + " " + r.route() + " " + r.frequency());
        return chart(admissionId, IndiaTime.dateOf(start));
    }

    @Transactional
    public Mar stop(UUID orderId, StopRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> o = lockOrder(h, orderId);
        if (o.get("stopped_at") != null) throw new ConflictException("This order is already stopped");
        jdbc.update("UPDATE medication_orders SET stopped_at = ?, stopped_by = ?, stop_reason = ? WHERE id = ? AND hospital_id = ?",
                Db.ts(Instant.now()), me.userId(), r.reason().trim(), orderId, h);
        audit.record(h, me.userId(), "MEDICINE_STOPPED", "ADMISSION", (UUID) o.get("admission_id"),
                o.get("medicine_name") + ": " + r.reason().trim());
        return chart((UUID) o.get("admission_id"), IndiaTime.today());
    }

    /** The nurse charts a dose. Each scheduled dose is charted once; a held or refused dose needs the reason. */
    @Transactional
    public Mar administer(UUID orderId, DoseRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> o = lockOrder(h, orderId);
        Map<String, Object> a = admission(h, (UUID) o.get("admission_id"));
        if (!"ADMITTED".equals(a.get("status"))) throw new BadRequestException("This patient has been discharged");
        Instant now = Instant.now();
        Instant givenAt = r.givenAt() == null ? now : r.givenAt();
        if (givenAt.isAfter(now.plusSeconds(120))) throw new BadRequestException("The time given cannot be in the future");
        if (!"GIVEN".equals(r.status()) && (r.note() == null || r.note().isBlank())) {
            throw new BadRequestException("Write why the dose was " + ("HELD".equals(r.status()) ? "held" : "refused"));
        }
        String frequency = (String) o.get("frequency");
        Instant start = ts(o.get("start_at"));
        Instant stoppedAt = ts(o.get("stopped_at"));
        Instant stop = stoppedAt != null ? stoppedAt : ts(o.get("stop_at"));
        Instant scheduled = r.scheduledAt();
        if ("SOS".equals(frequency)) {
            if (scheduled != null) throw new BadRequestException("A when-needed (SOS) medicine has no scheduled times");
            if (stop != null && givenAt.isAfter(stop)) throw new BadRequestException("This order has been stopped");
            if (givenAt.isBefore(start)) throw new BadRequestException("This order had not started at that time");
        } else {
            if (scheduled == null) throw new BadRequestException("Choose which scheduled dose this is");
            List<Instant> valid = MedicationSchedule.doses(frequency, start, stop, scheduled.minusSeconds(1), scheduled.plusSeconds(1));
            if (!valid.contains(scheduled)) throw new BadRequestException("That is not one of this order's dose times");
            if (scheduled.isAfter(now.plus(Duration.ofHours(1)))) {
                throw new BadRequestException("This dose is not due yet. Doses can be charted from an hour before their time.");
            }
            Integer done = jdbc.queryForObject(
                    "SELECT count(*) FROM medication_administrations WHERE order_id = ? AND scheduled_at = ?", Integer.class, orderId, Db.ts(scheduled));
            if (done != null && done > 0) throw new ConflictException("This dose is already charted");
        }
        jdbc.update("""
                INSERT INTO medication_administrations (id, hospital_id, order_id, scheduled_at, status, given_at, note, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, orderId, Db.ts(scheduled), r.status(), Db.ts(givenAt), blankToNull(r.note()), me.userId(), Db.ts(now));
        audit.record(h, me.userId(), "DOSE_" + r.status(), "ADMISSION", (UUID) o.get("admission_id"),
                o.get("medicine_name") + (scheduled == null ? " (SOS)" : " due " + scheduled));
        return chart((UUID) o.get("admission_id"), IndiaTime.dateOf(scheduled == null ? givenAt : scheduled));
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> admission(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT status FROM admissions WHERE id = ? AND hospital_id = ?", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Admission not found");
        return rows.get(0);
    }

    private Map<String, Object> lockOrder(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM medication_orders WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Medicine order not found");
        return rows.get(0);
    }

    private static Instant ts(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Timestamp t) return t.toInstant();
        if (v instanceof java.time.OffsetDateTime o) return o.toInstant();
        return (Instant) v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
