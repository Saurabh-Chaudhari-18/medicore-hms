package com.medicore.hms.ward;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.ward.WardSupport.Admission;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Diet orders for inpatients. The doctor orders; the newest order applies and older ones stay as the history.
 * The kitchen gets a list per ward with each diet's name in English and Marathi.
 */
@Service
public class DietService {

    public record DietName(String en, String mr) {
    }

    /** The diets, in the order the kitchen list shows them. Marathi as the ward staff and the kitchen say it. */
    public static final Map<String, DietName> DIETS;

    static {
        Map<String, DietName> m = new LinkedHashMap<>();
        m.put("NORMAL", new DietName("Normal diet", "साधा आहार"));
        m.put("SOFT", new DietName("Soft diet", "मऊ आहार"));
        m.put("LIQUID", new DietName("Liquid diet", "पातळ आहार"));
        m.put("CLEAR_LIQUID", new DietName("Clear liquid diet", "पारदर्शक पातळ आहार"));
        m.put("DIABETIC", new DietName("Diabetic diet", "मधुमेही आहार"));
        m.put("LOW_SALT", new DietName("Low salt diet", "कमी मिठाचा आहार"));
        m.put("RENAL", new DietName("Renal (kidney) diet", "किडनीसाठी आहार"));
        m.put("HIGH_PROTEIN", new DietName("High protein diet", "जास्त प्रथिनयुक्त आहार"));
        m.put("NIL_BY_MOUTH", new DietName("Nil by mouth", "तोंडाने काहीही देऊ नये"));
        m.put("OTHER", new DietName("Other", "इतर"));
        DIETS = java.util.Collections.unmodifiableMap(m);
    }

    public record DietRequest(@NotBlank @Pattern(regexp = "NORMAL|SOFT|LIQUID|CLEAR_LIQUID|DIABETIC|LOW_SALT|RENAL|HIGH_PROTEIN|NIL_BY_MOUTH|OTHER",
            message = "Choose a diet from the list") String diet,
                              Instant nbmFrom, @Size(max = 100) String otherDiet, @Size(max = 300) String notes) {
    }

    public record DietView(UUID id, String diet, String nameEn, String nameMr, Instant nbmFrom, String otherDiet, String notes,
                           String orderedByName, Instant orderedAt) {
    }

    public record AdmissionDiet(UUID admissionId, boolean canOrder, DietView current, List<DietView> history) {
    }

    public record KitchenPatient(UUID admissionId, String bedCode, String patientName, String uhid, int age, String gender,
                                 DietView diet) {
    }

    public record KitchenWard(UUID wardId, String wardName, List<KitchenPatient> patients) {
    }

    public record KitchenList(Instant generatedAt, List<KitchenWard> wards, Map<String, Integer> totals,
                              Map<String, DietName> names, int withoutOrder) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final WardSupport support;

    public DietService(JdbcTemplate jdbc, AuditService audit, WardSupport support) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public AdmissionDiet forAdmission(UUID admissionId) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Admission a = support.admission(h, admissionId);
        List<DietView> history = history(h, admissionId);
        return new AdmissionDiet(admissionId, a.open() && me.role() == Role.DOCTOR, history.isEmpty() ? null : history.get(0), history);
    }

    @Transactional
    public AdmissionDiet order(UUID admissionId, DietRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        support.openAdmission(h, admissionId);
        Instant now = Instant.now();
        Instant nbm = null;
        String other = WardSupport.blankToNull(r.otherDiet());
        if (r.diet().equals("NIL_BY_MOUTH")) {
            nbm = r.nbmFrom() == null ? now : r.nbmFrom();
            if (nbm.isBefore(now.minus(Duration.ofHours(24)))) throw new BadRequestException("Nil by mouth cannot start more than a day ago");
            if (nbm.isAfter(now.plus(Duration.ofDays(3)))) throw new BadRequestException("Nil by mouth can start at most three days ahead");
        } else if (r.nbmFrom() != null) {
            throw new BadRequestException("A start time is only for nil by mouth");
        }
        if (r.diet().equals("OTHER") && other == null) throw new BadRequestException("Write which diet, for example \"Semi-solid, no milk\"");
        if (!r.diet().equals("OTHER")) other = null;
        jdbc.update("""
                INSERT INTO diet_orders (id, hospital_id, admission_id, diet, nbm_from, other_diet, notes, ordered_by, ordered_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, r.diet(), Db.ts(nbm), other, WardSupport.blankToNull(r.notes()), me.userId(), Db.ts(now));
        audit.record(h, me.userId(), "DIET_ORDERED", "ADMISSION", admissionId,
                DIETS.get(r.diet()).en() + (other == null ? "" : ": " + other) + (nbm == null ? "" : " from " + nbm));
        return forAdmission(admissionId);
    }

    /** The diet list for the kitchen: one ward, or every ward when wardId is null. */
    @Transactional(readOnly = true)
    public KitchenList kitchen(UUID wardId) {
        UUID h = CurrentUser.get().hospitalId();
        if (wardId != null) {
            Integer n = jdbc.queryForObject("SELECT count(*) FROM wards WHERE id = ? AND hospital_id = ?", Integer.class, wardId, h);
            if (n == null || n == 0) throw new NotFoundException("Ward not found");
        }
        Map<UUID, DietView> current = currentByAdmission(h);
        Map<UUID, KitchenWard> wards = new LinkedHashMap<>();
        Map<String, Integer> totals = new LinkedHashMap<>();
        int without = 0;
        for (Admission a : support.inpatients(h, wardId)) {
            DietView d = current.get(a.id());
            if (d == null) without++;
            else totals.merge(d.diet(), 1, Integer::sum);
            wards.computeIfAbsent(a.wardId(), k -> new KitchenWard(a.wardId(), a.wardName(), new ArrayList<>())).patients()
                    .add(new KitchenPatient(a.id(), a.bedCode(), a.patientName(), a.uhid(), a.age(), a.gender(), d));
        }
        Map<String, Integer> ordered = new LinkedHashMap<>();
        for (String k : DIETS.keySet()) if (totals.containsKey(k)) ordered.put(k, totals.get(k));
        return new KitchenList(Instant.now(), new ArrayList<>(wards.values()), ordered, DIETS, without);
    }

    DietView current(UUID h, UUID admissionId) {
        List<DietView> rows = query(h, "d.admission_id = ?", admissionId, " LIMIT 1");
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<DietView> history(UUID h, UUID admissionId) {
        return query(h, "d.admission_id = ?", admissionId, "");
    }

    private Map<UUID, DietView> currentByAdmission(UUID h) {
        Map<UUID, DietView> out = new LinkedHashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (d.admission_id) d.*, u.full_name FROM diet_orders d
                JOIN admissions a ON a.id = d.admission_id LEFT JOIN user_accounts u ON u.id = d.ordered_by
                WHERE d.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY d.admission_id, d.ordered_at DESC
                """, rs -> {
            out.put(Db.uuid(rs, "admission_id"), view(rs));
        }, h);
        return out;
    }

    private List<DietView> query(UUID h, String where, UUID id, String limit) {
        return jdbc.query("""
                SELECT d.*, u.full_name FROM diet_orders d LEFT JOIN user_accounts u ON u.id = d.ordered_by
                WHERE %s AND d.hospital_id = ? ORDER BY d.ordered_at DESC%s
                """.formatted(where, limit), (rs, i) -> view(rs), id, h);
    }

    private static DietView view(java.sql.ResultSet rs) throws java.sql.SQLException {
        String diet = rs.getString("diet");
        DietName n = DIETS.get(diet);
        return new DietView(Db.uuid(rs, "id"), diet, n.en(), n.mr(), Db.instant(rs, "nbm_from"), rs.getString("other_diet"),
                rs.getString("notes"), rs.getString("full_name"), Db.instant(rs, "ordered_at"));
    }
}
