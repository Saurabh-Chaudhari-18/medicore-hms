package com.medicore.hms.communication;

import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.common.Db;
import com.medicore.hms.identity.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What patient-facing screens and printouts need to speak the patient's language: the preferred language
 * and WhatsApp agreement of one patient, and a prescription's directions in Marathi.
 */
@RestController
public class PatientCommunicationController {

    public record Communication(UUID patientId, String preferredLanguage, boolean whatsappConsent,
                                Instant whatsappConsentAt, String whatsappConsentByName) {
    }

    public record Direction(String medicineName, String dose, String frequency, String duration, String instructions,
                            String english, String marathi, boolean complete) {
    }

    public record Directions(UUID consultationId, String preferredLanguage, List<Direction> items,
                             LocalDate followUpDate, String followUpMarathi) {
    }

    private final JdbcTemplate jdbc;

    public PatientCommunicationController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Language and WhatsApp agreement only: no other patient details, so every staff role may read it. */
    @GetMapping("/api/patients/{id}/communication")
    @Transactional(readOnly = true)
    public Communication communication(@PathVariable UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        List<Communication> rows = jdbc.query("""
                SELECT p.id, p.preferred_language, p.whatsapp_consent, p.whatsapp_consent_at, u.full_name
                FROM patients p LEFT JOIN user_accounts u ON u.id = p.whatsapp_consent_by
                WHERE p.id = ? AND p.hospital_id = ?
                """, (rs, i) -> new Communication(Db.uuid(rs, "id"), rs.getString("preferred_language"),
                rs.getBoolean("whatsapp_consent"), Db.instant(rs, "whatsapp_consent_at"), rs.getString("full_name")), id, h);
        if (rows.isEmpty()) throw new NotFoundException("Patient not found");
        return rows.get(0);
    }

    /** Each medicine's directions in plain English and in Marathi, for the printed prescription. */
    @GetMapping("/api/prescriptions/{consultationId}/directions")
    @PreAuthorize("hasAnyRole('DOCTOR', 'PHARMACIST')")
    @Transactional(readOnly = true)
    public Directions directions(@PathVariable UUID consultationId) {
        UUID h = CurrentUser.get().hospitalId();
        List<Map<String, Object>> head = jdbc.queryForList("""
                SELECT c.follow_up_date, p.preferred_language FROM consultations c
                JOIN patients p ON p.id = c.patient_id AND p.hospital_id = c.hospital_id
                WHERE c.id = ? AND c.hospital_id = ?
                """, consultationId, h);
        if (head.isEmpty()) throw new NotFoundException("Consultation not found");
        List<Direction> items = jdbc.query("""
                SELECT medicine_name, dose, frequency, duration, instructions FROM prescription_items
                WHERE consultation_id = ? AND hospital_id = ? ORDER BY sort_order
                """, (rs, i) -> {
            String name = rs.getString("medicine_name");
            String dose = rs.getString("dose");
            String freq = rs.getString("frequency");
            String dur = rs.getString("duration");
            String ins = rs.getString("instructions");
            MarathiDirections.Line mr = MarathiDirections.line(name, dose, freq, dur, ins);
            return new Direction(name, dose, freq, dur, ins, MarathiDirections.english(dose, freq, dur, ins),
                    mr.text(), mr.complete());
        }, consultationId, h);
        LocalDate follow = WhatsAppService.toDate(head.get(0).get("follow_up_date"));
        return new Directions(consultationId, (String) head.get(0).get("preferred_language"), items, follow,
                follow == null ? null : MarathiDirections.date(follow, "mr"));
    }
}
