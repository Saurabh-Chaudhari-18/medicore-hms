package com.medicore.hms.store;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.ipd.IpdService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/**
 * OT and ward consumables store (gloves, syringes, cannulas, sutures, catheters, gauze, drapes...), kept apart from
 * the pharmacy's medicines.
 * <p>
 * Stock is held in batches, each in one place: the main store, the theatre's store, or a ward's cupboard. The
 * pharmacist (or admin) receives stock into the main store and sends it on to a ward or the theatre. From any place,
 * items are issued to a patient's admission (billable items go on the IPD bill), to a surgery, or used on the ward.
 * Earliest expiry first; expired stock is never issued. Nurses work only with the stock already on their ward or in
 * the theatre: they issue it to a patient or a surgery, record ward use, and take back unused items.
 */
@Service
public class StoreService {

    public static final int EXPIRY_WARNING_DAYS = 60;
    static final List<String> CATEGORIES = List.of("GLOVES", "SYRINGES", "IV", "SUTURES", "CATHETERS", "DRESSINGS",
            "MASKS_GOWNS", "DRAPES", "OTHER");

    public record ItemRequest(@NotBlank @Size(max = 150) String name,
                              @NotBlank @Pattern(regexp = "GLOVES|SYRINGES|IV|SUTURES|CATHETERS|DRESSINGS|MASKS_GOWNS|DRAPES|OTHER") String category,
                              @NotBlank @Size(max = 20) String unit,
                              @Min(0) @Max(100000) int reorderLevel,
                              boolean billable,
                              @DecimalMin("0") @DecimalMax("99999.99") @Digits(integer = 5, fraction = 2) BigDecimal patientPrice,
                              Boolean active) {
    }

    public record PlaceStock(String location, UUID wardId, String placeName, int quantity) {
    }

    public record BatchView(UUID batchId, String batchNumber, LocalDate expiryDate, BigDecimal unitCost, String supplier,
                            String invoiceNumber, String location, UUID wardId, String placeName, int quantity,
                            boolean expiringSoon, boolean expired) {
    }

    public record ItemView(UUID id, String name, String category, String unit, int reorderLevel, boolean billable,
                           BigDecimal patientPrice, boolean active, int onHand, int mainStore, LocalDate nearestExpiry,
                           boolean low, boolean out, boolean expiringSoon, List<PlaceStock> places) {
    }

    public record ReceiptLine(@NotNull UUID itemId, @NotBlank @Size(max = 40) String batchNumber, LocalDate expiryDate,
                              @Min(1) @Max(100000) int quantity,
                              @NotNull @DecimalMin("0") @DecimalMax("99999.99") @Digits(integer = 5, fraction = 2) BigDecimal unitCost) {
    }

    public record ReceiptRequest(@NotBlank @Size(max = 150) String supplier, @NotBlank @Size(max = 50) String invoiceNumber,
                                 LocalDate invoiceDate,
                                 @Valid @NotEmpty @Size(max = 60) List<@NotNull ReceiptLine> lines) {
    }

    public record ReceiptView(String supplier, String invoiceNumber, int lines, int units, BigDecimal value) {
    }

    public record IssueLine(@NotNull UUID itemId, @Min(1) @Max(10000) int quantity) {
    }

    /** Kind: TO_WARD, TO_OT (stock moves on), PATIENT (an admission), SURGERY, or USE (used on the ward or in theatre). */
    public record IssueRequest(@NotBlank @Pattern(regexp = "TO_WARD|TO_OT|PATIENT|SURGERY|USE") String kind,
                               @NotBlank @Pattern(regexp = "MAIN|OT|WARD") String from, UUID fromWardId, UUID toWardId,
                               UUID admissionId, UUID surgeryId,
                               @Valid @NotEmpty @Size(max = 40) List<@NotNull IssueLine> lines,
                               @Size(max = 300) String note, @NotBlank @Size(max = 64) String idempotencyKey) {
    }

    public record ReturnLine(@NotNull UUID lineId, @Min(1) @Max(10000) int quantity) {
    }

    public record ReturnRequest(@Valid @NotEmpty @Size(max = 40) List<@NotNull ReturnLine> lines,
                                @NotBlank @Size(max = 300) String reason) {
    }

    public record IssueLineView(UUID id, UUID itemId, String itemName, String unit, int quantity, int returnedQuantity,
                                boolean billable, BigDecimal unitPrice, BigDecimal amount, boolean billed, List<String> batches) {
    }

    public record ReturnView(UUID id, UUID lineId, String itemName, int quantity, String reason, BigDecimal creditedAmount,
                             String returnedByName, Instant returnedAt) {
    }

    public record IssueView(UUID id, String issueNumber, String kind, String from, UUID fromWardId, String fromName,
                            UUID toWardId, String toName, UUID admissionId, String admissionNumber, UUID surgeryId,
                            String surgeryNumber, String patientName, String uhid, String note, String issuedByName,
                            Instant issuedAt, BigDecimal billedTotal, List<IssueLineView> lines, List<ReturnView> returns) {
    }

    public record LedgerRow(Instant at, String kind, String particulars, String reference, String batchNumber,
                            String placeName, int quantityIn, int quantityOut, int balance, String byName) {
    }

    public record ItemLedger(UUID itemId, String itemName, String unit, String scope, LocalDate from, LocalDate to,
                             int opening, int totalIn, int totalOut, int closing, List<LedgerRow> rows) {
    }

    public record ItemAlert(UUID itemId, String name, String unit, int onHand, int reorderLevel, boolean out) {
    }

    public record BatchAlert(UUID itemId, String name, String batchNumber, LocalDate expiryDate, String placeName,
                             int quantity, boolean expired) {
    }

    public record Alerts(int lowStock, int outOfStock, int expiringSoon, int expired, List<ItemAlert> lowItems,
                         List<BatchAlert> expiring) {
    }

    public record Ward(UUID id, String name) {
    }

    public record AdmissionPick(UUID id, String admissionNumber, String patientName, String uhid, String bedCode,
                                UUID wardId, String wardName) {
    }

    public record SurgeryPick(UUID id, String surgeryNumber, String procedure, String patientName, String uhid,
                              String status, LocalDate scheduledDate, UUID admissionId, boolean billable) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final IpdService ipd;

    public StoreService(JdbcTemplate jdbc, CounterService counters, AuditService audit, IpdService ipd) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.ipd = ipd;
    }

    // ------------------------------------------------------------------ items and stock

    @Transactional(readOnly = true)
    public List<ItemView> items(boolean includeInactive) {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        Map<UUID, List<PlaceStock>> places = new HashMap<>();
        Map<UUID, LocalDate> nearest = new HashMap<>();
        Map<UUID, Boolean> expiring = new HashMap<>();
        jdbc.query("""
                SELECT s.item_id, s.location, s.ward_id, w.name AS ward_name,
                       sum(s.quantity) FILTER (WHERE b.expiry_date IS NULL OR b.expiry_date > ?) AS usable,
                       min(b.expiry_date) FILTER (WHERE b.expiry_date > ?) AS nearest,
                       bool_or(b.expiry_date <= ?) AS expiring
                FROM store_stock s JOIN store_batches b ON b.id = s.batch_id LEFT JOIN wards w ON w.id = s.ward_id
                WHERE s.hospital_id = ? AND s.quantity > 0
                GROUP BY s.item_id, s.location, s.ward_id, w.name, w.sort_order
                ORDER BY s.item_id, CASE s.location WHEN 'MAIN' THEN 0 WHEN 'OT' THEN 1 ELSE 2 END, w.sort_order, w.name
                """, rs -> {
            UUID item = Db.uuid(rs, "item_id");
            places.computeIfAbsent(item, k -> new ArrayList<>()).add(new PlaceStock(rs.getString("location"),
                    Db.uuid(rs, "ward_id"), placeName(rs.getString("location"), rs.getString("ward_name")), rs.getInt("usable")));
            LocalDate n = Db.date(rs, "nearest");
            if (n != null && (nearest.get(item) == null || n.isBefore(nearest.get(item)))) nearest.put(item, n);
            if (rs.getBoolean("expiring")) expiring.put(item, true);
        }, today, today, today.plusDays(EXPIRY_WARNING_DAYS), h);
        return jdbc.query("SELECT * FROM store_items WHERE hospital_id = ? " + (includeInactive ? "" : "AND active ")
                + "ORDER BY name", (rs, i) -> {
            UUID id = Db.uuid(rs, "id");
            List<PlaceStock> p = places.getOrDefault(id, List.of());
            int onHand = p.stream().mapToInt(PlaceStock::quantity).sum();
            int main = p.stream().filter(x -> "MAIN".equals(x.location())).mapToInt(PlaceStock::quantity).sum();
            int reorder = rs.getInt("reorder_level");
            return new ItemView(id, rs.getString("name"), rs.getString("category"), rs.getString("unit"), reorder,
                    rs.getBoolean("billable"), rs.getBigDecimal("patient_price"), rs.getBoolean("active"), onHand, main,
                    nearest.get(id), onHand > 0 && onHand < reorder, onHand == 0, expiring.getOrDefault(id, false), p);
        }, h);
    }

    @Transactional(readOnly = true)
    public List<BatchView> batches(UUID itemId) {
        UUID h = CurrentUser.get().hospitalId();
        requireItem(h, itemId);
        LocalDate today = IndiaTime.today();
        return jdbc.query("""
                SELECT b.id, b.batch_number, b.expiry_date, b.unit_cost, b.supplier, b.invoice_number, s.location, s.ward_id,
                       w.name AS ward_name, s.quantity
                FROM store_stock s JOIN store_batches b ON b.id = s.batch_id LEFT JOIN wards w ON w.id = s.ward_id
                WHERE s.hospital_id = ? AND s.item_id = ? AND s.quantity > 0
                ORDER BY CASE s.location WHEN 'MAIN' THEN 0 WHEN 'OT' THEN 1 ELSE 2 END, w.name, b.expiry_date NULLS LAST, b.received_at
                """, (rs, i) -> {
            LocalDate expiry = Db.date(rs, "expiry_date");
            return new BatchView(Db.uuid(rs, "id"), rs.getString("batch_number"), expiry, Db.money(rs, "unit_cost"),
                    rs.getString("supplier"), rs.getString("invoice_number"), rs.getString("location"), Db.uuid(rs, "ward_id"),
                    placeName(rs.getString("location"), rs.getString("ward_name")), rs.getInt("quantity"),
                    expiry != null && !expiry.isAfter(today.plusDays(EXPIRY_WARNING_DAYS)), expiry != null && !expiry.isAfter(today));
        }, h, itemId);
    }

    @Transactional
    public ItemView saveItem(UUID id, ItemRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        String name = r.name().trim();
        BigDecimal price = r.patientPrice() == null ? null : r.patientPrice().setScale(2, RoundingMode.HALF_UP);
        if (r.billable() && (price == null || price.signum() <= 0)) {
            throw new BadRequestException("A billable item needs the price charged to the patient");
        }
        Integer clash = jdbc.queryForObject(
                "SELECT count(*) FROM store_items WHERE hospital_id = ? AND lower(name) = lower(?) AND (?::uuid IS NULL OR id <> ?::uuid)",
                Integer.class, h, name, id, id);
        if (clash != null && clash > 0) {
            throw new ConflictException("An item called " + name + " is already in the store list");
        }
        if (id == null) {
            id = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO store_items (id, hospital_id, name, category, unit, reorder_level, billable, patient_price, active, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, h, name, r.category(), r.unit().trim(), r.reorderLevel(), r.billable(), price,
                    r.active() == null || r.active(), Db.ts(Instant.now()));
            audit.record(h, me.userId(), "STORE_ITEM_ADDED", "STORE_ITEM", id, name);
        } else {
            int n = jdbc.update("""
                    UPDATE store_items SET name = ?, category = ?, unit = ?, reorder_level = ?, billable = ?, patient_price = ?,
                        active = ? WHERE id = ? AND hospital_id = ?
                    """, name, r.category(), r.unit().trim(), r.reorderLevel(), r.billable(), price,
                    r.active() == null || r.active(), id, h);
            if (n == 0) throw new NotFoundException("Store item not found");
            audit.record(h, me.userId(), "STORE_ITEM_CHANGED", "STORE_ITEM", id,
                    name + (r.billable() ? ", billable at " + price : ", not billable"));
        }
        UUID saved = id;
        return items(true).stream().filter(i -> i.id().equals(saved)).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ stock in

    @Transactional
    public ReceiptView receive(ReceiptRequest r) {
        CurrentUser me = CurrentUser.get();
        ReceiptView v = receiveAt(me.hospitalId(), me.userId(), Instant.now(), r);
        audit.record(me.hospitalId(), me.userId(), "STORE_STOCK_RECEIVED", "STORE_RECEIPT", null,
                v.supplier() + " invoice " + v.invoiceNumber() + ": " + v.lines() + " lines, " + v.units() + " units, value " + v.value());
        return v;
    }

    /** Takes one supplier invoice into the main store. Also used by the demo data. */
    @Transactional
    public ReceiptView receiveAt(UUID h, UUID userId, Instant at, ReceiptRequest r) {
        LocalDate today = IndiaTime.dateOf(at);
        if (r.invoiceDate() != null && r.invoiceDate().isAfter(today)) {
            throw new BadRequestException("The invoice date cannot be in the future");
        }
        int units = 0;
        BigDecimal value = BigDecimal.ZERO;
        for (ReceiptLine l : r.lines()) {
            Map<String, Object> item = requireItem(h, l.itemId());
            if (l.expiryDate() != null && !l.expiryDate().isAfter(today)) {
                throw new BadRequestException(item.get("name") + ", batch " + l.batchNumber().trim()
                        + " has already expired. Do not take it into stock.");
            }
            UUID batchId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO store_batches (id, hospital_id, item_id, batch_number, expiry_date, quantity_received, unit_cost,
                        supplier, invoice_number, invoice_date, received_by, received_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, batchId, h, l.itemId(), l.batchNumber().trim(), l.expiryDate(), l.quantity(),
                    l.unitCost().setScale(2, RoundingMode.HALF_UP), r.supplier().trim(), r.invoiceNumber().trim(), r.invoiceDate(),
                    userId, Db.ts(at));
            addStock(h, l.itemId(), batchId, "MAIN", null, l.quantity());
            move(h, l.itemId(), batchId, "MAIN", null, l.quantity(), "RECEIPT", null, r.invoiceNumber().trim(),
                    "From " + r.supplier().trim(), userId, at);
            units += l.quantity();
            value = value.add(l.unitCost().multiply(BigDecimal.valueOf(l.quantity())));
        }
        return new ReceiptView(r.supplier().trim(), r.invoiceNumber().trim(), r.lines().size(), units,
                value.setScale(2, RoundingMode.HALF_UP));
    }

    // ------------------------------------------------------------------ issues

    @Transactional
    public IssueView issue(IssueRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID id = issueAt(me.hospitalId(), me.userId(), me.role(), Instant.now(), r);
        return issueView(me.hospitalId(), id);
    }

    /** Checks and writes one issue; returns its id. Also used by the demo data. */
    @Transactional
    public UUID issueAt(UUID h, UUID userId, Role role, Instant at, IssueRequest r) {
        List<UUID> existing = jdbc.queryForList("SELECT id FROM store_issues WHERE hospital_id = ? AND idempotency_key = ?",
                UUID.class, h, r.idempotencyKey());
        if (!existing.isEmpty()) {
            assertSameIssue(h, existing.get(0), r);
            return existing.get(0);
        }
        String kind = r.kind();
        String from = r.from();
        boolean storeStaff = role == Role.PHARMACIST || role == Role.ADMIN;
        if (!storeStaff) {
            if ("MAIN".equals(from)) {
                throw new BadRequestException("Only the store (pharmacist or admin) issues from the main store. Issue from your ward's or the theatre's stock.");
            }
            if ("TO_WARD".equals(kind) || "TO_OT".equals(kind)) {
                throw new BadRequestException("Only the store (pharmacist or admin) sends stock to a ward or the theatre");
            }
        }
        UUID fromWard = "WARD".equals(from) ? r.fromWardId() : null;
        if ("WARD".equals(from)) {
            if (fromWard == null) throw new BadRequestException("Choose the ward the items are taken from");
            requireWard(h, fromWard);
        }
        UUID toWard = null;
        UUID admissionId = null;
        UUID surgeryId = null;
        UUID patientId = null;
        String chargeTo = null;
        switch (kind) {
            case "TO_WARD" -> {
                if (!"MAIN".equals(from)) throw new BadRequestException("Stock is sent to a ward from the main store");
                if (r.toWardId() == null) throw new BadRequestException("Choose the ward receiving the items");
                requireWard(h, r.toWardId());
                toWard = r.toWardId();
            }
            case "TO_OT" -> {
                if (!"MAIN".equals(from)) throw new BadRequestException("Stock is sent to the theatre from the main store");
            }
            case "PATIENT" -> {
                if (r.admissionId() == null) throw new BadRequestException("Choose the patient's admission");
                List<Map<String, Object>> a = jdbc.queryForList(
                        "SELECT patient_id, status FROM admissions WHERE id = ? AND hospital_id = ? FOR UPDATE", r.admissionId(), h);
                if (a.isEmpty()) throw new NotFoundException("Admission not found");
                if (!"ADMITTED".equals(a.get(0).get("status"))) {
                    throw new BadRequestException("This patient has already been discharged. Items can only be issued to a current admission.");
                }
                admissionId = r.admissionId();
                patientId = (UUID) a.get(0).get("patient_id");
                chargeTo = "ADMITTED";
            }
            case "SURGERY" -> {
                if ("WARD".equals(from)) throw new BadRequestException("Items for a surgery come from the theatre's stock or the main store");
                if (r.surgeryId() == null) throw new BadRequestException("Choose the surgery");
                List<Map<String, Object>> s = jdbc.queryForList(
                        "SELECT patient_id, admission_id, status FROM surgeries WHERE id = ? AND hospital_id = ?", r.surgeryId(), h);
                if (s.isEmpty()) throw new NotFoundException("Surgery not found");
                if ("CANCELLED".equals(s.get(0).get("status"))) throw new BadRequestException("This surgery was cancelled");
                surgeryId = r.surgeryId();
                patientId = (UUID) s.get(0).get("patient_id");
                admissionId = (UUID) s.get(0).get("admission_id");
                if (admissionId != null) {
                    List<String> st = jdbc.queryForList("SELECT status FROM admissions WHERE id = ? AND hospital_id = ? FOR UPDATE",
                            String.class, admissionId, h);
                    chargeTo = st.isEmpty() ? null : st.get(0);
                }
            }
            case "USE" -> {
                if ("MAIN".equals(from)) throw new BadRequestException("Ward use is recorded against a ward's or the theatre's stock");
            }
            default -> throw new BadRequestException("Unknown kind of issue");
        }

        Map<UUID, Integer> wanted = new TreeMap<>();
        for (IssueLine l : r.lines()) {
            wanted.merge(l.itemId(), l.quantity(), Integer::sum);
        }
        for (Map.Entry<UUID, Integer> w : wanted.entrySet()) {
            if (w.getValue() > 10000) throw new BadRequestException("At most 10,000 of one item in one issue");
        }
        // Lock every stock row of these items, item by item in a fixed order, so issues, transfers and returns of the
        // same items wait for each other instead of deadlocking.
        for (UUID itemId : wanted.keySet()) {
            requireItem(h, itemId);
            jdbc.queryForList("SELECT id FROM store_stock WHERE hospital_id = ? AND item_id = ? ORDER BY id FOR UPDATE",
                    UUID.class, h, itemId);
        }
        LocalDate today = IndiaTime.dateOf(at);
        String fy = IndiaTime.financialYear(today);
        String number = "ST/" + fy + "/" + String.format("%06d", counters.next(h, "ST:" + fy));
        UUID issueId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO store_issues (id, hospital_id, issue_number, kind, from_location, from_ward_id, to_ward_id, admission_id,
                    surgery_id, patient_id, note, idempotency_key, issued_by, issued_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, issueId, h, number, kind, from, fromWard, toWard, admissionId, surgeryId, patientId,
                r.note() == null || r.note().isBlank() ? null : r.note().trim(), r.idempotencyKey(), userId, Db.ts(at));
        String placeFrom = placeName(h, from, fromWard);
        String toLocation = "TO_WARD".equals(kind) ? "WARD" : "TO_OT".equals(kind) ? "OT" : null;
        String particulars = particulars(h, kind, toWard, admissionId, surgeryId);
        boolean bill = "ADMITTED".equals(chargeTo);
        for (Map.Entry<UUID, Integer> w : wanted.entrySet()) {
            Map<String, Object> item = requireItem(h, w.getKey());
            String name = (String) item.get("name");
            boolean billable = (Boolean) item.get("billable") && ("PATIENT".equals(kind) || "SURGERY".equals(kind));
            BigDecimal price = billable ? ((BigDecimal) item.get("patient_price")).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            List<Map<String, Object>> stock = jdbc.queryForList("""
                    SELECT s.id, s.batch_id, s.quantity FROM store_stock s JOIN store_batches b ON b.id = s.batch_id
                    WHERE s.hospital_id = ? AND s.item_id = ? AND s.location = ? AND s.ward_id IS NOT DISTINCT FROM ?
                      AND s.quantity > 0 AND (b.expiry_date IS NULL OR b.expiry_date > ?)
                    ORDER BY b.expiry_date NULLS LAST, b.received_at, b.id
                    """, h, w.getKey(), from, fromWard, today);
            int available = stock.stream().mapToInt(s -> ((Number) s.get("quantity")).intValue()).sum();
            if (available < w.getValue()) {
                throw new ConflictException("Only " + available + " " + item.get("unit") + " of " + name + " in " + placeFrom
                        + " (" + w.getValue() + " needed)");
            }
            UUID lineId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO store_issue_lines (id, hospital_id, issue_id, item_id, item_name, unit, quantity, billable, unit_price, billed)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, lineId, h, issueId, w.getKey(), name, item.get("unit"), w.getValue(), billable, price, billable && bill);
            int still = w.getValue();
            for (Map<String, Object> s : stock) {
                if (still == 0) break;
                int take = Math.min(still, ((Number) s.get("quantity")).intValue());
                UUID batchId = (UUID) s.get("batch_id");
                jdbc.update("UPDATE store_stock SET quantity = quantity - ? WHERE id = ?", take, s.get("id"));
                jdbc.update("INSERT INTO store_issue_batches (id, hospital_id, line_id, batch_id, quantity) VALUES (?, ?, ?, ?, ?)",
                        UUID.randomUUID(), h, lineId, batchId, take);
                if (toLocation != null) {
                    move(h, w.getKey(), batchId, from, fromWard, -take, "TRANSFER_OUT", issueId, number, particulars, userId, at);
                    addStock(h, w.getKey(), batchId, toLocation, toWard, take);
                    move(h, w.getKey(), batchId, toLocation, toWard, take, "TRANSFER_IN", issueId, number,
                            "From " + placeFrom, userId, at);
                } else {
                    move(h, w.getKey(), batchId, from, fromWard, -take, "ISSUE", issueId, number, particulars, userId, at);
                }
                still -= take;
            }
            if (billable && bill) {
                ipd.insertCharge(h, admissionId, "CONSUMABLES", name, w.getValue(), price, lineId, userId, at);
            }
        }
        return issueId;
    }

    /** A retried issue must be the same issue. */
    private void assertSameIssue(UUID h, UUID issueId, IssueRequest r) {
        Map<String, Object> s = jdbc.queryForMap("""
                SELECT kind, from_location, from_ward_id, to_ward_id, admission_id, surgery_id FROM store_issues
                WHERE id = ? AND hospital_id = ?
                """, issueId, h);
        Map<UUID, Integer> issued = new HashMap<>();
        jdbc.query("SELECT item_id, quantity FROM store_issue_lines WHERE issue_id = ? AND hospital_id = ?",
                rs -> { issued.merge(Db.uuid(rs, "item_id"), rs.getInt("quantity"), Integer::sum); }, issueId, h);
        Map<UUID, Integer> asked = new HashMap<>();
        for (IssueLine l : r.lines()) asked.merge(l.itemId(), l.quantity(), Integer::sum);
        boolean same = r.kind().equals(s.get("kind")) && r.from().equals(s.get("from_location"))
                && Objects.equals(s.get("from_ward_id"), "WARD".equals(r.from()) ? r.fromWardId() : null)
                && Objects.equals(s.get("to_ward_id"), "TO_WARD".equals(r.kind()) ? r.toWardId() : null)
                && ("SURGERY".equals(r.kind()) || Objects.equals(s.get("admission_id"), "PATIENT".equals(r.kind()) ? r.admissionId() : null))
                && Objects.equals(s.get("surgery_id"), "SURGERY".equals(r.kind()) ? r.surgeryId() : null)
                && issued.equals(asked);
        if (!same) {
            throw new ConflictException("This issue request was already used for a different issue. Reload and enter the issue again.");
        }
    }

    // ------------------------------------------------------------------ returns

    /**
     * Unused items come back: from a patient, a surgery or ward use they go back to the place they were issued from;
     * from a ward or the theatre's stock they go back to the main store. A billed item is taken off the patient's
     * bill, which is possible only while the patient is still admitted.
     */
    @Transactional
    public IssueView returnItems(UUID issueId, ReturnRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM store_issues WHERE id = ? AND hospital_id = ? FOR UPDATE",
                issueId, h);
        if (rows.isEmpty()) throw new NotFoundException("Issue not found");
        Map<String, Object> issue = rows.get(0);
        String kind = (String) issue.get("kind");
        String from = (String) issue.get("from_location");
        UUID fromWard = (UUID) issue.get("from_ward_id");
        boolean storeStaff = me.role() == Role.PHARMACIST || me.role() == Role.ADMIN;
        if (!storeStaff && ("MAIN".equals(from) || "TO_WARD".equals(kind) || "TO_OT".equals(kind))) {
            throw new BadRequestException("Only the store (pharmacist or admin) takes back items issued from the main store");
        }
        boolean transfer = "TO_WARD".equals(kind) || "TO_OT".equals(kind);
        String heldAt = transfer ? ("TO_WARD".equals(kind) ? "WARD" : "OT") : from;
        UUID heldWard = transfer ? (UUID) issue.get("to_ward_id") : fromWard;
        String backTo = transfer ? "MAIN" : from;
        UUID backWard = transfer ? null : fromWard;
        UUID admissionId = (UUID) issue.get("admission_id");
        Instant now = Instant.now();
        String reason = r.reason().trim();
        String number = (String) issue.get("issue_number");

        Map<UUID, Integer> asked = new LinkedHashMap<>();
        for (ReturnLine l : r.lines()) asked.merge(l.lineId(), l.quantity(), Integer::sum);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map.Entry<UUID, Integer> a : asked.entrySet()) {
            List<Map<String, Object>> line = jdbc.queryForList(
                    "SELECT * FROM store_issue_lines WHERE id = ? AND issue_id = ? AND hospital_id = ? FOR UPDATE", a.getKey(), issueId, h);
            if (line.isEmpty()) throw new NotFoundException("That item is not on this issue");
            lines.add(line.get(0));
        }
        lines.sort((x, y) -> ((UUID) x.get("item_id")).compareTo((UUID) y.get("item_id")));
        boolean anyBilled = lines.stream().anyMatch(l -> (Boolean) l.get("billed"));
        if (anyBilled) {
            List<String> st = jdbc.queryForList("SELECT status FROM admissions WHERE id = ? AND hospital_id = ? FOR UPDATE",
                    String.class, admissionId, h);
            if (st.isEmpty() || !"ADMITTED".equals(st.get(0))) {
                throw new BadRequestException("The patient has been discharged, so the bill can no longer be changed. Billed items cannot be returned now.");
            }
        }
        for (Map<String, Object> l : lines) {
            jdbc.queryForList("SELECT id FROM store_stock WHERE hospital_id = ? AND item_id = ? ORDER BY id FOR UPDATE",
                    UUID.class, h, l.get("item_id"));
        }
        BigDecimal credited = BigDecimal.ZERO;
        for (Map<String, Object> l : lines) {
            UUID lineId = (UUID) l.get("id");
            UUID itemId = (UUID) l.get("item_id");
            int qty = asked.get(lineId);
            int left = ((Number) l.get("quantity")).intValue() - ((Number) l.get("returned_quantity")).intValue();
            if (qty > left) {
                throw new BadRequestException("Only " + left + " " + l.get("unit") + " of " + l.get("item_name")
                        + " can still be returned on this issue");
            }
            int still = qty;
            for (Map<String, Object> b : jdbc.queryForList("""
                    SELECT ib.id, ib.batch_id, ib.quantity - ib.returned_quantity AS open FROM store_issue_batches ib
                    JOIN store_batches sb ON sb.id = ib.batch_id
                    WHERE ib.line_id = ? AND ib.hospital_id = ? AND ib.quantity > ib.returned_quantity
                    ORDER BY sb.expiry_date DESC NULLS FIRST, ib.id
                    """, lineId, h)) {
                if (still == 0) break;
                UUID batchId = (UUID) b.get("batch_id");
                int take = Math.min(still, ((Number) b.get("open")).intValue());
                if (transfer) {
                    Integer there = jdbc.queryForObject("""
                            SELECT COALESCE(sum(quantity), 0) FROM store_stock WHERE hospital_id = ? AND batch_id = ? AND location = ?
                              AND ward_id IS NOT DISTINCT FROM ?
                            """, Integer.class, h, batchId, heldAt, heldWard);
                    take = Math.min(take, there == null ? 0 : there);
                    if (take == 0) continue;
                    jdbc.update("UPDATE store_stock SET quantity = quantity - ? WHERE hospital_id = ? AND batch_id = ? AND location = ? AND ward_id IS NOT DISTINCT FROM ?",
                            take, h, batchId, heldAt, heldWard);
                    move(h, itemId, batchId, heldAt, heldWard, -take, "TRANSFER_OUT", issueId, number,
                            "Returned to the main store: " + reason, me.userId(), now);
                }
                addStock(h, itemId, batchId, backTo, backWard, take);
                // Stock coming back from a ward or the theatre to the main store is a transfer; from a patient it is a return.
                move(h, itemId, batchId, backTo, backWard, take, transfer ? "TRANSFER_IN" : "RETURN", issueId, number,
                        (transfer ? "Returned from " + placeName(h, heldAt, heldWard) + ": " : "Returned: ") + reason, me.userId(), now);
                jdbc.update("UPDATE store_issue_batches SET returned_quantity = returned_quantity + ? WHERE id = ?", take, b.get("id"));
                still -= take;
            }
            if (still > 0) {
                throw new ConflictException("Only " + (qty - still) + " " + l.get("unit") + " of " + l.get("item_name")
                        + " from this issue are still in " + placeName(h, heldAt, heldWard) + ". Check the count before returning.");
            }
            jdbc.update("UPDATE store_issue_lines SET returned_quantity = returned_quantity + ? WHERE id = ?", qty, lineId);
            BigDecimal credit = BigDecimal.ZERO;
            if ((Boolean) l.get("billed")) {
                BigDecimal price = (BigDecimal) l.get("unit_price");
                credit = price.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
                int keep = left - qty;
                if (keep == 0) {
                    jdbc.update("DELETE FROM ipd_charges WHERE hospital_id = ? AND admission_id = ? AND category = 'CONSUMABLES' AND source_id = ?",
                            h, admissionId, lineId);
                } else {
                    jdbc.update("""
                            UPDATE ipd_charges SET quantity = ?, amount = unit_price * ?
                            WHERE hospital_id = ? AND admission_id = ? AND category = 'CONSUMABLES' AND source_id = ?
                            """, keep, keep, h, admissionId, lineId);
                }
                credited = credited.add(credit);
            }
            jdbc.update("""
                    INSERT INTO store_returns (id, hospital_id, issue_id, line_id, quantity, reason, credited_amount, returned_by, returned_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, issueId, lineId, qty, reason, credit, me.userId(), Db.ts(now));
        }
        audit.record(h, me.userId(), "STORE_ITEMS_RETURNED", admissionId != null && credited.signum() > 0 ? "ADMISSION" : "STORE_ISSUE",
                admissionId != null && credited.signum() > 0 ? admissionId : issueId,
                number + ": " + asked.values().stream().mapToInt(Integer::intValue).sum() + " returned"
                        + (credited.signum() > 0 ? ", " + credited + " taken off the bill" : "") + " (" + reason + ")");
        return issueView(h, issueId);
    }

    // ------------------------------------------------------------------ reading issues

    @Transactional(readOnly = true)
    public List<IssueView> issues(LocalDate date, UUID admissionId, UUID surgeryId) {
        UUID h = CurrentUser.get().hospitalId();
        List<UUID> ids;
        if (admissionId != null) {
            ids = jdbc.queryForList("SELECT id FROM store_issues WHERE hospital_id = ? AND admission_id = ? ORDER BY issued_at DESC",
                    UUID.class, h, admissionId);
        } else if (surgeryId != null) {
            ids = jdbc.queryForList("SELECT id FROM store_issues WHERE hospital_id = ? AND surgery_id = ? ORDER BY issued_at DESC",
                    UUID.class, h, surgeryId);
        } else {
            LocalDate day = date == null ? IndiaTime.today() : date;
            ids = jdbc.queryForList("""
                    SELECT id FROM store_issues WHERE hospital_id = ? AND issued_at >= ? AND issued_at < ? ORDER BY issued_at DESC LIMIT 300
                    """, UUID.class, h, Db.ts(IndiaTime.startOf(day)), Db.ts(IndiaTime.startOf(day.plusDays(1))));
        }
        List<IssueView> out = new ArrayList<>();
        for (UUID id : ids) out.add(issueView(h, id));
        return out;
    }

    @Transactional(readOnly = true)
    public IssueView issue(UUID id) {
        return issueView(CurrentUser.get().hospitalId(), id);
    }

    private IssueView issueView(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT i.*, fw.name AS from_ward_name, tw.name AS to_ward_name, a.admission_number, s.surgery_number,
                       p.first_name || ' ' || p.last_name AS patient_name, p.uhid, u.full_name AS issued_by_name
                FROM store_issues i
                LEFT JOIN wards fw ON fw.id = i.from_ward_id LEFT JOIN wards tw ON tw.id = i.to_ward_id
                LEFT JOIN admissions a ON a.id = i.admission_id LEFT JOIN surgeries s ON s.id = i.surgery_id
                LEFT JOIN patients p ON p.id = i.patient_id LEFT JOIN user_accounts u ON u.id = i.issued_by
                WHERE i.id = ? AND i.hospital_id = ?
                """, id, h);
        if (rows.isEmpty()) throw new NotFoundException("Issue not found");
        Map<String, Object> i = rows.get(0);
        Map<UUID, List<String>> batches = new HashMap<>();
        jdbc.query("""
                SELECT ib.line_id, b.batch_number, b.expiry_date, ib.quantity FROM store_issue_batches ib
                JOIN store_batches b ON b.id = ib.batch_id JOIN store_issue_lines l ON l.id = ib.line_id
                WHERE l.issue_id = ? AND ib.hospital_id = ? ORDER BY b.expiry_date NULLS LAST
                """, rs -> {
            LocalDate e = Db.date(rs, "expiry_date");
            batches.computeIfAbsent(Db.uuid(rs, "line_id"), k -> new ArrayList<>()).add(rs.getString("batch_number") + " x"
                    + rs.getInt("quantity") + (e == null ? "" : " (exp " + e.getMonthValue() + "/" + e.getYear() + ")"));
        }, id, h);
        List<IssueLineView> lines = jdbc.query("""
                SELECT * FROM store_issue_lines WHERE issue_id = ? AND hospital_id = ? ORDER BY item_name
                """, (rs, n) -> {
            int net = rs.getInt("quantity") - rs.getInt("returned_quantity");
            BigDecimal price = Db.money(rs, "unit_price");
            return new IssueLineView(Db.uuid(rs, "id"), Db.uuid(rs, "item_id"), rs.getString("item_name"), rs.getString("unit"),
                    rs.getInt("quantity"), rs.getInt("returned_quantity"), rs.getBoolean("billable"), price,
                    price.multiply(BigDecimal.valueOf(net)).setScale(2, RoundingMode.HALF_UP), rs.getBoolean("billed"),
                    batches.getOrDefault(Db.uuid(rs, "id"), List.of()));
        }, id, h);
        List<ReturnView> returns = jdbc.query("""
                SELECT r.id, r.line_id, l.item_name, r.quantity, r.reason, r.credited_amount, u.full_name, r.returned_at
                FROM store_returns r JOIN store_issue_lines l ON l.id = r.line_id LEFT JOIN user_accounts u ON u.id = r.returned_by
                WHERE r.issue_id = ? AND r.hospital_id = ? ORDER BY r.returned_at
                """, (rs, n) -> new ReturnView(Db.uuid(rs, "id"), Db.uuid(rs, "line_id"), rs.getString("item_name"),
                rs.getInt("quantity"), rs.getString("reason"), Db.money(rs, "credited_amount"), rs.getString("full_name"),
                Db.instant(rs, "returned_at")), id, h);
        BigDecimal billed = lines.stream().filter(IssueLineView::billed).map(IssueLineView::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        String from = (String) i.get("from_location");
        String kind = (String) i.get("kind");
        String toName = switch (kind) {
            case "TO_WARD" -> (String) i.get("to_ward_name");
            case "TO_OT" -> "Operation theatre store";
            case "USE" -> "Used in " + placeName(from, (String) i.get("from_ward_name"));
            default -> (String) i.get("patient_name");
        };
        return new IssueView(id, (String) i.get("issue_number"), kind, from, (UUID) i.get("from_ward_id"),
                placeName(from, (String) i.get("from_ward_name")), (UUID) i.get("to_ward_id"), toName,
                (UUID) i.get("admission_id"), (String) i.get("admission_number"), (UUID) i.get("surgery_id"),
                (String) i.get("surgery_number"), (String) i.get("patient_name"), (String) i.get("uhid"), (String) i.get("note"),
                (String) i.get("issued_by_name"), ((java.sql.Timestamp) i.get("issued_at")).toInstant(),
                billed.setScale(2, RoundingMode.HALF_UP), lines, returns);
    }

    // ------------------------------------------------------------------ ledger and alerts

    /**
     * Every movement of one item in a date range with a running balance, for the whole hospital (scope ALL), the main
     * store, the theatre, or one ward.
     */
    @Transactional(readOnly = true)
    public ItemLedger ledger(UUID itemId, String scope, UUID wardId, LocalDate from, LocalDate to) {
        UUID h = CurrentUser.get().hospitalId();
        Map<String, Object> item = requireItem(h, itemId);
        LocalDate end = to == null ? IndiaTime.today() : to;
        LocalDate start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) throw new BadRequestException("The start date is after the end date");
        if (start.plusDays(400).isBefore(end)) throw new BadRequestException("Choose at most about a year at a time");
        String where = " WHERE m.hospital_id = ? AND m.item_id = ?";
        List<Object> args = new ArrayList<>(List.of(h, itemId));
        String s = scope == null || scope.isBlank() ? "ALL" : scope;
        String label;
        switch (s) {
            case "ALL" -> {
                // Moves between the hospital's own places do not change its stock, so they are left out here.
                where += " AND m.kind NOT IN ('TRANSFER_OUT', 'TRANSFER_IN')";
                label = "Whole hospital";
            }
            case "MAIN", "OT" -> {
                where += " AND m.location = ?";
                args.add(s);
                label = placeName(s, null);
            }
            case "WARD" -> {
                if (wardId == null) throw new BadRequestException("Choose the ward");
                String name = requireWard(h, wardId);
                where += " AND m.location = 'WARD' AND m.ward_id = ?";
                args.add(wardId);
                label = name;
            }
            default -> throw new BadRequestException("Scope must be ALL, MAIN, OT or WARD");
        }
        List<Object> before = new ArrayList<>(args);
        before.add(Db.ts(IndiaTime.startOf(start)));
        Integer opening = jdbc.queryForObject("SELECT COALESCE(sum(m.change), 0) FROM store_movements m" + where
                + " AND m.created_at < ?", Integer.class, before.toArray());
        List<Object> within = new ArrayList<>(args);
        within.add(Db.ts(IndiaTime.startOf(start)));
        within.add(Db.ts(IndiaTime.startOf(end.plusDays(1))));
        int[] balance = {opening == null ? 0 : opening};
        int[] totals = {0, 0};
        List<LedgerRow> rows = jdbc.query("""
                SELECT m.created_at, m.kind, m.note, m.reference_number, m.change, m.location, w.name AS ward_name,
                       b.batch_number, u.full_name
                FROM store_movements m JOIN store_batches b ON b.id = m.batch_id
                LEFT JOIN wards w ON w.id = m.ward_id LEFT JOIN user_accounts u ON u.id = m.created_by
                """ + where + " AND m.created_at >= ? AND m.created_at < ? ORDER BY m.created_at, m.change DESC, m.id",
                (rs, i) -> {
                    int change = rs.getInt("change");
                    balance[0] += change;
                    if (change > 0) totals[0] += change; else totals[1] -= change;
                    return new LedgerRow(Db.instant(rs, "created_at"), rs.getString("kind"), rs.getString("note"),
                            rs.getString("reference_number"), rs.getString("batch_number"),
                            placeName(rs.getString("location"), rs.getString("ward_name")), Math.max(change, 0),
                            Math.max(-change, 0), balance[0], rs.getString("full_name"));
                }, within.toArray());
        return new ItemLedger(itemId, (String) item.get("name"), (String) item.get("unit"), label, start, end,
                opening == null ? 0 : opening, totals[0], totals[1], balance[0], rows);
    }

    @Transactional(readOnly = true)
    public Alerts alerts() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        List<ItemView> items = items(false);
        List<ItemAlert> low = items.stream().filter(i -> i.low() || (i.out() && i.reorderLevel() > 0))
                .sorted((a, b) -> Integer.compare(a.onHand() * 1000 / Math.max(1, a.reorderLevel()), b.onHand() * 1000 / Math.max(1, b.reorderLevel())))
                .map(i -> new ItemAlert(i.id(), i.name(), i.unit(), i.onHand(), i.reorderLevel(), i.out())).toList();
        List<BatchAlert> expiring = jdbc.query("""
                SELECT i.id, i.name, b.batch_number, b.expiry_date, s.location, w.name AS ward_name, s.quantity
                FROM store_stock s JOIN store_batches b ON b.id = s.batch_id JOIN store_items i ON i.id = s.item_id
                LEFT JOIN wards w ON w.id = s.ward_id
                WHERE s.hospital_id = ? AND s.quantity > 0 AND b.expiry_date IS NOT NULL AND b.expiry_date <= ? AND i.active
                ORDER BY b.expiry_date, i.name
                """, (rs, n) -> new BatchAlert(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("batch_number"),
                Db.date(rs, "expiry_date"), placeName(rs.getString("location"), rs.getString("ward_name")), rs.getInt("quantity"),
                !Db.date(rs, "expiry_date").isAfter(today)), h, today.plusDays(EXPIRY_WARNING_DAYS));
        return new Alerts((int) low.stream().filter(a -> !a.out()).count(), (int) low.stream().filter(ItemAlert::out).count(),
                (int) expiring.stream().filter(e -> !e.expired()).count(), (int) expiring.stream().filter(BatchAlert::expired).count(),
                low.stream().limit(12).toList(), expiring.stream().limit(12).toList());
    }

    // ------------------------------------------------------------------ look-ups for the issue form

    @Transactional(readOnly = true)
    public List<Ward> wards() {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("SELECT id, name FROM wards WHERE hospital_id = ? ORDER BY sort_order, name",
                (rs, i) -> new Ward(Db.uuid(rs, "id"), rs.getString("name")), h);
    }

    @Transactional(readOnly = true)
    public List<AdmissionPick> admissions() {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("""
                SELECT a.id, a.admission_number, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, b.code, w.id AS ward_id, w.name
                FROM admissions a JOIN patients p ON p.id = a.patient_id JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY w.sort_order, b.sort_order, b.code
                """, (rs, i) -> new AdmissionPick(Db.uuid(rs, "id"), rs.getString("admission_number"), rs.getString("patient_name"),
                rs.getString("uhid"), rs.getString("code"), Db.uuid(rs, "ward_id"), rs.getString("name")), h);
    }

    /** Surgeries from three days back to two days ahead that are not cancelled. */
    @Transactional(readOnly = true)
    public List<SurgeryPick> surgeries() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        return jdbc.query("""
                SELECT s.id, s.surgery_number, s.planned_procedure, p.first_name || ' ' || p.last_name AS patient_name, p.uhid,
                       s.status, s.scheduled_date, s.admission_id, (a.status = 'ADMITTED') AS open_admission
                FROM surgeries s JOIN patients p ON p.id = s.patient_id LEFT JOIN admissions a ON a.id = s.admission_id
                WHERE s.hospital_id = ? AND s.status <> 'CANCELLED' AND s.scheduled_date BETWEEN ? AND ?
                ORDER BY s.scheduled_date DESC, s.start_time
                """, (rs, i) -> new SurgeryPick(Db.uuid(rs, "id"), rs.getString("surgery_number"), rs.getString("planned_procedure"),
                rs.getString("patient_name"), rs.getString("uhid"), rs.getString("status"), Db.date(rs, "scheduled_date"),
                Db.uuid(rs, "admission_id"), rs.getBoolean("open_admission")), h, today.minusDays(3), today.plusDays(2));
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> requireItem(UUID h, UUID itemId) {
        List<Map<String, Object>> item = jdbc.queryForList(
                "SELECT id, name, unit, billable, patient_price, active FROM store_items WHERE id = ? AND hospital_id = ?", itemId, h);
        if (item.isEmpty()) throw new NotFoundException("Store item not found");
        return item.get(0);
    }

    private String requireWard(UUID h, UUID wardId) {
        List<String> name = jdbc.queryForList("SELECT name FROM wards WHERE id = ? AND hospital_id = ?", String.class, wardId, h);
        if (name.isEmpty()) throw new NotFoundException("Ward not found");
        return name.get(0);
    }

    private void addStock(UUID h, UUID itemId, UUID batchId, String location, UUID wardId, int quantity) {
        jdbc.update("""
                INSERT INTO store_stock (id, hospital_id, item_id, batch_id, location, ward_id, quantity) VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (batch_id, location, COALESCE(ward_id, '00000000-0000-0000-0000-000000000000'::uuid))
                DO UPDATE SET quantity = store_stock.quantity + EXCLUDED.quantity
                """, UUID.randomUUID(), h, itemId, batchId, location, wardId, quantity);
    }

    private void move(UUID h, UUID itemId, UUID batchId, String location, UUID wardId, int change, String kind, UUID referenceId,
                      String referenceNumber, String note, UUID userId, Instant at) {
        jdbc.update("""
                INSERT INTO store_movements (id, hospital_id, item_id, batch_id, location, ward_id, change, kind, reference_id,
                    reference_number, note, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, itemId, batchId, location, wardId, change, kind, referenceId, referenceNumber,
                note == null ? null : note.length() > 300 ? note.substring(0, 300) : note, userId, Db.ts(at));
    }

    private String particulars(UUID h, String kind, UUID toWard, UUID admissionId, UUID surgeryId) {
        return switch (kind) {
            case "TO_WARD" -> "To " + requireWard(h, toWard);
            case "TO_OT" -> "To the operation theatre store";
            case "USE" -> "Used on the ward / in theatre";
            case "PATIENT" -> {
                Map<String, Object> a = jdbc.queryForMap("""
                        SELECT a.admission_number, p.first_name || ' ' || p.last_name AS name, p.uhid FROM admissions a
                        JOIN patients p ON p.id = a.patient_id WHERE a.id = ? AND a.hospital_id = ?
                        """, admissionId, h);
                yield "To " + a.get("name") + " (" + a.get("uhid") + "), admission " + a.get("admission_number");
            }
            default -> {
                Map<String, Object> s = jdbc.queryForMap("""
                        SELECT s.surgery_number, s.planned_procedure, p.first_name || ' ' || p.last_name AS name FROM surgeries s
                        JOIN patients p ON p.id = s.patient_id WHERE s.id = ? AND s.hospital_id = ?
                        """, surgeryId, h);
                yield "Surgery " + s.get("surgery_number") + ", " + s.get("planned_procedure") + ", " + s.get("name");
            }
        };
    }

    private String placeName(UUID h, String location, UUID wardId) {
        return placeName(location, wardId == null ? null : requireWard(h, wardId));
    }

    static String placeName(String location, String wardName) {
        return switch (location) {
            case "MAIN" -> "Main store";
            case "OT" -> "Operation theatre store";
            default -> wardName == null ? "Ward" : wardName;
        };
    }
}
