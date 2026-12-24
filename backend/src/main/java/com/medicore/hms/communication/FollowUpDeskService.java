package com.medicore.hms.communication;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The reception desk's list of people to contact: follow-ups due today, tomorrow or overdue, tomorrow's
 * appointments and online bookings, and released lab reports not yet collected. Each has a WhatsApp reminder
 * and a mark for what happened (contacted, booked, not reachable, report collected).
 *
 * Reception does not see clinical details here: no diagnosis, no test names, no results.
 */
@Service
public class FollowUpDeskService {

    /** Overdue follow-ups are listed for this many days by default, and at most for MAX_OVERDUE_DAYS. */
    public static final int OVERDUE_DAYS = 7;
    public static final int MAX_OVERDUE_DAYS = 30;
    /** Released lab reports are listed for this many days, until marked collected. */
    public static final int LAB_DAYS = 14;

    public record DeskItem(String itemType, UUID refId, UUID patientId, String patientName, String uhid, String phone,
                           String language, LocalDate date, LocalTime time, String doctorName, String detail,
                           String source, long overdueDays, String messageType, boolean whatsappAllowed,
                           String whatsappReason, Instant lastMessageAt, String outcome, String outcomeNote,
                           String outcomeByName, Instant outcomeAt) {
    }

    public record Desk(LocalDate today, LocalDate tomorrow, List<DeskItem> followUps, List<DeskItem> appointments,
                       List<DeskItem> onlineBookings, List<DeskItem> labReports) {
    }

    public record MarkRequest(@NotNull @Pattern(regexp = "FOLLOW_UP|APPOINTMENT|ONLINE_BOOKING|LAB_REPORT") String itemType,
                              @NotNull UUID refId,
                              @NotNull @Pattern(regexp = "CONTACTED|BOOKED|NOT_REACHABLE|COLLECTED") String outcome,
                              @Size(max = 300) String note) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public FollowUpDeskService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Desk desk(Integer overdueDays) {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        LocalDate tomorrow = today.plusDays(1);
        int days = overdueDays == null ? OVERDUE_DAYS : Math.max(1, Math.min(MAX_OVERDUE_DAYS, overdueDays));
        List<DeskItem> followUps = new ArrayList<>(opdFollowUps(h, today, tomorrow, days));
        followUps.addAll(dischargeFollowUps(h, today, tomorrow, days));
        followUps.sort(Comparator.comparing(DeskItem::date).thenComparing(DeskItem::patientName));
        return new Desk(today, tomorrow, withMarks(h, followUps), withMarks(h, appointments(h, tomorrow)),
                withMarks(h, onlineBookings(h, tomorrow)), withMarks(h, labReports(h, today)));
    }

    private static final String PATIENT = "p.id AS patient_id, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, "
            + "p.phone, p.preferred_language, p.whatsapp_consent";

    /** Follow-up dates written at an OPD visit, where the patient has not been booked or seen since. */
    private List<DeskItem> opdFollowUps(UUID h, LocalDate today, LocalDate tomorrow, int days) {
        return jdbc.query("SELECT c.id, c.follow_up_date, a.appointment_date AS visit_date, d.full_name AS doctor, " + PATIENT + """
                 FROM consultations c
                JOIN appointments a ON a.id = c.appointment_id
                JOIN patients p ON p.id = c.patient_id AND p.hospital_id = c.hospital_id
                JOIN doctors d ON d.id = c.doctor_id
                WHERE c.hospital_id = ? AND c.status = 'FINALIZED' AND c.follow_up_date BETWEEN ? AND ?
                  AND NOT EXISTS (SELECT 1 FROM appointments later WHERE later.hospital_id = c.hospital_id
                      AND later.patient_id = c.patient_id AND later.appointment_date > a.appointment_date
                      AND later.status <> 'CANCELLED')
                """, (rs, i) -> {
            LocalDate due = Db.date(rs, "follow_up_date");
            return item(rs, "FOLLOW_UP", Db.uuid(rs, "id"), due, null, rs.getString("doctor"),
                    "OPD visit on " + dmy(Db.date(rs, "visit_date")), "OPD", ChronoUnit.DAYS.between(due, today),
                    MessageType.FOLLOW_UP_REMINDER);
        }, h, today.minusDays(days), tomorrow);
    }

    /** Follow-up dates written on a discharge summary. */
    private List<DeskItem> dischargeFollowUps(UUID h, LocalDate today, LocalDate tomorrow, int days) {
        return jdbc.query("SELECT a.id, a.follow_up_date, a.discharged_at, d.full_name AS doctor, " + PATIENT + """
                 FROM admissions a
                JOIN patients p ON p.id = a.patient_id AND p.hospital_id = a.hospital_id
                JOIN doctors d ON d.id = a.doctor_id
                WHERE a.hospital_id = ? AND a.status = 'DISCHARGED' AND a.follow_up_date BETWEEN ? AND ?
                  AND NOT EXISTS (SELECT 1 FROM appointments later WHERE later.hospital_id = a.hospital_id
                      AND later.patient_id = a.patient_id
                      AND later.appointment_date > (a.discharged_at AT TIME ZONE 'Asia/Kolkata')::date
                      AND later.status <> 'CANCELLED')
                """, (rs, i) -> {
            LocalDate due = Db.date(rs, "follow_up_date");
            Instant out = Db.instant(rs, "discharged_at");
            return item(rs, "FOLLOW_UP", Db.uuid(rs, "id"), due, null, rs.getString("doctor"),
                    "Discharged on " + dmy(IndiaTime.dateOf(out)), "IPD", ChronoUnit.DAYS.between(due, today),
                    MessageType.FOLLOW_UP_REMINDER);
        }, h, today.minusDays(days), tomorrow);
    }

    private List<DeskItem> appointments(UUID h, LocalDate tomorrow) {
        return jdbc.query("SELECT a.id, a.appointment_date, a.appointment_time, a.visit_type, d.full_name AS doctor, " + PATIENT + """
                 FROM appointments a
                JOIN patients p ON p.id = a.patient_id AND p.hospital_id = a.hospital_id
                JOIN doctors d ON d.id = a.doctor_id
                WHERE a.hospital_id = ? AND a.appointment_date = ? AND a.status = 'BOOKED'
                ORDER BY a.appointment_time NULLS LAST, p.first_name
                """, (rs, i) -> item(rs, "APPOINTMENT", Db.uuid(rs, "id"), Db.date(rs, "appointment_date"),
                rs.getObject("appointment_time", LocalTime.class), rs.getString("doctor"),
                "FOLLOW_UP".equals(rs.getString("visit_type")) ? "Follow-up visit" : "New visit", "Desk", 0,
                MessageType.APPOINTMENT_REMINDER), h, tomorrow);
    }

    /**
     * Requests from the public booking page. WhatsApp only where the number belongs to a registered patient who
     * agreed to messages; otherwise reception calls.
     */
    private List<DeskItem> onlineBookings(UUID h, LocalDate tomorrow) {
        return jdbc.query("""
                SELECT b.id, b.booking_date, b.slot_time, b.patient_name, b.phone, b.language, b.reference,
                       d.full_name AS doctor,
                       (SELECT p.id FROM patients p WHERE p.hospital_id = b.hospital_id
                          AND (p.id = b.patient_id OR (b.patient_id IS NULL AND p.phone = b.phone))
                        ORDER BY p.whatsapp_consent DESC, p.created_at LIMIT 1) AS patient_id
                FROM online_bookings b JOIN doctors d ON d.id = b.doctor_id
                WHERE b.hospital_id = ? AND b.booking_date = ? AND b.status = 'BOOKED'
                ORDER BY b.slot_time
                """, (rs, i) -> {
            UUID patientId = Db.uuid(rs, "patient_id");
            Map<String, Object> p = patientId == null ? null : jdbc.queryForMap(
                    "SELECT uhid, whatsapp_consent FROM patients WHERE id = ?", patientId);
            boolean consent = p != null && Boolean.TRUE.equals(p.get("whatsapp_consent"));
            String reason = p == null
                    ? "This number is not a registered patient's, and the booking page does not ask about WhatsApp. Call the patient instead."
                    : WhatsAppService.consentProblem(consent, rs.getString("phone"));
            return new DeskItem("ONLINE_BOOKING", Db.uuid(rs, "id"), patientId, rs.getString("patient_name"),
                    p == null ? null : (String) p.get("uhid"), rs.getString("phone"),
                    "mr".equals(rs.getString("language")) ? "mr" : "en", Db.date(rs, "booking_date"),
                    rs.getObject("slot_time", LocalTime.class), rs.getString("doctor"),
                    "Booked online, ref. " + rs.getString("reference"), "Online", 0,
                    MessageType.APPOINTMENT_REMINDER.name(), reason == null, reason, null, null, null, null, null);
        }, h, tomorrow);
    }

    /** OPD reports released by the lab in the last two weeks and not yet marked collected. */
    private List<DeskItem> labReports(UUID h, LocalDate today) {
        return jdbc.query("SELECT o.id, o.order_number, o.completed_at, d.full_name AS doctor, "
                + "(SELECT count(*) FROM lab_order_items i WHERE i.order_id = o.id) AS tests, " + PATIENT + """
                 FROM lab_orders o
                JOIN patients p ON p.id = o.patient_id AND p.hospital_id = o.hospital_id
                LEFT JOIN doctors d ON d.id = o.doctor_id
                WHERE o.hospital_id = ? AND o.status = 'COMPLETED' AND o.admission_id IS NULL AND o.completed_at >= ?
                  AND NOT EXISTS (SELECT 1 FROM desk_contacts k WHERE k.hospital_id = o.hospital_id
                      AND k.reference_id = o.id AND k.outcome = 'COLLECTED')
                ORDER BY o.completed_at
                """, (rs, i) -> {
            Instant done = Db.instant(rs, "completed_at");
            LocalDate day = IndiaTime.dateOf(done);
            int tests = rs.getInt("tests");
            return item(rs, "LAB_REPORT", Db.uuid(rs, "id"), day, null, rs.getString("doctor"),
                    rs.getString("order_number") + " · " + tests + (tests == 1 ? " test" : " tests"), "Lab",
                    ChronoUnit.DAYS.between(day, today), MessageType.LAB_REPORT_READY);
        }, h, Db.ts(IndiaTime.startOf(today.minusDays(LAB_DAYS))));
    }

    private static DeskItem item(java.sql.ResultSet rs, String itemType, UUID refId, LocalDate date, LocalTime time,
                                 String doctor, String detail, String source, long overdueDays, MessageType type)
            throws java.sql.SQLException {
        String phone = rs.getString("phone");
        String reason = WhatsAppService.consentProblem(rs.getBoolean("whatsapp_consent"), phone);
        return new DeskItem(itemType, refId, Db.uuid(rs, "patient_id"), rs.getString("patient_name"), rs.getString("uhid"),
                phone, rs.getString("preferred_language"), date, time, doctor, detail, source, overdueDays, type.name(),
                reason == null, reason, null, null, null, null, null);
    }

    /** Adds the last WhatsApp message and the latest mark to each item. */
    private List<DeskItem> withMarks(UUID h, List<DeskItem> items) {
        if (items.isEmpty()) return items;
        List<UUID> ids = items.stream().map(DeskItem::refId).toList();
        String marks = String.join(",", ids.stream().map(x -> "?").toList());
        List<Object> args = new ArrayList<>();
        args.add(h);
        args.addAll(ids);
        Map<UUID, Instant> lastMessage = new HashMap<>();
        jdbc.query("SELECT reference_id, max(sent_at) AS last FROM whatsapp_messages WHERE hospital_id = ? AND reference_id IN ("
                + marks + ") GROUP BY reference_id", rs -> {
            lastMessage.put(Db.uuid(rs, "reference_id"), Db.instant(rs, "last"));
        }, args.toArray());
        Map<UUID, Object[]> lastMark = new HashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (k.reference_id) k.reference_id, k.outcome, k.note, k.marked_at, u.full_name
                FROM desk_contacts k LEFT JOIN user_accounts u ON u.id = k.marked_by
                WHERE k.hospital_id = ? AND k.reference_id IN (""" + marks + """
                ) ORDER BY k.reference_id, k.marked_at DESC
                """, rs -> {
            lastMark.put(Db.uuid(rs, "reference_id"), new Object[]{rs.getString("outcome"), rs.getString("note"),
                    rs.getString("full_name"), Db.instant(rs, "marked_at")});
        }, args.toArray());
        return items.stream().map(it -> {
            Object[] m = lastMark.get(it.refId());
            return new DeskItem(it.itemType(), it.refId(), it.patientId(), it.patientName(), it.uhid(), it.phone(),
                    it.language(), it.date(), it.time(), it.doctorName(), it.detail(), it.source(), it.overdueDays(),
                    it.messageType(), it.whatsappAllowed(), it.whatsappReason(), lastMessage.get(it.refId()),
                    m == null ? null : (String) m[0], m == null ? null : (String) m[1], m == null ? null : (String) m[2],
                    m == null ? null : (Instant) m[3]);
        }).toList();
    }

    @Transactional
    public void mark(MarkRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        boolean lab = "LAB_REPORT".equals(r.itemType());
        if (lab && "BOOKED".equals(r.outcome())) {
            throw new BadRequestException("A lab report is marked collected, not booked");
        }
        if (!lab && "COLLECTED".equals(r.outcome())) {
            throw new BadRequestException("Only a lab report can be marked collected");
        }
        String table = switch (r.itemType()) {
            case "APPOINTMENT" -> "appointments";
            case "ONLINE_BOOKING" -> "online_bookings";
            case "LAB_REPORT" -> "lab_orders";
            default -> null;
        };
        int found;
        if (table == null) {
            Integer c = jdbc.queryForObject("SELECT (SELECT count(*) FROM consultations WHERE id = ? AND hospital_id = ?) "
                    + "+ (SELECT count(*) FROM admissions WHERE id = ? AND hospital_id = ?)", Integer.class, r.refId(), h, r.refId(), h);
            found = c == null ? 0 : c;
        } else {
            Integer c = jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ? AND hospital_id = ?", Integer.class, r.refId(), h);
            found = c == null ? 0 : c;
        }
        if (found == 0) {
            throw new NotFoundException("Not found");
        }
        String note = r.note() == null || r.note().isBlank() ? null : r.note().trim();
        jdbc.update("""
                INSERT INTO desk_contacts (id, hospital_id, item_type, reference_id, outcome, note, marked_by, marked_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, r.itemType(), r.refId(), r.outcome(), note, me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "DESK_CONTACT_MARKED", r.itemType(), r.refId(), r.outcome() + (note == null ? "" : ": " + note));
    }

    private static String dmy(LocalDate d) {
        return d == null ? "" : String.format("%02d-%02d-%04d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
    }
}
