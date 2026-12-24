package com.medicore.hms.communication;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.ipd.IpdService;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * WhatsApp messages through ordinary WhatsApp links (https://wa.me/91XXXXXXXXXX?text=...): the app writes the
 * message in the patient's language and opens WhatsApp with it ready; a staff member presses send.
 *
 * Rules: a message goes only to the patient's own registered mobile number, only if the patient agreed to
 * WhatsApp messages, and every one is logged (who, when, which message, which number, the text). The patient
 * and the number are always taken from the hospital's own record, never from the request.
 */
@Service
public class WhatsAppService {

    /** What the button needs to know before anything is opened. */
    public record Preview(String type, String label, UUID refId, UUID patientId, String patientName, String phone,
                          String language, String text, boolean allowed, String reason, Instant lastSentAt) {
    }

    public record SendResult(UUID messageId, String url, String phone, String language, String text) {
    }

    public record ConsentView(UUID patientId, boolean allowed, String reason, String language) {
    }

    public record LogEntry(UUID id, String type, String label, UUID referenceId, UUID patientId, String patientName,
                           String phone, String language, String sentByName, Instant sentAt, String body) {
    }

    /** One message as it would be sent. {@code problem} says why it cannot go, if it cannot. */
    record Draft(MessageType type, UUID refId, UUID patientId, String patientName, String phone, String language,
                 boolean consent, Map<String, String> values, String problem) {
    }

    static final String NO_CONSENT = "The patient has not agreed to WhatsApp messages. Ask them at the desk and tick "
            + "\"Agrees to WhatsApp messages\" in their details.";
    static final String BAD_NUMBER = "The registered mobile number is not a 10-digit Indian mobile number. Correct it in the patient's details.";

    private final JdbcTemplate jdbc;
    private final MessageTemplateService templates;
    private final HospitalRepository hospitals;
    private final IpdService ipd;
    private final AuditService audit;

    public WhatsAppService(JdbcTemplate jdbc, MessageTemplateService templates, HospitalRepository hospitals,
                           IpdService ipd, AuditService audit) {
        this.jdbc = jdbc;
        this.templates = templates;
        this.hospitals = hospitals;
        this.ipd = ipd;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ public API

    @Transactional(readOnly = true)
    public Preview preview(MessageType type, UUID refId) {
        CurrentUser me = CurrentUser.get();
        // The text can hold clinical or money details: only those who send this kind of message see it.
        if (!type.senders().contains(me.role())) {
            throw new AccessDeniedException("Your role cannot send the " + type.label().toLowerCase() + " message");
        }
        Draft d = draft(me, type, refId);
        String text = d.values() == null ? null : text(me.hospitalId(), d);
        String reason = reason(me, d);
        return new Preview(type.name(), type.label(), refId, d.patientId(), d.patientName(), d.phone(), d.language(),
                text, reason == null, reason, lastSent(me.hospitalId(), type, refId));
    }

    /** Logs the message and returns the WhatsApp link that opens it. Refuses if any rule is not met. */
    @Transactional
    public SendResult send(MessageType type, UUID refId) {
        CurrentUser me = CurrentUser.get();
        if (!type.toPatient()) {
            throw new BadRequestException("Send the daily summary from the daily summary screen");
        }
        Draft d = draft(me, type, refId);
        String reason = reason(me, d);
        if (reason != null) {
            if (!type.senders().contains(me.role())) throw new AccessDeniedException(reason);
            throw new BadRequestException(reason);
        }
        String text = text(me.hospitalId(), d);
        UUID id = log(me, d.patientId(), type, refId, d.phone(), d.language(), text);
        return new SendResult(id, link(d.phone(), text), d.phone(), d.language(), text);
    }

    /** The text of a message as it would be sent now, or null if it could not be sent. Used by the demo data. */
    public String compose(CurrentUser as, MessageType type, UUID refId) {
        Draft d = draft(as, type, refId);
        return d.problem() != null || d.values() == null ? null : text(as.hospitalId(), d);
    }

    /** Records one message and returns its id. Also used for the owner's daily summary. */
    UUID log(CurrentUser me, UUID patientId, MessageType type, UUID refId, String phone, String language, String text) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO whatsapp_messages (id, hospital_id, patient_id, message_type, reference_id, phone, language,
                    body, sent_by, sent_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, me.hospitalId(), patientId, type.name(), refId, phone, language, text, me.userId(),
                Db.ts(Instant.now()));
        audit.record(me.hospitalId(), me.userId(), "WHATSAPP_MESSAGE_OPENED", patientId == null ? "HOSPITAL" : "PATIENT",
                patientId == null ? me.hospitalId() : patientId, type.name() + " to " + mask(phone));
        return id;
    }

    /** Whether each patient can get WhatsApp messages at all, for the buttons on a list. */
    @Transactional(readOnly = true)
    public List<ConsentView> consent(Collection<UUID> patientIds) {
        UUID h = CurrentUser.get().hospitalId();
        if (patientIds.isEmpty()) return List.of();
        List<UUID> ids = patientIds.stream().distinct().limit(200).toList();
        String marks = String.join(",", ids.stream().map(x -> "?").toList());
        List<Object> args = new ArrayList<>();
        args.add(h);
        args.addAll(ids);
        return jdbc.query("SELECT id, phone, whatsapp_consent, preferred_language FROM patients WHERE hospital_id = ? AND id IN ("
                + marks + ")", (rs, i) -> {
            String why = consentProblem(rs.getBoolean("whatsapp_consent"), rs.getString("phone"));
            return new ConsentView(Db.uuid(rs, "id"), why == null, why, rs.getString("preferred_language"));
        }, args.toArray());
    }

    @Transactional(readOnly = true)
    public List<LogEntry> messages(UUID patientId) {
        CurrentUser me = CurrentUser.get();
        String sql = """
                SELECT m.id, m.message_type, m.reference_id, m.patient_id, p.first_name, p.last_name, m.phone, m.language,
                       m.sent_at, m.body, u.full_name
                FROM whatsapp_messages m LEFT JOIN user_accounts u ON u.id = m.sent_by
                LEFT JOIN patients p ON p.id = m.patient_id AND p.hospital_id = m.hospital_id
                WHERE m.hospital_id = ?
                """;
        List<Object> args = new ArrayList<>(List.of(me.hospitalId()));
        if (patientId != null) {
            sql += " AND m.patient_id = ?";
            args.add(patientId);
        } else if (me.role() != Role.ADMIN) {
            throw new AccessDeniedException("Only the admin sees messages for all patients");
        }
        sql += " ORDER BY m.sent_at DESC LIMIT 100";
        return jdbc.query(sql, (rs, i) -> {
            MessageType type = MessageType.valueOf(rs.getString("message_type"));
            // The text itself only for those who may see what it says: the admin, doctors, and those who send that kind.
            boolean showBody = me.role() == Role.ADMIN || me.role() == Role.DOCTOR || type.senders().contains(me.role());
            String first = rs.getString("first_name");
            return new LogEntry(Db.uuid(rs, "id"), type.name(), type.label(), Db.uuid(rs, "reference_id"),
                    Db.uuid(rs, "patient_id"), first == null ? null : first + " " + rs.getString("last_name"),
                    rs.getString("phone"), rs.getString("language"), rs.getString("full_name"),
                    Db.instant(rs, "sent_at"), showBody ? rs.getString("body") : null);
        }, args.toArray());
    }

    // ------------------------------------------------------------------ rules

    private static String reason(CurrentUser me, Draft d) {
        if (!d.type().senders().contains(me.role())) {
            return "Your role cannot send the " + d.type().label().toLowerCase() + " message";
        }
        if (d.problem() != null) return d.problem();
        return consentProblem(d.consent(), d.phone());
    }

    static String consentProblem(boolean consent, String phone) {
        if (!consent) return NO_CONSENT;
        if (phone == null || !phone.matches("^[6-9][0-9]{9}$")) return BAD_NUMBER;
        return null;
    }

    static String link(String phone, String text) {
        return "https://wa.me/91" + phone + "?text=" + URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static String mask(String phone) {
        return phone == null || phone.length() < 4 ? "" : "XXXXXX" + phone.substring(phone.length() - 4);
    }

    private Instant lastSent(UUID h, MessageType type, UUID refId) {
        List<Instant> last = jdbc.query("""
                SELECT sent_at FROM whatsapp_messages WHERE hospital_id = ? AND message_type = ? AND reference_id = ?
                ORDER BY sent_at DESC LIMIT 1
                """, (rs, i) -> Db.instant(rs, "sent_at"), h, type.name(), refId);
        return last.isEmpty() ? null : last.get(0);
    }

    private String text(UUID h, Draft d) {
        Map<String, String> values = new HashMap<>(d.values());
        values.putAll(hospitalValues(h, d.language()));
        return MessageTemplateService.render(templates.body(h, d.type(), d.language()), values);
    }

    Map<String, String> hospitalValues(UUID h, String language) {
        Hospital hospital = hospitals.findById(h).orElseThrow();
        String name = hospital.getName();
        if ("mr".equals(language)) {
            String mr = templates.settings(h).hospitalNameMr();
            if (mr != null) name = mr;
        }
        return Map.of("hospital", name, "hospital_phone", hospital.getPhone() == null ? "" : hospital.getPhone());
    }

    // ------------------------------------------------------------------ building each message

    Draft draft(CurrentUser me, MessageType type, UUID refId) {
        UUID h = me.hospitalId();
        return switch (type) {
            case APPOINTMENT_CONFIRMATION -> appointment(h, type, refId);
            case APPOINTMENT_REMINDER -> {
                Integer isAppointment = jdbc.queryForObject("SELECT count(*) FROM appointments WHERE id = ? AND hospital_id = ?",
                        Integer.class, refId, h);
                yield isAppointment != null && isAppointment > 0 ? appointment(h, type, refId) : onlineBooking(h, refId);
            }
            case PRESCRIPTION -> prescription(h, refId);
            case LAB_REPORT_READY -> labReport(h, refId);
            case OPD_RECEIPT -> receipt(h, refId);
            case IPD_BILL -> ipdBill(h, refId);
            case DISCHARGE -> discharge(h, refId);
            case FOLLOW_UP_REMINDER -> followUp(h, refId);
            case DAILY_SUMMARY -> throw new BadRequestException("Send the daily summary from the daily summary screen");
        };
    }

    private Map<String, Object> one(String sql, String notFound, Object... args) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, args);
        if (rows.isEmpty()) throw new NotFoundException(notFound);
        return rows.get(0);
    }

    private static Draft draft(MessageType type, UUID refId, Map<String, Object> row, Map<String, String> values,
                               String problem) {
        String lang = (String) row.get("preferred_language");
        return new Draft(type, refId, (UUID) row.get("patient_id"),
                row.get("first_name") + " " + row.get("last_name"), (String) row.get("phone"), lang,
                Boolean.TRUE.equals(row.get("whatsapp_consent")), values, problem);
    }

    private static final String PATIENT_COLUMNS =
            "p.id AS patient_id, p.first_name, p.last_name, p.phone, p.whatsapp_consent, p.preferred_language";

    private Draft appointment(UUID h, MessageType type, UUID id) {
        Map<String, Object> r = one("SELECT a.appointment_date, a.appointment_time, a.walk_in, a.status, a.token_number, "
                + "d.full_name AS doctor, dep.name AS department, " + PATIENT_COLUMNS + """
                 FROM appointments a JOIN patients p ON p.id = a.patient_id AND p.hospital_id = a.hospital_id
                JOIN doctors d ON d.id = a.doctor_id JOIN departments dep ON dep.id = d.department_id
                WHERE a.id = ? AND a.hospital_id = ?
                """, "Appointment not found", id, h);
        String lang = (String) r.get("preferred_language");
        String status = (String) r.get("status");
        String problem = switch (status) {
            case "CANCELLED" -> "This appointment was cancelled";
            case "COMPLETED", "IN_CONSULTATION" -> "The patient has already been seen";
            case "WAITING" -> type == MessageType.APPOINTMENT_REMINDER ? "The patient has already arrived" : null;
            default -> null;
        };
        LocalDate date = toDate(r.get("appointment_date"));
        Integer token = r.get("token_number") == null ? null : ((Number) r.get("token_number")).intValue();
        Map<String, String> v = new HashMap<>();
        v.put("patient", r.get("first_name") + " " + r.get("last_name"));
        v.put("doctor", (String) r.get("doctor"));
        v.put("department", Words.department((String) r.get("department"), lang));
        v.put("date", MarathiDirections.date(date, lang));
        v.put("time", r.get("appointment_time") == null ? Words.opdHours(lang)
                : MarathiDirections.time(toTime(r.get("appointment_time")), lang));
        v.put("token", token == null ? Words.tokenAtDesk(lang) : "mr".equals(lang) ? MarathiDirections.digits(token.toString()) : token.toString());
        return draft(type, id, r, v, problem);
    }

    /**
     * A request from the public booking page. The booking form does not ask about WhatsApp, so a reminder
     * goes only where the same mobile number belongs to a registered patient who agreed to WhatsApp messages.
     */
    private Draft onlineBooking(UUID h, UUID id) {
        Map<String, Object> b = one("""
                SELECT b.patient_name, b.phone, b.language, b.status, b.booking_date, b.slot_time, b.patient_id,
                       d.full_name AS doctor, dep.name AS department
                FROM online_bookings b JOIN doctors d ON d.id = b.doctor_id JOIN departments dep ON dep.id = d.department_id
                WHERE b.id = ? AND b.hospital_id = ?
                """, "Booking not found", id, h);
        String phone = (String) b.get("phone");
        String lang = "mr".equals(b.get("language")) ? "mr" : "en";
        List<Map<String, Object>> match = b.get("patient_id") != null
                ? jdbc.queryForList("SELECT id, whatsapp_consent FROM patients WHERE id = ? AND hospital_id = ?", b.get("patient_id"), h)
                : jdbc.queryForList("SELECT id, whatsapp_consent FROM patients WHERE hospital_id = ? AND phone = ? "
                        + "ORDER BY whatsapp_consent DESC, created_at LIMIT 1", h, phone);
        boolean consent = !match.isEmpty() && Boolean.TRUE.equals(match.get(0).get("whatsapp_consent"));
        String problem = !"BOOKED".equals(b.get("status")) ? ("CANCELLED".equals(b.get("status"))
                ? "This booking was cancelled" : "The patient has already arrived") : null;
        if (problem == null && !consent) {
            problem = match.isEmpty()
                    ? "This number is not a registered patient's, and the booking page does not ask about WhatsApp. Call the patient instead."
                    : NO_CONSENT;
        }
        Map<String, String> v = new HashMap<>();
        v.put("patient", (String) b.get("patient_name"));
        v.put("doctor", (String) b.get("doctor"));
        v.put("department", Words.department((String) b.get("department"), lang));
        v.put("date", MarathiDirections.date(toDate(b.get("booking_date")), lang));
        v.put("time", MarathiDirections.time(toTime(b.get("slot_time")), lang));
        return new Draft(MessageType.APPOINTMENT_REMINDER, id, match.isEmpty() ? null : (UUID) match.get(0).get("id"),
                (String) b.get("patient_name"), phone, lang, consent, v, problem);
    }

    private Draft prescription(UUID h, UUID consultationId) {
        Map<String, Object> r = one("SELECT c.status, c.follow_up_date, a.appointment_date, d.full_name AS doctor, "
                + PATIENT_COLUMNS + """
                 FROM consultations c JOIN appointments a ON a.id = c.appointment_id
                JOIN patients p ON p.id = c.patient_id AND p.hospital_id = c.hospital_id JOIN doctors d ON d.id = c.doctor_id
                WHERE c.id = ? AND c.hospital_id = ?
                """, "Consultation not found", consultationId, h);
        String lang = (String) r.get("preferred_language");
        List<Map<String, Object>> items = jdbc.queryForList("""
                SELECT medicine_name, dose, frequency, duration, instructions FROM prescription_items
                WHERE consultation_id = ? AND hospital_id = ? ORDER BY sort_order
                """, consultationId, h);
        String problem = !"FINALIZED".equals(r.get("status")) ? "Finalize the consultation before sending the prescription"
                : items.isEmpty() ? "No medicines were prescribed at this visit" : null;
        Map<String, String> v = new HashMap<>();
        v.put("patient", r.get("first_name") + " " + r.get("last_name"));
        v.put("doctor", (String) r.get("doctor"));
        v.put("date", MarathiDirections.date(toDate(r.get("appointment_date")), lang));
        v.put("medicines", medicines(items, lang));
        LocalDate follow = toDate(r.get("follow_up_date"));
        v.put("follow_up", follow == null ? Words.asNeeded(lang) : MarathiDirections.date(follow, lang));
        return draft(MessageType.PRESCRIPTION, consultationId, r, v, problem);
    }

    /** "1. Paracetamol 650 mg Tablet – सकाळी १ गोळी, रात्री १ गोळी · जेवणानंतर · ३ दिवस", one line per medicine. */
    static String medicines(List<Map<String, Object>> items, String lang) {
        List<String> lines = new ArrayList<>();
        int n = 1;
        for (Map<String, Object> it : items) {
            String name = (String) it.get("medicine_name");
            String dose = (String) it.get("dose");
            String freq = (String) it.get("frequency");
            String dur = (String) it.get("duration");
            String ins = (String) it.get("instructions");
            String how = "mr".equals(lang)
                    ? MarathiDirections.line(name, dose, freq, dur, ins).text()
                    : MarathiDirections.english(dose, freq, dur, ins);
            String number = "mr".equals(lang) ? MarathiDirections.digits(String.valueOf(n)) : String.valueOf(n);
            lines.add(number + ". " + name + (how.isEmpty() ? "" : " – " + how));
            n++;
        }
        return String.join("\n", lines);
    }

    /**
     * Only for a report the lab has released (completed and signed). The message says that it is ready and
     * what to do; it never lists the tests or the results.
     */
    private Draft labReport(UUID h, UUID orderId) {
        Map<String, Object> r = one("SELECT o.order_number, o.status, o.completed_at, d.full_name AS doctor, "
                + PATIENT_COLUMNS + """
                 FROM lab_orders o JOIN patients p ON p.id = o.patient_id AND p.hospital_id = o.hospital_id
                LEFT JOIN doctors d ON d.id = o.doctor_id
                WHERE o.id = ? AND o.hospital_id = ?
                """, "Lab order not found", orderId, h);
        String lang = (String) r.get("preferred_language");
        String problem = "COMPLETED".equals(r.get("status")) ? null
                : "CANCELLED".equals(r.get("status")) ? "This lab order was cancelled" : "The report is not released yet";
        Map<String, String> v = new HashMap<>();
        v.put("patient", r.get("first_name") + " " + r.get("last_name"));
        v.put("doctor", r.get("doctor") == null ? Words.yourDoctor(lang) : (String) r.get("doctor"));
        v.put("report_no", (String) r.get("order_number"));
        Instant done = r.get("completed_at") instanceof java.sql.Timestamp ts ? ts.toInstant() : null;
        v.put("date", done == null ? "" : MarathiDirections.date(IndiaTime.dateOf(done), lang));
        return draft(MessageType.LAB_REPORT_READY, orderId, r, v, problem);
    }

    private Draft receipt(UUID h, UUID paymentId) {
        Map<String, Object> r = one("SELECT pay.receipt_number, pay.amount, pay.received_at, i.invoice_number, i.total_amount, "
                + "i.paid_amount, " + PATIENT_COLUMNS + """
                 FROM payments pay JOIN invoices i ON i.id = pay.invoice_id AND i.hospital_id = pay.hospital_id
                JOIN patients p ON p.id = i.patient_id AND p.hospital_id = i.hospital_id
                WHERE pay.id = ? AND pay.hospital_id = ?
                """, "Payment not found", paymentId, h);
        String lang = (String) r.get("preferred_language");
        BigDecimal total = (BigDecimal) r.get("total_amount");
        BigDecimal paid = (BigDecimal) r.get("paid_amount");
        Map<String, String> v = new HashMap<>();
        v.put("patient", r.get("first_name") + " " + r.get("last_name"));
        v.put("amount", rupees((BigDecimal) r.get("amount")));
        v.put("date", MarathiDirections.date(IndiaTime.dateOf(((java.sql.Timestamp) r.get("received_at")).toInstant()), lang));
        v.put("receipt_no", (String) r.get("receipt_number"));
        v.put("bill_no", (String) r.get("invoice_number"));
        v.put("total", rupees(total));
        v.put("balance", rupees(total.subtract(paid)));
        return draft(MessageType.OPD_RECEIPT, paymentId, r, v, null);
    }

    private Draft ipdBill(UUID h, UUID admissionId) {
        Map<String, Object> r = one("SELECT a.admission_number, " + PATIENT_COLUMNS + """
                 FROM admissions a JOIN patients p ON p.id = a.patient_id AND p.hospital_id = a.hospital_id
                WHERE a.id = ? AND a.hospital_id = ?
                """, "Admission not found", admissionId, h);
        String lang = (String) r.get("preferred_language");
        IpdService.Bill bill = ipd.bill(h, admissionId);
        Map<String, String> v = new HashMap<>();
        v.put("patient", r.get("first_name") + " " + r.get("last_name"));
        v.put("admission_no", (String) r.get("admission_number"));
        v.put("date", MarathiDirections.date(IndiaTime.today(), lang));
        v.put("total", rupees(bill.total()));
        v.put("paid", rupees(bill.paid()));
        // More paid in advance than billed so far: say what is left, never a minus amount.
        v.put("balance", bill.balance().signum() >= 0 ? rupees(bill.balance())
                : "mr".equals(lang) ? "₹0 (" + rupees(bill.balance().negate()) + " आगाऊ रक्कम शिल्लक)"
                : "₹0 (" + rupees(bill.balance().negate()) + " advance left)");
        return draft(MessageType.IPD_BILL, admissionId, r, v, null);
    }

    private Draft discharge(UUID h, UUID admissionId) {
        Map<String, Object> r = one("SELECT a.status, a.discharged_at, a.discharge_advice, a.follow_up_date, d.full_name AS doctor, "
                + PATIENT_COLUMNS + """
                 FROM admissions a JOIN patients p ON p.id = a.patient_id AND p.hospital_id = a.hospital_id
                JOIN doctors d ON d.id = a.doctor_id
                WHERE a.id = ? AND a.hospital_id = ?
                """, "Admission not found", admissionId, h);
        String lang = (String) r.get("preferred_language");
        String problem = "DISCHARGED".equals(r.get("status")) ? null : "The patient has not been discharged yet";
        Map<String, String> v = new HashMap<>();
        v.put("patient", r.get("first_name") + " " + r.get("last_name"));
        v.put("doctor", (String) r.get("doctor"));
        Instant at = r.get("discharged_at") instanceof java.sql.Timestamp ts ? ts.toInstant() : null;
        v.put("date", at == null ? "" : MarathiDirections.date(IndiaTime.dateOf(at), lang));
        v.put("advice", shortAdvice((String) r.get("discharge_advice")));
        LocalDate follow = toDate(r.get("follow_up_date"));
        v.put("follow_up", follow == null ? Words.asNeeded(lang) : MarathiDirections.date(follow, lang));
        return draft(MessageType.DISCHARGE, admissionId, r, v, problem);
    }

    /** The key advice only: the message must stay short enough to read on a phone. */
    static String shortAdvice(String advice) {
        if (advice == null || advice.isBlank()) return "-";
        // Line by line rather than one regex over the whole text, which is slow on long runs of spaces.
        String a = advice.strip().lines().map(String::strip).filter(l -> !l.isEmpty())
                .collect(java.util.stream.Collectors.joining("; "));
        return a.length() <= 300 ? a : a.substring(0, 297).replaceAll("\\s+\\S*$", "") + "…";
    }

    /** A follow-up date written by the doctor at an OPD visit (consultation) or at discharge (admission). */
    private Draft followUp(UUID h, UUID refId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT c.follow_up_date, d.full_name AS doctor, " + PATIENT_COLUMNS + """
                 FROM consultations c JOIN patients p ON p.id = c.patient_id AND p.hospital_id = c.hospital_id
                JOIN doctors d ON d.id = c.doctor_id
                WHERE c.id = ? AND c.hospital_id = ? AND c.status = 'FINALIZED'
                """, refId, h);
        if (rows.isEmpty()) {
            rows = jdbc.queryForList("SELECT a.follow_up_date, d.full_name AS doctor, " + PATIENT_COLUMNS + """
                     FROM admissions a JOIN patients p ON p.id = a.patient_id AND p.hospital_id = a.hospital_id
                    JOIN doctors d ON d.id = a.doctor_id
                    WHERE a.id = ? AND a.hospital_id = ? AND a.status = 'DISCHARGED'
                    """, refId, h);
        }
        if (rows.isEmpty()) throw new NotFoundException("Follow-up not found");
        Map<String, Object> r = rows.get(0);
        String lang = (String) r.get("preferred_language");
        LocalDate follow = toDate(r.get("follow_up_date"));
        Map<String, String> v = new HashMap<>();
        v.put("patient", r.get("first_name") + " " + r.get("last_name"));
        v.put("doctor", (String) r.get("doctor"));
        v.put("date", follow == null ? "" : MarathiDirections.date(follow, lang));
        return draft(MessageType.FOLLOW_UP_REMINDER, refId, r, v, follow == null ? "No follow-up date was written" : null);
    }

    // ------------------------------------------------------------------ formats

    /** "₹1,25,000" or "₹1,250.50", with Indian digit grouping. */
    static String rupees(BigDecimal amount) {
        if (amount == null) amount = BigDecimal.ZERO;
        BigDecimal a = amount.setScale(2, RoundingMode.HALF_UP);
        boolean negative = a.signum() < 0;
        a = a.abs();
        String whole = a.toBigInteger().toString();
        String paise = a.remainder(BigDecimal.ONE).movePointRight(2).setScale(0, RoundingMode.HALF_UP).toPlainString();
        StringBuilder grouped = new StringBuilder();
        int len = whole.length();
        if (len <= 3) {
            grouped.append(whole);
        } else {
            String head = whole.substring(0, len - 3);
            String tail = whole.substring(len - 3);
            StringBuilder h = new StringBuilder();
            for (int i = 0; i < head.length(); i++) {
                if (i > 0 && (head.length() - i) % 2 == 0) h.append(',');
                h.append(head.charAt(i));
            }
            grouped.append(h).append(',').append(tail);
        }
        String out = "₹" + grouped + ("0".equals(paise) ? "" : "." + (paise.length() == 1 ? "0" + paise : paise));
        return negative ? "-" + out : out;
    }

    static LocalDate toDate(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDate d) return d;
        return LocalDate.parse(v.toString());
    }

    static LocalTime toTime(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Time t) return t.toLocalTime();
        if (v instanceof LocalTime t) return t;
        return LocalTime.parse(v.toString());
    }

    /** Short fixed phrases used inside messages. */
    static final class Words {
        private Words() {
        }

        private static final Map<String, String> DEPARTMENTS = new LinkedHashMap<>();
        static {
            DEPARTMENTS.put("General Medicine", "जनरल मेडिसिन");
            DEPARTMENTS.put("Obstetrics & Gynaecology", "स्त्रीरोग व प्रसूती");
            DEPARTMENTS.put("Gynaecology", "स्त्रीरोग");
            DEPARTMENTS.put("Orthopaedics", "अस्थिरोग");
            DEPARTMENTS.put("Paediatrics", "बालरोग");
            DEPARTMENTS.put("General Surgery", "जनरल सर्जरी");
            DEPARTMENTS.put("Casualty & Emergency", "कॅज्युअल्टी");
            DEPARTMENTS.put("ENT", "कान, नाक, घसा");
            DEPARTMENTS.put("Ophthalmology", "नेत्ररोग");
            DEPARTMENTS.put("Cardiology", "हृदयरोग");
        }

        static String department(String name, String lang) {
            return "mr".equals(lang) ? DEPARTMENTS.getOrDefault(name, name) : name;
        }

        static String opdHours(String lang) {
            return "mr".equals(lang) ? "ओपीडी वेळेत" : "during OPD hours";
        }

        static String tokenAtDesk(String lang) {
            return "mr".equals(lang) ? "रिसेप्शनवर मिळेल" : "given at the reception desk";
        }

        static String asNeeded(String lang) {
            return "mr".equals(lang) ? "गरज असल्यास" : "only if needed";
        }

        static String yourDoctor(String lang) {
            return "mr".equals(lang) ? "डॉक्टर" : "your doctor";
        }
    }
}
