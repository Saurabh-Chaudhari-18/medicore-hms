package com.medicore.hms.ward;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.constraints.NotNull;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the ward services share: the admission with its bed and ward, and the hospital's shift times. */
@Component
public class WardSupport {

    public record ShiftSettings(LocalTime morningStart, LocalTime eveningStart, LocalTime nightStart, Shifts.Slot current) {
    }

    public record ShiftSettingsRequest(@NotNull LocalTime morningStart, @NotNull LocalTime eveningStart,
                                       @NotNull LocalTime nightStart) {
    }

    /** An admission with the patient and where the patient is now. */
    public record Admission(UUID id, String status, UUID patientId, String patientName, String uhid, int age, String gender,
                            UUID wardId, String wardName, String wardType, String bedCode, Instant admittedAt,
                            String doctorName, String diagnosis, String allergies) {
        public boolean open() {
            return "ADMITTED".equals(status);
        }

        public boolean inIcu() {
            return "ICU".equals(wardType);
        }
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public WardSupport(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    static final String ADMISSION_SQL = """
            SELECT a.id, a.status, a.patient_id, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth,
                   p.gender, p.allergies, w.id AS ward_id, w.name AS ward_name, w.ward_type, b.code AS bed_code, a.admitted_at,
                   d.full_name AS doctor_name, COALESCE(a.provisional_diagnosis, a.reason) AS diagnosis
            FROM admissions a JOIN patients p ON p.id = a.patient_id JOIN beds b ON b.id = a.bed_id
            JOIN wards w ON w.id = b.ward_id JOIN doctors d ON d.id = a.doctor_id
            """;

    public Admission admission(UUID h, UUID admissionId) {
        List<Map<String, Object>> rows = jdbc.queryForList(ADMISSION_SQL + " WHERE a.id = ? AND a.hospital_id = ?", admissionId, h);
        if (rows.isEmpty()) throw new NotFoundException("Admission not found");
        return admission(rows.get(0));
    }

    static Admission admission(Map<String, Object> r) {
        LocalDate dob = r.get("date_of_birth") instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) r.get("date_of_birth");
        return new Admission((UUID) r.get("id"), (String) r.get("status"), (UUID) r.get("patient_id"), (String) r.get("patient_name"),
                (String) r.get("uhid"), Db.ageOn(dob, IndiaTime.today()), (String) r.get("gender"), (UUID) r.get("ward_id"),
                (String) r.get("ward_name"), (String) r.get("ward_type"), (String) r.get("bed_code"), ts(r.get("admitted_at")),
                (String) r.get("doctor_name"), (String) r.get("diagnosis"), (String) r.get("allergies"));
    }

    public Admission openAdmission(UUID h, UUID admissionId) {
        Admission a = admission(h, admissionId);
        if (!a.open()) throw new BadRequestException("This patient has been discharged");
        return a;
    }

    /** The current inpatients of one ward (or of every ward), in bed order. */
    public List<Admission> inpatients(UUID h, UUID wardId) {
        String sql = ADMISSION_SQL + " WHERE a.hospital_id = ? AND a.status = 'ADMITTED'"
                + (wardId == null ? "" : " AND w.id = ?") + " ORDER BY w.sort_order, b.sort_order, b.code";
        List<Map<String, Object>> rows = wardId == null ? jdbc.queryForList(sql, h) : jdbc.queryForList(sql, h, wardId);
        return rows.stream().map(WardSupport::admission).toList();
    }

    // ------------------------------------------------------------------ shift times

    public Shifts shifts(UUID h) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT morning_start, evening_start, night_start FROM ward_settings WHERE hospital_id = ?", h);
        if (rows.isEmpty()) return Shifts.DEFAULT;
        Map<String, Object> r = rows.get(0);
        return new Shifts(time(r.get("morning_start")), time(r.get("evening_start")), time(r.get("night_start")));
    }

    @Transactional(readOnly = true)
    public ShiftSettings shiftSettings() {
        Shifts s = shifts(CurrentUser.get().hospitalId());
        return new ShiftSettings(s.morning(), s.evening(), s.night(), s.at(Instant.now()));
    }

    @Transactional
    public ShiftSettings saveShiftSettings(ShiftSettingsRequest r) {
        CurrentUser me = CurrentUser.get();
        LocalTime m = r.morningStart().withSecond(0).withNano(0);
        LocalTime e = r.eveningStart().withSecond(0).withNano(0);
        LocalTime n = r.nightStart().withSecond(0).withNano(0);
        if (!m.isBefore(e) || !e.isBefore(n)) {
            throw new BadRequestException("The shifts must start in this order on the same day: morning, then evening, then night. "
                    + "The night shift runs until the next morning.");
        }
        jdbc.update("""
                INSERT INTO ward_settings (hospital_id, morning_start, evening_start, night_start, updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (hospital_id) DO UPDATE SET morning_start = EXCLUDED.morning_start, evening_start = EXCLUDED.evening_start,
                    night_start = EXCLUDED.night_start, updated_by = EXCLUDED.updated_by, updated_at = EXCLUDED.updated_at
                """, me.hospitalId(), m, e, n, me.userId(), Db.ts(Instant.now()));
        audit.record(me.hospitalId(), me.userId(), "WARD_SHIFTS_CHANGED", "HOSPITAL", me.hospitalId(), m + ", " + e + ", " + n);
        return shiftSettings();
    }

    // ------------------------------------------------------------------ small helpers

    static LocalTime time(Object v) {
        if (v instanceof java.sql.Time t) return t.toLocalTime();
        return (LocalTime) v;
    }

    static Instant ts(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Timestamp t) return t.toInstant();
        if (v instanceof java.time.OffsetDateTime o) return o.toInstant();
        return (Instant) v;
    }

    static LocalDate date(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        return (LocalDate) v;
    }

    static Integer integer(Object v) {
        if (v == null) return null;
        return ((Number) v).intValue();
    }

    static BigDecimal decimal(Object v) {
        return (BigDecimal) v;
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
