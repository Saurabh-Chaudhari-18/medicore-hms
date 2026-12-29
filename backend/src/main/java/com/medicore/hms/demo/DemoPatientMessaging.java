package com.medicore.hms.demo;

import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.communication.MessageType;
import com.medicore.hms.communication.WhatsAppService;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.tenant.Hospital;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Synthetic data for the patients' language, WhatsApp agreement, message log and the follow-up desk:
 * most patients read Marathi and about two in three agreed to WhatsApp; some follow-ups are due today,
 * tomorrow or overdue; a few appointments tomorrow; a handful of lab reports waiting to be collected.
 * The one-time part runs once per hospital; the dated part is topped up whenever the desk would be empty.
 */
@Component
@Profile("demo")
public class DemoPatientMessaging {

    private final JdbcTemplate jdbc;
    private final WhatsAppService whatsapp;

    public DemoPatientMessaging(JdbcTemplate jdbc, WhatsAppService whatsapp) {
        this.jdbc = jdbc;
        this.whatsapp = whatsapp;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        List<UUID> reception = jdbc.queryForList(
                "SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'RECEPTIONIST' ORDER BY created_at LIMIT 1", UUID.class, h);
        List<UUID> admin = jdbc.queryForList(
                "SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'ADMIN' ORDER BY created_at LIMIT 1", UUID.class, h);
        if (reception.isEmpty() || admin.isEmpty()) return;
        UUID receptionId = reception.get(0);
        UUID adminId = admin.get(0);
        Integer done = jdbc.queryForObject("SELECT count(*) FROM messaging_settings WHERE hospital_id = ?", Integer.class, h);
        if (done == null || done == 0) {
            languagesAndConsent(h, receptionId);
            jdbc.update("""
                    INSERT INTO messaging_settings (hospital_id, hospital_name_mr, owner_name, owner_phone, owner_language,
                        updated_by, updated_at)
                    VALUES (?, ?, ?, ?, 'en', ?, now())
                    """, h, "पाटील हॉस्पिटल, चोपडा", "Dr. Sharad Patil (owner)", "9800000090", adminId);
            olderLabReportsCollected(h, receptionId);
            overdueAlreadyHandled(h, receptionId);
        }
        followUpsDue(h);
        appointmentsTomorrow(h, receptionId);
        messageLog(h, receptionId);
    }

    /** About four in five read Marathi; about two in three agreed to WhatsApp when asked at registration. */
    private void languagesAndConsent(UUID h, UUID receptionId) {
        jdbc.update("""
                UPDATE patients SET
                    preferred_language = CASE WHEN abs(hashtext(uhid)) % 5 = 0 THEN 'en' ELSE 'mr' END,
                    whatsapp_consent = abs(hashtext(uhid || 'wa')) % 3 <> 0,
                    whatsapp_consent_at = CASE WHEN abs(hashtext(uhid || 'wa')) % 3 <> 0 THEN LEAST(created_at, (SELECT min(a.created_at) FROM appointments a WHERE a.hospital_id = patients.hospital_id AND a.patient_id = patients.id)) + interval '4 minutes' END,
                    whatsapp_consent_by = CASE WHEN abs(hashtext(uhid || 'wa')) % 3 <> 0 THEN ?::uuid END
                WHERE hospital_id = ?
                """, receptionId, h);
        // The named demo patients, so every case can be shown.
        named(h, "9800000001", "mr", true, receptionId);    // Ramesh Shinde
        named(h, "9800000002", "mr", true, receptionId);    // Sunita Pawar
        named(h, "9800000003", "mr", true, receptionId);    // Aarav Mahajan (his mother's phone)
        named(h, "9800000004", "en", true, receptionId);    // Priya Chaudhari
        named(h, "9800000005", "mr", false, receptionId);   // Vijay Sonawane: no smartphone
        named(h, "9800000006", "en", true, receptionId);    // Anjali Borse
    }

    private void named(UUID h, String phone, String lang, boolean consent, UUID receptionId) {
        jdbc.update("""
                UPDATE patients SET preferred_language = ?, whatsapp_consent = ?,
                    whatsapp_consent_at = CASE WHEN ? THEN LEAST(created_at, (SELECT min(a.created_at) FROM appointments a WHERE a.patient_id = patients.id)) + interval '4 minutes' END,
                    whatsapp_consent_by = CASE WHEN ? THEN ?::uuid END
                WHERE hospital_id = ? AND phone = ?
                """, lang, consent, consent, consent, receptionId, h, phone);
    }

    /**
     * Follow-up dates on recent visits: some today, some tomorrow, some a few days overdue. Topped up when fewer than
     * six are waiting, so the desk is never empty in a demo.
     */
    private void followUpsDue(UUID h) {
        LocalDate today = IndiaTime.today();
        Integer waiting = jdbc.queryForObject("""
                SELECT count(*) FROM consultations c JOIN appointments a ON a.id = c.appointment_id
                WHERE c.hospital_id = ? AND c.status = 'FINALIZED' AND c.follow_up_date BETWEEN ? AND ?
                  AND NOT EXISTS (SELECT 1 FROM appointments later WHERE later.hospital_id = c.hospital_id
                      AND later.patient_id = c.patient_id AND later.appointment_date > a.appointment_date
                      AND later.status <> 'CANCELLED')
                """, Integer.class, h, today.minusDays(7), today.plusDays(1));
        if (waiting != null && waiting >= 6) return;
        // Visits 6 to 20 days ago, one per patient, whose patient has not come back since.
        List<Map<String, Object>> visits = jdbc.queryForList("""
                SELECT DISTINCT ON (c.patient_id) c.id, a.appointment_date FROM consultations c
                JOIN appointments a ON a.id = c.appointment_id
                WHERE c.hospital_id = ? AND c.status = 'FINALIZED' AND a.appointment_date BETWEEN ? AND ?
                  AND NOT EXISTS (SELECT 1 FROM appointments later WHERE later.hospital_id = c.hospital_id
                      AND later.patient_id = c.patient_id AND later.appointment_date > a.appointment_date)
                ORDER BY c.patient_id, a.appointment_date DESC
                LIMIT 14
                """, h, today.minusDays(20), today.minusDays(6));
        int[] offsets = {0, 0, 0, 0, 1, 1, 1, 1, -1, -2, -3, -4, -6, -9};
        for (int i = 0; i < visits.size() && i < offsets.length; i++) {
            LocalDate due = today.plusDays(offsets[i]);
            if (due.getDayOfWeek() == DayOfWeek.SUNDAY) due = due.plusDays(offsets[i] >= 0 ? 1 : -1);
            jdbc.update("UPDATE consultations SET follow_up_date = ? WHERE id = ? AND hospital_id = ?", due, visits.get(i).get("id"), h);
        }
    }

    /** A few desk bookings for tomorrow (none on a Sunday, when the OPD is closed). */
    private void appointmentsTomorrow(UUID h, UUID receptionId) {
        LocalDate tomorrow = IndiaTime.today().plusDays(1);
        if (tomorrow.getDayOfWeek() == DayOfWeek.SUNDAY) return;
        Integer existing = jdbc.queryForObject("SELECT count(*) FROM appointments WHERE hospital_id = ? AND appointment_date = ? AND status = 'BOOKED'",
                Integer.class, h, tomorrow);
        if (existing != null && existing > 0) return;
        String[][] bookings = {
                {"9800000002", "Dr. Pratibha Patil", "10:30", "FOLLOW_UP"},
                {"9800000005", "Dr. Sharad Patil", "11:00", "FOLLOW_UP"},
                {"9800000006", "Dr. Bharat Patil", "18:15", "NEW"},
        };
        for (String[] b : bookings) {
            List<UUID> patient = jdbc.queryForList("SELECT id FROM patients WHERE hospital_id = ? AND phone = ? ORDER BY created_at LIMIT 1",
                    UUID.class, h, b[0]);
            List<UUID> doctor = jdbc.queryForList("SELECT id FROM doctors WHERE hospital_id = ? AND full_name = ?", UUID.class, h, b[1]);
            if (patient.isEmpty() || doctor.isEmpty()) continue;
            jdbc.update("""
                    INSERT INTO appointments (id, hospital_id, patient_id, doctor_id, appointment_date, appointment_time, walk_in,
                        visit_type, status, notes, created_by, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, FALSE, ?, 'BOOKED', 'Booked on the phone', ?, now() - interval '1 day')
                    """, UUID.randomUUID(), h, patient.get(0), doctor.get(0), tomorrow, LocalTime.parse(b[2]), b[3], receptionId);
        }
        // An online request from a registered patient who agreed to WhatsApp, so the reminder can go.
        List<UUID> sharad = jdbc.queryForList("SELECT id FROM doctors WHERE hospital_id = ? AND full_name = 'Dr. Sharad Patil'", UUID.class, h);
        if (!sharad.isEmpty()) {
            jdbc.update("""
                    INSERT INTO online_bookings (id, hospital_id, reference, doctor_id, booking_date, slot_time, patient_name, phone,
                        age, gender, reason, language, status, created_at)
                    SELECT ?, ?, ?, ?, ?, '19:15', 'Priya Chaudhari', '9800000004', 34, 'FEMALE', 'Thyroid report review', 'en',
                        'BOOKED', now() - interval '5 hours'
                    WHERE NOT EXISTS (SELECT 1 FROM online_bookings WHERE hospital_id = ? AND phone = '9800000004'
                        AND booking_date = ? AND status = 'BOOKED')
                    ON CONFLICT DO NOTHING
                    """, UUID.randomUUID(), h, "PC" + String.format("%04d", Math.abs(tomorrow.hashCode()) % 10000), sharad.get(0),
                    tomorrow, h, tomorrow);
        }
    }

    /** Most OPD lab reports from before today have been collected; today's and a few others are still at the counter. */
    private void olderLabReportsCollected(UUID h, UUID receptionId) {
        LocalDate today = IndiaTime.today();
        List<UUID> old = jdbc.queryForList("""
                SELECT id FROM lab_orders WHERE hospital_id = ? AND status = 'COMPLETED' AND admission_id IS NULL
                  AND completed_at >= ? AND completed_at < ? ORDER BY completed_at
                """, UUID.class, h, Db.ts(IndiaTime.startOf(today.minusDays(15))), Db.ts(IndiaTime.startOf(today)));
        for (int i = 0; i < old.size(); i++) {
            boolean recent = i >= old.size() - 16;
            if (!recent || i % 4 != 0) {
                mark(h, "LAB_REPORT", old.get(i), "COLLECTED", null, receptionId, Duration.ofHours(30));
            }
        }
    }

    /**
     * Reception has already worked through most of the older overdue follow-ups: booked, called, or could not reach.
     * What is left on the desk's to-do list is a realistic day's work.
     */
    private void overdueAlreadyHandled(UUID h, UUID receptionId) {
        LocalDate today = IndiaTime.today();
        List<UUID> overdue = jdbc.queryForList("""
                SELECT c.id FROM consultations c WHERE c.hospital_id = ? AND c.status = 'FINALIZED'
                  AND c.follow_up_date BETWEEN ? AND ? ORDER BY c.follow_up_date, c.id
                """, UUID.class, h, today.minusDays(30), today.minusDays(1));
        String[][] outcomes = {
                {"BOOKED", "Will come on Monday"}, {"CONTACTED", "Feeling better, will come if needed"},
                {"BOOKED", "Booked for next week"}, {"NOT_REACHABLE", "No answer, try again in the evening"},
                {"CONTACTED", "Son will bring him on Saturday"}, {"BOOKED", null}, {"CONTACTED", "Medicines finished, will come"},
                {"NOT_REACHABLE", "Number switched off"}};
        for (int i = 0; i < overdue.size(); i++) {
            if (i % 5 == 4) continue;   // about one in five not yet called
            String[] o = outcomes[i % outcomes.length];
            mark(h, "FOLLOW_UP", overdue.get(i), o[0], o[1], receptionId, Duration.ofHours(3 + (i % 20)));
        }
    }

    /** A short history of messages for the named patients, so the log on their page is not empty. */
    private void messageLog(UUID h, UUID receptionId) {
        Integer any = jdbc.queryForObject("SELECT count(*) FROM whatsapp_messages WHERE hospital_id = ?", Integer.class, h);
        if (any != null && any > 0) return;
        CurrentUser reception = new CurrentUser(receptionId, h, Role.RECEPTIONIST, "Reception");
        for (String phone : List.of("9800000001", "9800000002", "9800000004")) {
            List<Map<String, Object>> visits = jdbc.queryForList("""
                    SELECT a.appointment_date, a.patient_id, c.id AS consultation_id, c.follow_up_date, d.user_id AS doctor_user
                    FROM appointments a JOIN patients p ON p.id = a.patient_id
                    JOIN doctors d ON d.id = a.doctor_id
                    JOIN consultations c ON c.appointment_id = a.id AND c.status = 'FINALIZED'
                    WHERE a.hospital_id = ? AND p.phone = ? AND a.status = 'COMPLETED'
                    ORDER BY a.appointment_date DESC LIMIT 2
                    """, h, phone);
            for (Map<String, Object> v : visits) {
                UUID patientId = (UUID) v.get("patient_id");
                UUID consultation = (UUID) v.get("consultation_id");
                Instant day = IndiaTime.startOf(date(v.get("appointment_date")));
                CurrentUser doctor = new CurrentUser((UUID) v.get("doctor_user"), h, Role.DOCTOR, "Doctor");
                String rx = whatsapp.compose(doctor, MessageType.PRESCRIPTION, consultation);
                if (rx != null) {
                    insertLog(h, patientId, MessageType.PRESCRIPTION, consultation, phone, rx, (UUID) v.get("doctor_user"),
                            day.plus(Duration.ofHours(6).plusMinutes(20)));
                }
                if (v.get("follow_up_date") != null) {
                    String reminder = whatsapp.compose(reception, MessageType.FOLLOW_UP_REMINDER, consultation);
                    if (reminder != null) {
                        insertLog(h, patientId, MessageType.FOLLOW_UP_REMINDER, consultation, phone, reminder, receptionId,
                                day.plus(Duration.ofHours(7)));
                    }
                }
            }
        }
    }

    private void insertLog(UUID h, UUID patientId, MessageType type, UUID refId, String phone, String body, UUID by, Instant at) {
        String lang = jdbc.queryForObject("SELECT preferred_language FROM patients WHERE id = ?", String.class, patientId);
        jdbc.update("""
                INSERT INTO whatsapp_messages (id, hospital_id, patient_id, message_type, reference_id, phone, language, body,
                    sent_by, sent_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, patientId, type.name(), refId, phone, lang, body, by, Db.ts(at));
    }

    private void mark(UUID h, String type, UUID ref, String outcome, String note, UUID by, Duration ago) {
        jdbc.update("""
                INSERT INTO desk_contacts (id, hospital_id, item_type, reference_id, outcome, note, marked_by, marked_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, type, ref, outcome, note, by, Db.ts(Instant.now().minus(ago)));
    }

    private static LocalDate date(Object v) {
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDate d) return d;
        return LocalDate.parse(v.toString());
    }
}
