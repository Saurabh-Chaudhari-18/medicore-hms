package com.medicore.hms.lab;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.ipd.IpdService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Laboratory: the test catalogue, orders from OPD consultations and inpatient rounds, sample collection,
 * result entry with automatic high/low flags, and the finished report.
 */
@Service
public class LabService {

    public record ParameterView(UUID id, String name, String unit, BigDecimal refLow, BigDecimal refHigh,
                                String refText, String refRange) {
    }

    public record TestView(UUID id, String code, String name, String sampleType, BigDecimal price, int turnaroundHours,
                           List<ParameterView> parameters) {
    }

    public record OrderRequest(@NotNull UUID patientId, UUID admissionId,
                               @NotEmpty @Size(max = 20) List<@NotNull UUID> testIds,
                               @Pattern(regexp = "ROUTINE|URGENT") String priority) {
    }

    public record ResultInput(UUID parameterId, @Size(max = 100) String name, @Size(max = 100) String value) {
    }

    public record ItemResultsInput(@NotNull UUID itemId, @Size(max = 500) String remarks,
                                   @Valid @Size(max = 60) List<@NotNull ResultInput> results) {
    }

    public record SaveResultsRequest(@Valid @NotEmpty @Size(max = 50) List<@NotNull ItemResultsInput> items, boolean complete) {
    }

    public record ResultView(UUID parameterId, String name, String value, String unit, String refRange, String flag) {
    }

    public record ItemView(UUID id, UUID testId, String testName, BigDecimal price, String remarks,
                           List<ParameterView> parameters, List<ResultView> results) {
    }

    public record OrderSummary(UUID id, String orderNumber, String status, String priority, UUID patientId,
                               String patientName, String uhid, int age, String gender, String doctorName,
                               String source, String bedCode, Instant orderedAt, Instant collectedAt,
                               Instant completedAt, List<String> tests, int abnormalCount) {
    }

    public record OrderDetail(OrderSummary order, UUID consultationId, UUID admissionId, String collectedByName,
                              String completedByName, List<ItemView> items) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final IpdService ipd;

    public LabService(JdbcTemplate jdbc, CounterService counters, AuditService audit, IpdService ipd) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.ipd = ipd;
    }

    // ------------------------------------------------------------------ catalogue

    @Transactional(readOnly = true)
    public List<TestView> catalogue() {
        UUID h = CurrentUser.get().hospitalId();
        Map<UUID, List<ParameterView>> params = parametersByTest(h);
        return jdbc.query("""
                SELECT id, code, name, sample_type, price, turnaround_hours FROM lab_tests
                WHERE hospital_id = ? AND active ORDER BY sort_order, name
                """, (rs, i) -> {
            UUID id = Db.uuid(rs, "id");
            return new TestView(id, rs.getString("code"), rs.getString("name"), rs.getString("sample_type"),
                    Db.money(rs, "price"), rs.getInt("turnaround_hours"), params.getOrDefault(id, List.of()));
        }, h);
    }

    public Map<UUID, List<ParameterView>> parametersByTest(UUID h) {
        Map<UUID, List<ParameterView>> out = new LinkedHashMap<>();
        jdbc.query("""
                SELECT id, test_id, name, unit, ref_low, ref_high, ref_text FROM lab_test_parameters
                WHERE hospital_id = ? ORDER BY test_id, sort_order
                """, rs -> {
            out.computeIfAbsent(Db.uuid(rs, "test_id"), k -> new ArrayList<>()).add(parameter(rs));
        }, h);
        return out;
    }

    private static ParameterView parameter(java.sql.ResultSet rs) throws java.sql.SQLException {
        BigDecimal low = rs.getBigDecimal("ref_low");
        BigDecimal high = rs.getBigDecimal("ref_high");
        String text = rs.getString("ref_text");
        return new ParameterView(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("unit"), low, high, text,
                refRange(low, high, text));
    }

    static String refRange(BigDecimal low, BigDecimal high, String text) {
        if (text != null) return text;
        if (low != null && high != null) return plain(low) + " – " + plain(high);
        if (high != null) return "Below " + plain(high);
        if (low != null) return "Above " + plain(low);
        return null;
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    // ------------------------------------------------------------------ ordering

    /**
     * Called when a doctor finalizes an OPD consultation with tests in it. Names are matched to the catalogue by
     * code or name; an unknown name still becomes an order line, so nothing the doctor wrote is lost.
     */
    @Transactional
    public void orderFromConsultation(UUID h, UUID consultationId, UUID patientId, UUID doctorId, List<String> testNames,
                                      UUID userId) {
        if (testNames == null || testNames.isEmpty()) {
            return;
        }
        Integer existing = jdbc.queryForObject("SELECT count(*) FROM lab_orders WHERE consultation_id = ?",
                Integer.class, consultationId);
        if (existing != null && existing > 0) {
            return;
        }
        Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
        for (Map<String, Object> t : jdbc.queryForList(
                "SELECT id, code, name, price FROM lab_tests WHERE hospital_id = ? AND active", h)) {
            byKey.put(key((String) t.get("code")), t);
            byKey.put(key((String) t.get("name")), t);
        }
        List<Object[]> items = new ArrayList<>();
        for (String name : testNames) {
            Map<String, Object> t = byKey.get(key(name));
            items.add(t == null ? new Object[]{null, name.trim(), BigDecimal.ZERO}
                    : new Object[]{t.get("id"), t.get("name"), t.get("price")});
        }
        UUID orderId = insertOrder(h, patientId, doctorId, consultationId, null, "ROUTINE", userId, Instant.now(), items);
        audit.record(h, userId, "LAB_ORDERED", "LAB_ORDER", orderId, testNames.size() + " tests from OPD");
    }

    @Transactional
    public OrderDetail order(OrderRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<UUID> doctor = jdbc.queryForList("SELECT id FROM doctors WHERE user_id = ? AND hospital_id = ?",
                UUID.class, me.userId(), h);
        if (doctor.isEmpty()) {
            throw new BadRequestException("No doctor profile is linked to your account");
        }
        Integer patientOk = jdbc.queryForObject("SELECT count(*) FROM patients WHERE id = ? AND hospital_id = ?",
                Integer.class, r.patientId(), h);
        if (patientOk == null || patientOk == 0) {
            throw new NotFoundException("Patient not found");
        }
        if (r.admissionId() != null) {
            Integer open = jdbc.queryForObject("""
                    SELECT count(*) FROM admissions WHERE id = ? AND hospital_id = ? AND patient_id = ? AND status = 'ADMITTED'
                    """, Integer.class, r.admissionId(), h, r.patientId());
            if (open == null || open == 0) {
                throw new BadRequestException("Tests can only be ordered on a current admission");
            }
        }
        List<Object[]> items = new ArrayList<>();
        for (UUID testId : r.testIds()) {
            List<Map<String, Object>> t = jdbc.queryForList(
                    "SELECT id, name, price FROM lab_tests WHERE id = ? AND hospital_id = ? AND active", testId, h);
            if (t.isEmpty()) {
                throw new NotFoundException("Lab test not found");
            }
            items.add(new Object[]{t.get(0).get("id"), t.get(0).get("name"), t.get(0).get("price")});
        }
        UUID orderId = insertOrder(h, r.patientId(), doctor.get(0), null, r.admissionId(),
                r.priority() == null ? "ROUTINE" : r.priority(), me.userId(), Instant.now(), items);
        if (r.admissionId() != null) {
            for (Object[] item : items) {
                ipd.chargeFromModule(h, r.admissionId(), "LAB", "Lab: " + item[1], 1, (BigDecimal) item[2], orderId, me.userId());
            }
        }
        audit.record(h, me.userId(), "LAB_ORDERED", "LAB_ORDER", orderId, items.size() + " tests");
        return detail(orderId);
    }

    /** Inserts an order with its lines and returns its id. Also used by the demo data. */
    public UUID insertOrder(UUID h, UUID patientId, UUID doctorId, UUID consultationId, UUID admissionId, String priority,
                            UUID userId, Instant orderedAt, List<Object[]> items) {
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(orderedAt));
        String number = "LAB/" + fy + "/" + String.format("%06d", counters.next(h, "LAB:" + fy));
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO lab_orders (id, hospital_id, order_number, patient_id, doctor_id, consultation_id, admission_id,
                    priority, ordered_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, patientId, doctorId, consultationId, admissionId, priority, Db.ts(orderedAt));
        int order = 0;
        for (Object[] item : items) {
            jdbc.update("""
                    INSERT INTO lab_order_items (id, hospital_id, order_id, test_id, test_name, price, sort_order)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, item[0], item[1], item[2], order++);
        }
        return id;
    }

    private static String key(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    // ------------------------------------------------------------------ worklist and detail

    @Transactional(readOnly = true)
    public List<OrderSummary> worklist(String status, LocalDate date, UUID patientId, UUID admissionId) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder(ORDER_SQL).append(" WHERE o.hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (patientId != null) {
            sql.append(" AND o.patient_id = ?");
            args.add(patientId);
        } else if (admissionId != null) {
            sql.append(" AND o.admission_id = ?");
            args.add(admissionId);
        } else if (status != null && !status.isBlank()) {
            sql.append(" AND o.status = ?");
            args.add(status);
            if ("COMPLETED".equals(status)) {
                LocalDate day = date == null ? IndiaTime.today() : date;
                sql.append(" AND o.completed_at >= ? AND o.completed_at < ?");
                args.add(Db.ts(IndiaTime.startOf(day)));
                args.add(Db.ts(IndiaTime.startOf(day.plusDays(1))));
            }
        } else {
            LocalDate day = date == null ? IndiaTime.today() : date;
            sql.append(" AND (o.status IN ('ORDERED', 'COLLECTED') OR (o.ordered_at >= ? AND o.ordered_at < ?))");
            args.add(Db.ts(IndiaTime.startOf(day)));
            args.add(Db.ts(IndiaTime.startOf(day.plusDays(1))));
        }
        sql.append(" ORDER BY CASE o.status WHEN 'ORDERED' THEN 0 WHEN 'COLLECTED' THEN 1 ELSE 2 END,")
                .append(" CASE o.priority WHEN 'URGENT' THEN 0 ELSE 1 END, o.ordered_at DESC LIMIT 300");
        List<OrderSummary> raw = jdbc.query(sql.toString(), (rs, i) -> orderSummary(rs), args.toArray());
        return withTests(raw);
    }

    @Transactional(readOnly = true)
    public OrderDetail detail(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        List<OrderSummary> list = jdbc.query(ORDER_SQL + " WHERE o.id = ? AND o.hospital_id = ?",
                (rs, i) -> orderSummary(rs), id, h);
        if (list.isEmpty()) {
            throw new NotFoundException("Lab order not found");
        }
        OrderSummary summary = withTests(list).get(0);
        Map<String, Object> extra = jdbc.queryForMap("""
                SELECT o.consultation_id, o.admission_id, uc.full_name AS collected_by, ud.full_name AS completed_by
                FROM lab_orders o LEFT JOIN user_accounts uc ON uc.id = o.collected_by
                LEFT JOIN user_accounts ud ON ud.id = o.completed_by WHERE o.id = ?
                """, id);
        Map<UUID, List<ParameterView>> params = parametersByTest(h);
        List<ItemView> items = jdbc.query("""
                SELECT id, test_id, test_name, price, remarks FROM lab_order_items
                WHERE order_id = ? AND hospital_id = ? ORDER BY sort_order
                """, (rs, i) -> {
            UUID itemId = Db.uuid(rs, "id");
            UUID testId = Db.uuid(rs, "test_id");
            return new ItemView(itemId, testId, rs.getString("test_name"), Db.money(rs, "price"), rs.getString("remarks"),
                    testId == null ? List.of() : params.getOrDefault(testId, List.of()), results(itemId));
        }, id, h);
        return new OrderDetail(summary, (UUID) extra.get("consultation_id"), (UUID) extra.get("admission_id"),
                (String) extra.get("collected_by"), (String) extra.get("completed_by"), items);
    }

    private List<ResultView> results(UUID itemId) {
        return jdbc.query("""
                SELECT parameter_id, parameter_name, value, unit, ref_range, flag FROM lab_results
                WHERE order_item_id = ? ORDER BY sort_order
                """, (rs, i) -> new ResultView(Db.uuid(rs, "parameter_id"), rs.getString("parameter_name"),
                rs.getString("value"), rs.getString("unit"), rs.getString("ref_range"), rs.getString("flag")), itemId);
    }

    // ------------------------------------------------------------------ lab bench

    @Transactional
    public OrderDetail collect(UUID id) {
        CurrentUser me = CurrentUser.get();
        Map<String, Object> o = lock(me.hospitalId(), id);
        if (!"ORDERED".equals(o.get("status"))) {
            throw new BadRequestException("The sample for this order has already been collected");
        }
        jdbc.update("""
                UPDATE lab_orders SET status = 'COLLECTED', collected_at = ?, collected_by = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(Instant.now()), me.userId(), id, me.hospitalId());
        audit.record(me.hospitalId(), me.userId(), "LAB_SAMPLE_COLLECTED", "LAB_ORDER", id, (String) o.get("order_number"));
        return detail(id);
    }

    @Transactional
    public OrderDetail saveResults(UUID id, SaveResultsRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        // Each test of the order once; checked before the order is locked, so a huge request holds nothing.
        if (r.items().stream().map(ItemResultsInput::itemId).distinct().count() != r.items().size()) {
            throw new BadRequestException("Each test can appear only once in the results");
        }
        Map<String, Object> o = lock(h, id);
        String status = (String) o.get("status");
        if ("COMPLETED".equals(status) || "CANCELLED".equals(status)) {
            throw new BadRequestException("This report is already completed and cannot be changed");
        }
        if ("ORDERED".equals(status)) {
            throw new BadRequestException("Collect the sample before entering results");
        }
        Map<UUID, List<ParameterView>> params = parametersByTest(h);
        for (ItemResultsInput in : r.items()) {
            List<Map<String, Object>> item = jdbc.queryForList(
                    "SELECT id, test_id FROM lab_order_items WHERE id = ? AND order_id = ? AND hospital_id = ?",
                    in.itemId(), id, h);
            if (item.isEmpty()) {
                throw new NotFoundException("Test line not found on this order");
            }
            UUID testId = (UUID) item.get(0).get("test_id");
            Map<UUID, ParameterView> known = new LinkedHashMap<>();
            if (testId != null) {
                for (ParameterView p : params.getOrDefault(testId, List.of())) {
                    known.put(p.id(), p);
                }
            }
            jdbc.update("DELETE FROM lab_results WHERE order_item_id = ? AND hospital_id = ?", in.itemId(), h);
            jdbc.update("UPDATE lab_order_items SET remarks = ? WHERE id = ? AND hospital_id = ?",
                    blankToNull(in.remarks()), in.itemId(), h);
            int order = 0;
            for (ResultInput res : in.results() == null ? List.<ResultInput>of() : in.results()) {
                if (res.value() == null || res.value().isBlank()) {
                    continue;
                }
                ParameterView p = res.parameterId() == null ? null : known.get(res.parameterId());
                String name = p != null ? p.name() : (res.name() == null || res.name().isBlank() ? "Result" : res.name().trim());
                insertResult(h, in.itemId(), p, name, res.value().trim(), order++);
            }
        }
        if (r.complete()) {
            Integer missing = jdbc.queryForObject("""
                    SELECT count(*) FROM lab_order_items i
                    WHERE i.order_id = ? AND NOT EXISTS (SELECT 1 FROM lab_results r WHERE r.order_item_id = i.id)
                    """, Integer.class, id);
            if (missing != null && missing > 0) {
                throw new BadRequestException("Enter at least one result for every test before completing the report");
            }
            jdbc.update("""
                    UPDATE lab_orders SET status = 'COMPLETED', completed_at = ?, completed_by = ?, version = version + 1
                    WHERE id = ? AND hospital_id = ?
                    """, Db.ts(Instant.now()), me.userId(), id, h);
            audit.record(h, me.userId(), "LAB_REPORT_COMPLETED", "LAB_ORDER", id, (String) o.get("order_number"));
        }
        return detail(id);
    }

    /** Stores one value with its flag. Public so the demo data uses exactly the same flagging. */
    public void insertResult(UUID h, UUID itemId, ParameterView p, String name, String value, int sortOrder) {
        jdbc.update("""
                INSERT INTO lab_results (id, hospital_id, order_item_id, parameter_id, parameter_name, value, unit,
                    ref_range, flag, sort_order)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, itemId, p == null ? null : p.id(), name, value, p == null ? null : p.unit(),
                p == null ? null : p.refRange(), flag(p, value), sortOrder);
    }

    /** HIGH or LOW against a numeric range; ABNORMAL when a text result differs from the expected text. */
    static String flag(ParameterView p, String value) {
        if (p == null) return "NORMAL";
        if (p.refLow() != null || p.refHigh() != null) {
            try {
                BigDecimal v = new BigDecimal(value.replace(",", "").trim());
                if (p.refLow() != null && v.compareTo(p.refLow()) < 0) return "LOW";
                if (p.refHigh() != null && v.compareTo(p.refHigh()) > 0) return "HIGH";
                return "NORMAL";
            } catch (NumberFormatException e) {
                return "NORMAL";
            }
        }
        if (p.refText() != null && !p.refText().equalsIgnoreCase(value.trim())) {
            return "ABNORMAL";
        }
        return "NORMAL";
    }

    /** Lab tests from an OPD visit's order, for the cashier's bill. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> billableForAppointment(UUID h, UUID appointmentId) {
        return jdbc.queryForList("""
                SELECT i.test_name, i.price FROM lab_order_items i
                JOIN lab_orders o ON o.id = i.order_id
                JOIN consultations c ON c.id = o.consultation_id
                WHERE c.appointment_id = ? AND o.hospital_id = ? AND i.price > 0 AND o.status <> 'CANCELLED'
                ORDER BY i.sort_order
                """, appointmentId, h);
    }

    // ------------------------------------------------------------------ helpers

    private static final String ORDER_SQL = """
            SELECT o.id, o.order_number, o.status, o.priority, o.patient_id,
                   p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth, p.gender,
                   d.full_name AS doctor_name, o.admission_id, b.code AS bed_code,
                   o.ordered_at, o.collected_at, o.completed_at,
                   (SELECT count(*) FROM lab_results r JOIN lab_order_items i ON i.id = r.order_item_id
                     WHERE i.order_id = o.id AND r.flag <> 'NORMAL') AS abnormal
            FROM lab_orders o
            JOIN patients p ON p.id = o.patient_id
            LEFT JOIN doctors d ON d.id = o.doctor_id
            LEFT JOIN admissions a ON a.id = o.admission_id
            LEFT JOIN beds b ON b.id = a.bed_id
            """;

    private static OrderSummary orderSummary(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new OrderSummary(Db.uuid(rs, "id"), rs.getString("order_number"), rs.getString("status"),
                rs.getString("priority"), Db.uuid(rs, "patient_id"), rs.getString("patient_name"), rs.getString("uhid"),
                Db.ageOn(Db.date(rs, "date_of_birth"), IndiaTime.today()), rs.getString("gender"),
                rs.getString("doctor_name"), Db.uuid(rs, "admission_id") == null ? "OPD" : "IPD", rs.getString("bed_code"),
                Db.instant(rs, "ordered_at"), Db.instant(rs, "collected_at"), Db.instant(rs, "completed_at"),
                List.of(), rs.getInt("abnormal"));
    }

    private List<OrderSummary> withTests(List<OrderSummary> orders) {
        if (orders.isEmpty()) return orders;
        Map<UUID, List<String>> tests = new LinkedHashMap<>();
        String in = String.join(",", java.util.Collections.nCopies(orders.size(), "?"));
        jdbc.query("SELECT order_id, test_name FROM lab_order_items WHERE order_id IN (" + in + ") ORDER BY sort_order",
                rs -> {
                    tests.computeIfAbsent(Db.uuid(rs, "order_id"), k -> new ArrayList<>()).add(rs.getString("test_name"));
                }, orders.stream().map(OrderSummary::id).toArray());
        return orders.stream().map(o -> new OrderSummary(o.id(), o.orderNumber(), o.status(), o.priority(), o.patientId(),
                o.patientName(), o.uhid(), o.age(), o.gender(), o.doctorName(), o.source(), o.bedCode(), o.orderedAt(),
                o.collectedAt(), o.completedAt(), tests.getOrDefault(o.id(), List.of()), o.abnormalCount())).toList();
    }

    private Map<String, Object> lock(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, status, order_number FROM lab_orders WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Lab order not found");
        }
        return rows.get(0);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
