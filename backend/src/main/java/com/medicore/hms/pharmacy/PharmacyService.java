package com.medicore.hms.pharmacy;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.cashdesk.CashDeskService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.ipd.IpdService;
import jakarta.validation.Valid;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;

/**
 * Pharmacy: stock held in batches with expiry dates, dispensing against a doctor's prescription
 * (earliest expiry first), counter sales, inpatient issues charged to the admission, and stock alerts.
 */
@Service
public class PharmacyService {

    /** Batches expiring within this many days are flagged. */
    public static final int EXPIRY_WARNING_DAYS = 60;

    public record ReceiveRequest(@NotNull UUID medicineId, @NotBlank @Size(max = 40) String batchNumber,
                                 @NotNull LocalDate expiryDate, @Min(1) @Max(100000) int quantity,
                                 @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal mrp,
                                 @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal purchasePrice,
                                 @Size(max = 150) String supplier) {
    }

    public record SaleLineRequest(@NotNull UUID medicineId, @Min(1) @Max(1000) int quantity) {
    }

    public record SaleRequest(UUID patientId, @Size(max = 150) String customerName, UUID consultationId,
                              UUID admissionId, @Valid @NotEmpty @Size(max = 40) List<@NotNull SaleLineRequest> lines,
                              @Pattern(regexp = "CASH|UPI|CARD") String paymentMode,
                              @Size(max = 100) String paymentReference,
                              @NotBlank @Size(max = 64) String idempotencyKey,
                              // Counter sales of Schedule H1 medicines: the outside prescriber and the patient's address.
                              @Size(max = 150) String prescriberName, @Size(max = 300) String prescriberAddress,
                              @Pattern(regexp = "^$|[A-Za-z0-9 ./()-]{3,50}", message = "Registration number is 3 to 50 letters, digits, spaces or . / - ( )")
                              String prescriberRegNo,
                              @Size(max = 300) String customerAddress) {
    }

    public record BatchView(UUID id, String batchNumber, LocalDate expiryDate, int quantity, BigDecimal mrp,
                            String supplier, boolean expiringSoon, boolean expired) {
    }

    public record StockItem(UUID medicineId, String name, String form, BigDecimal mrp, int reorderLevel, int onHand,
                            LocalDate nearestExpiry, boolean low, boolean out, boolean expiringSoon,
                            List<BatchView> batches) {
    }

    public record Alerts(int lowStock, int outOfStock, int expiringSoon, int prescriptionsWaiting,
                         List<StockItem> lowItems, List<BatchAlert> expiring) {
    }

    public record BatchAlert(UUID medicineId, String name, String batchNumber, LocalDate expiryDate, int quantity) {
    }

    public record QueueEntry(UUID consultationId, UUID patientId, String patientName, String uhid, int age,
                             String gender, String doctorName, Instant finalizedAt, int itemCount, UUID saleId,
                             String saleNumber) {
    }

    public record ProposalLine(String prescribed, String dose, String frequency, String duration, String instructions,
                               UUID medicineId, String medicineName, Integer suggestedQuantity, int available,
                               BigDecimal unitPrice) {
    }

    public record Proposal(UUID consultationId, UUID patientId, String patientName, String uhid, String doctorName,
                           String allergies, List<ProposalLine> lines, UUID existingSaleId) {
    }

    /** Tax figures are worked back from the MRP; they are empty for medicines issued to an inpatient's bill. */
    public record SaleLineView(String medicineName, String batchNumber, LocalDate expiryDate, int quantity,
                               BigDecimal unitPrice, BigDecimal amount, String hsnCode, BigDecimal gstRate,
                               BigDecimal taxableValue, BigDecimal cgst, BigDecimal sgst) {
    }

    public record SaleView(UUID id, String saleNumber, Instant createdAt, UUID patientId, String patientName,
                           String uhid, String doctorName, UUID consultationId, UUID admissionId,
                           boolean chargedToAdmission, String paymentMode, String paymentReference, BigDecimal total,
                           String createdByName, List<SaleLineView> lines, BigDecimal taxableValue, BigDecimal cgst,
                           BigDecimal sgst) {
    }

    public record TaxRateView(UUID medicineId, String name, String form, String hsnCode, BigDecimal gstRate, boolean sample) {
    }

    public record TaxRateRequest(@Pattern(regexp = "^$|[0-9]{4}|[0-9]{6}|[0-9]{8}", message = "HSN code is 4, 6 or 8 digits")
                                 String hsnCode,
                                 @NotNull @jakarta.validation.constraints.DecimalMin("0")
                                 @jakarta.validation.constraints.DecimalMax("40")
                                 @jakarta.validation.constraints.Digits(integer = 2, fraction = 2) BigDecimal gstRate) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final IpdService ipd;
    private final CashDeskService cashDesk;
    private final ControlledDrugRules controlled;

    public PharmacyService(JdbcTemplate jdbc, CounterService counters, AuditService audit, IpdService ipd,
                           CashDeskService cashDesk, ControlledDrugRules controlled) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.ipd = ipd;
        this.cashDesk = cashDesk;
        this.controlled = controlled;
    }

    // ------------------------------------------------------------------ stock

    @Transactional(readOnly = true)
    public List<StockItem> stock() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        LocalDate warn = today.plusDays(EXPIRY_WARNING_DAYS);
        Map<UUID, List<BatchView>> batches = new LinkedHashMap<>();
        jdbc.query("""
                SELECT id, medicine_id, batch_number, expiry_date, quantity, mrp, supplier FROM medicine_batches
                WHERE hospital_id = ? AND quantity > 0 ORDER BY expiry_date
                """, rs -> {
            LocalDate expiry = Db.date(rs, "expiry_date");
            batches.computeIfAbsent(Db.uuid(rs, "medicine_id"), k -> new ArrayList<>()).add(new BatchView(
                    Db.uuid(rs, "id"), rs.getString("batch_number"), expiry, rs.getInt("quantity"), Db.money(rs, "mrp"),
                    rs.getString("supplier"), !expiry.isAfter(warn), !expiry.isAfter(today)));
        }, h);
        return jdbc.query("""
                SELECT id, name, form, strength, mrp, reorder_level FROM medicines
                WHERE hospital_id = ? AND active ORDER BY name, strength
                """, (rs, i) -> {
            UUID id = Db.uuid(rs, "id");
            List<BatchView> list = batches.getOrDefault(id, List.of());
            int onHand = list.stream().filter(b -> !b.expired()).mapToInt(BatchView::quantity).sum();
            LocalDate nearest = list.stream().filter(b -> !b.expired()).map(BatchView::expiryDate).findFirst().orElse(null);
            int reorder = rs.getInt("reorder_level");
            return new StockItem(id, display(rs.getString("name"), rs.getString("strength"), rs.getString("form")),
                    rs.getString("form"), Db.money(rs, "mrp"), reorder, onHand, nearest, onHand > 0 && onHand < reorder,
                    onHand == 0, list.stream().anyMatch(BatchView::expiringSoon), list);
        }, h);
    }

    @Transactional(readOnly = true)
    public Alerts alerts() {
        UUID h = CurrentUser.get().hospitalId();
        List<StockItem> stock = stock();
        List<StockItem> low = stock.stream().filter(s -> s.low() || s.out()).sorted((a, b) -> Integer.compare(a.onHand(), b.onHand())).toList();
        List<BatchAlert> expiring = new ArrayList<>();
        for (StockItem s : stock) {
            for (BatchView b : s.batches()) {
                if (b.expiringSoon()) {
                    expiring.add(new BatchAlert(s.medicineId(), s.name(), b.batchNumber(), b.expiryDate(), b.quantity()));
                }
            }
        }
        expiring.sort((a, b) -> a.expiryDate().compareTo(b.expiryDate()));
        int waiting = (int) queue(IndiaTime.today()).stream().filter(q -> q.saleId() == null).count();
        return new Alerts((int) stock.stream().filter(StockItem::low).count(), (int) stock.stream().filter(StockItem::out).count(),
                expiring.size(), waiting, low.stream().limit(12).toList(), expiring.stream().limit(12).toList());
    }

    @Transactional
    public StockItem receive(ReceiveRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        if (!r.expiryDate().isAfter(IndiaTime.today())) {
            throw new BadRequestException("This batch has already expired. Do not take it into stock.");
        }
        Integer known = jdbc.queryForObject("SELECT count(*) FROM medicines WHERE id = ? AND hospital_id = ?",
                Integer.class, r.medicineId(), h);
        if (known == null || known == 0) {
            throw new NotFoundException("Medicine not found");
        }
        UUID batchId = receiveBatch(h, r.medicineId(), r.batchNumber().trim(), r.expiryDate(), r.quantity(), r.mrp(),
                r.purchasePrice(), r.supplier(), me.userId(), Instant.now());
        audit.record(h, me.userId(), "STOCK_RECEIVED", "MEDICINE_BATCH", batchId, r.batchNumber() + " x" + r.quantity());
        return stock().stream().filter(s -> s.medicineId().equals(r.medicineId())).findFirst().orElseThrow();
    }

    /** Adds stock to a batch (creating it if new) and records the movement. Also used by the demo data. */
    public UUID receiveBatch(UUID h, UUID medicineId, String batchNumber, LocalDate expiry, int quantity, BigDecimal mrp,
                             BigDecimal purchasePrice, String supplier, UUID userId, Instant at) {
        List<Map<String, Object>> existing = jdbc.queryForList("""
                SELECT id, expiry_date FROM medicine_batches WHERE hospital_id = ? AND medicine_id = ? AND batch_number = ?
                FOR UPDATE
                """, h, medicineId, batchNumber);
        UUID batchId;
        if (existing.isEmpty()) {
            batchId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO medicine_batches (id, hospital_id, medicine_id, batch_number, expiry_date, quantity, mrp,
                        purchase_price, supplier, received_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, batchId, h, medicineId, batchNumber, expiry, quantity, mrp, purchasePrice,
                    supplier == null || supplier.isBlank() ? null : supplier.trim(), Db.ts(at));
        } else {
            batchId = (UUID) existing.get(0).get("id");
            jdbc.update("UPDATE medicine_batches SET quantity = quantity + ?, mrp = ?, version = version + 1 WHERE id = ?",
                    quantity, mrp, batchId);
        }
        jdbc.update("UPDATE medicines SET mrp = ? WHERE id = ? AND hospital_id = ?", mrp, medicineId, h);
        movement(h, batchId, quantity, "RECEIPT", null, null, userId, at);
        return batchId;
    }

    // ------------------------------------------------------------------ prescriptions

    @Transactional(readOnly = true)
    public List<QueueEntry> queue(LocalDate date) {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate day = date == null ? IndiaTime.today() : date;
        return jdbc.query("""
                SELECT c.id, c.patient_id, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth,
                       p.gender, d.full_name AS doctor_name, c.finalized_at,
                       (SELECT count(*) FROM prescription_items i WHERE i.consultation_id = c.id) AS items,
                       s.id AS sale_id, s.sale_number
                FROM consultations c
                JOIN patients p ON p.id = c.patient_id
                JOIN doctors d ON d.id = c.doctor_id
                LEFT JOIN LATERAL (SELECT id, sale_number FROM pharmacy_sales ps WHERE ps.consultation_id = c.id
                                   ORDER BY created_at LIMIT 1) s ON TRUE
                WHERE c.hospital_id = ? AND c.status = 'FINALIZED' AND c.finalized_at >= ? AND c.finalized_at < ?
                  AND EXISTS (SELECT 1 FROM prescription_items i WHERE i.consultation_id = c.id)
                ORDER BY (s.id IS NOT NULL), c.finalized_at
                """, (rs, i) -> new QueueEntry(Db.uuid(rs, "id"), Db.uuid(rs, "patient_id"), rs.getString("patient_name"),
                rs.getString("uhid"), Db.ageOn(Db.date(rs, "date_of_birth"), IndiaTime.today()), rs.getString("gender"),
                rs.getString("doctor_name"), Db.instant(rs, "finalized_at"), rs.getInt("items"), Db.uuid(rs, "sale_id"),
                rs.getString("sale_number")), h, Db.ts(IndiaTime.startOf(day)), Db.ts(IndiaTime.startOf(day.plusDays(1))));
    }

    @Transactional(readOnly = true)
    public Proposal proposal(UUID consultationId) {
        UUID h = CurrentUser.get().hospitalId();
        List<Map<String, Object>> head = jdbc.queryForList("""
                SELECT c.id, c.patient_id, c.status, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.allergies,
                       d.full_name AS doctor_name
                FROM consultations c JOIN patients p ON p.id = c.patient_id JOIN doctors d ON d.id = c.doctor_id
                WHERE c.id = ? AND c.hospital_id = ?
                """, consultationId, h);
        if (head.isEmpty()) {
            throw new NotFoundException("Prescription not found");
        }
        if (!"FINALIZED".equals(head.get(0).get("status"))) {
            throw new BadRequestException("The doctor has not finalized this prescription yet");
        }
        Map<String, UUID> byName = new LinkedHashMap<>();
        Map<UUID, String> nameById = new LinkedHashMap<>();
        Map<UUID, String> formById = new LinkedHashMap<>();
        for (Map<String, Object> m : jdbc.queryForList("SELECT id, name, form, strength FROM medicines WHERE hospital_id = ?", h)) {
            String display = display((String) m.get("name"), (String) m.get("strength"), (String) m.get("form"));
            byName.put(display.toLowerCase(Locale.ROOT), (UUID) m.get("id"));
            nameById.put((UUID) m.get("id"), display);
            formById.put((UUID) m.get("id"), (String) m.get("form"));
        }
        Map<UUID, int[]> available = new LinkedHashMap<>();
        Map<UUID, BigDecimal> price = new LinkedHashMap<>();
        jdbc.query("""
                SELECT medicine_id, sum(quantity) AS qty, (array_agg(mrp ORDER BY expiry_date))[1] AS mrp
                FROM medicine_batches WHERE hospital_id = ? AND quantity > 0 AND expiry_date > ?
                GROUP BY medicine_id
                """, rs -> {
            available.put(Db.uuid(rs, "medicine_id"), new int[]{rs.getInt("qty")});
            price.put(Db.uuid(rs, "medicine_id"), Db.money(rs, "mrp"));
        }, h, IndiaTime.today());
        List<ProposalLine> lines = jdbc.query("""
                SELECT medicine_id, medicine_name, dose, frequency, duration, instructions FROM prescription_items
                WHERE consultation_id = ? AND hospital_id = ? ORDER BY sort_order
                """, (rs, i) -> {
            UUID medicineId = Db.uuid(rs, "medicine_id");
            String prescribed = rs.getString("medicine_name");
            if (medicineId == null && prescribed != null) {
                medicineId = byName.get(prescribed.toLowerCase(Locale.ROOT).trim());
            }
            String frequency = rs.getString("frequency");
            String duration = rs.getString("duration");
            Integer suggested = medicineId == null ? null : suggestQuantity(formById.get(medicineId), frequency, duration);
            return new ProposalLine(prescribed, rs.getString("dose"), frequency, duration, rs.getString("instructions"),
                    medicineId, medicineId == null ? null : nameById.get(medicineId), suggested,
                    medicineId == null ? 0 : available.getOrDefault(medicineId, new int[]{0})[0],
                    medicineId == null ? null : price.get(medicineId));
        }, consultationId, h);
        List<UUID> sale = jdbc.queryForList("SELECT id FROM pharmacy_sales WHERE consultation_id = ? ORDER BY created_at LIMIT 1",
                UUID.class, consultationId);
        Map<String, Object> c = head.get(0);
        return new Proposal(consultationId, (UUID) c.get("patient_id"), (String) c.get("patient_name"), (String) c.get("uhid"),
                (String) c.get("doctor_name"), (String) c.get("allergies"), lines, sale.isEmpty() ? null : sale.get(0));
    }

    /**
     * Units to hand over for one prescription line: tablets and capsules by doses per day times days,
     * sachets by days, and one pack for syrups, drops, creams and the like.
     */
    public static Integer suggestQuantity(String form, String frequency, String duration) {
        if (form == null) return null;
        int days = parseDays(duration);
        Integer perDay = parsePerDay(frequency);
        switch (form) {
            case "TABLET", "CAPSULE" -> {
                if (perDay == null) return Math.max(1, Math.min(days, 6));
                return Math.max(1, perDay * Math.max(days, 1));
            }
            case "POWDER" -> {
                return Math.max(1, (perDay == null ? 1 : perDay) * Math.max(days, 1));
            }
            default -> {
                return 1;
            }
        }
    }

    static Integer parsePerDay(String frequency) {
        if (frequency == null) return null;
        String f = frequency.trim().toUpperCase(Locale.ROOT);
        switch (f) {
            case "OD", "HS", "ONCE DAILY" -> { return 1; }
            case "BD", "BID", "TWICE DAILY" -> { return 2; }
            case "TDS", "TID", "THRICE DAILY" -> { return 3; }
            case "QID" -> { return 4; }
            case "SOS", "PRN", "STAT" -> { return null; }
            default -> { }
        }
        if (f.matches("\\d+(-\\d+){1,4}")) {
            int sum = 0;
            for (String part : f.split("-")) sum += Integer.parseInt(part);
            return sum == 0 ? null : sum;
        }
        return null;
    }

    static int parseDays(String duration) {
        if (duration == null) return 1;
        Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*(day|days|d|week|weeks|w|month|months|m)?",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(duration.trim());
        if (!m.find()) return 1;
        int n = Integer.parseInt(m.group(1));
        String unit = m.group(2) == null ? "d" : m.group(2).toLowerCase(Locale.ROOT);
        if (unit.startsWith("w")) return n * 7;
        if (unit.startsWith("m")) return n * 30;
        return n;
    }

    // ------------------------------------------------------------------ sales

    /** A retried sale must be the same sale: same customer, admission, payment mode and medicines. */
    private void assertSameSale(UUID h, UUID saleId, SaleRequest r) {
        Map<String, Object> s = jdbc.queryForMap(
                "SELECT patient_id, customer_name, consultation_id, admission_id, payment_mode, prescription_source, prescriber_name, prescriber_reg_no FROM pharmacy_sales WHERE id = ? AND hospital_id = ?",
                saleId, h);
        Map<UUID, Integer> sold = new java.util.HashMap<>();
        jdbc.query("SELECT medicine_id, quantity FROM pharmacy_sale_lines WHERE sale_id = ? AND hospital_id = ?",
                rs -> { sold.merge((UUID) rs.getObject("medicine_id"), rs.getInt("quantity"), Integer::sum); }, saleId, h);
        Map<UUID, Integer> asked = new java.util.HashMap<>();
        for (SaleLineRequest l : r.lines()) {
            asked.merge(l.medicineId(), l.quantity(), Integer::sum);
        }
        // The patient may have been filled in from the prescription or admission, so only a named patient is compared.
        boolean same = (r.patientId() == null || java.util.Objects.equals(s.get("patient_id"), r.patientId()))
                && java.util.Objects.equals(s.get("consultation_id"), r.consultationId())
                && java.util.Objects.equals(s.get("admission_id"), r.admissionId())
                && (r.admissionId() != null || java.util.Objects.equals(s.get("payment_mode"), r.paymentMode()))
                && java.util.Objects.equals(blank(s.get("customer_name")), blank(r.customerName()))
                // An outside prescriber named on the retry must be the one on the sale.
                && (!"OUTSIDE".equals(s.get("prescription_source")) || blank(r.prescriberName()) == null
                    || java.util.Objects.equals(blank(s.get("prescriber_name")), blank(r.prescriberName())))
                && (!"OUTSIDE".equals(s.get("prescription_source")) || blank(r.prescriberRegNo()) == null
                    || java.util.Objects.equals(blank(s.get("prescriber_reg_no")), blank(r.prescriberRegNo())))
                && sold.equals(asked);
        if (!same) {
            throw new ConflictException("This sale request was already used for a different sale. Reload and enter the sale again.");
        }
    }

    private static String blank(Object o) {
        return o == null || o.toString().isBlank() ? null : o.toString().trim();
    }

    @Transactional
    public SaleView sell(SaleRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<UUID> existing = jdbc.queryForList(
                "SELECT id FROM pharmacy_sales WHERE hospital_id = ? AND idempotency_key = ?", UUID.class, h, r.idempotencyKey());
        if (!existing.isEmpty()) {
            assertSameSale(h, existing.get(0), r);
            return sale(existing.get(0));
        }
        UUID patientId = r.patientId();
        if (r.consultationId() != null) {
            List<UUID> p = jdbc.queryForList(
                    "SELECT patient_id FROM consultations WHERE id = ? AND hospital_id = ? AND status = 'FINALIZED'",
                    UUID.class, r.consultationId(), h);
            if (p.isEmpty()) {
                throw new NotFoundException("Prescription not found");
            }
            patientId = p.get(0);
        }
        boolean toAdmission = r.admissionId() != null;
        if (toAdmission) {
            List<UUID> p = jdbc.queryForList(
                    "SELECT patient_id FROM admissions WHERE id = ? AND hospital_id = ? AND status = 'ADMITTED'",
                    UUID.class, r.admissionId(), h);
            if (p.isEmpty()) {
                throw new BadRequestException("Medicines can only be issued to a current admission");
            }
            patientId = p.get(0);
        } else if (r.paymentMode() == null) {
            throw new BadRequestException("Choose how the customer is paying");
        } else {
            cashDesk.assertOpen(h, me.userId());
        }
        if (patientId != null) {
            Integer ok = jdbc.queryForObject("SELECT count(*) FROM patients WHERE id = ? AND hospital_id = ?",
                    Integer.class, patientId, h);
            if (ok == null || ok == 0) {
                throw new NotFoundException("Patient not found");
            }
        } else if (r.customerName() == null || r.customerName().isBlank()) {
            throw new BadRequestException("Enter the customer's name for a counter sale");
        }
        // Schedule H1, X and narcotic medicines need a prescription; works out who prescribed for the registers.
        ControlledDrugRules.Prescription rx = controlled.check(h, r.consultationId(), toAdmission ? r.admissionId() : null,
                patientId, r.lines(), r.prescriberName(), r.prescriberAddress(), r.prescriberRegNo(), r.customerAddress());
        UUID saleId = createSale(h, patientId, r.customerName(), r.consultationId(), r.admissionId(), r.lines(),
                toAdmission ? null : r.paymentMode(), toAdmission ? null : r.paymentReference(), r.idempotencyKey(),
                me.userId(), Instant.now());
        controlled.recordPrescription(h, saleId, rx);
        Map<String, Object> s = jdbc.queryForMap("SELECT sale_number, total FROM pharmacy_sales WHERE id = ?", saleId);
        if (toAdmission) {
            ipd.chargeFromModule(h, r.admissionId(), "PHARMACY", "Pharmacy issue " + s.get("sale_number"), 1,
                    (BigDecimal) s.get("total"), saleId, me.userId());
        }
        audit.record(h, me.userId(), toAdmission ? "PHARMACY_ISSUED_TO_WARD" : "PHARMACY_SALE", "PHARMACY_SALE", saleId,
                s.get("sale_number") + " " + s.get("total"));
        return sale(saleId);
    }

    /** Allocates stock earliest-expiry first, writes the sale, its lines and the stock movements. Also used by demo data. */
    public UUID createSale(UUID h, UUID patientId, String customerName, UUID consultationId, UUID admissionId,
                           List<SaleLineRequest> requested, String paymentMode, String paymentReference,
                           String idempotencyKey, UUID userId, Instant at) {
        LocalDate today = IndiaTime.dateOf(at);
        UUID saleId = UUID.randomUUID();
        List<Object[]> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        Map<UUID, Integer> merged = new LinkedHashMap<>();
        for (SaleLineRequest l : requested) {
            merged.merge(l.medicineId(), l.quantity(), Integer::sum);
        }
        // Stock rows are locked in one fixed order (by medicine), so two sales of the same medicines in a different
        // order wait for each other instead of deadlocking.
        for (UUID medicineId : new java.util.TreeSet<>(merged.keySet())) {
            jdbc.queryForList("SELECT id FROM medicine_batches WHERE hospital_id = ? AND medicine_id = ? ORDER BY id FOR UPDATE",
                    UUID.class, h, medicineId);
        }
        for (Map.Entry<UUID, Integer> want : merged.entrySet()) {
            List<Map<String, Object>> med = jdbc.queryForList(
                    "SELECT name, strength, form, hsn_code, gst_rate, schedule FROM medicines WHERE id = ? AND hospital_id = ?", want.getKey(), h);
            if (med.isEmpty()) {
                throw new NotFoundException("Medicine not found");
            }
            String name = display((String) med.get(0).get("name"), (String) med.get(0).get("strength"), (String) med.get(0).get("form"));
            String hsn = (String) med.get(0).get("hsn_code");
            BigDecimal rate = ((BigDecimal) med.get(0).get("gst_rate")).setScale(2, RoundingMode.HALF_UP);
            String schedule = (String) med.get(0).get("schedule");
            List<Map<String, Object>> batches = jdbc.queryForList("""
                    SELECT id, batch_number, expiry_date, quantity, mrp FROM medicine_batches
                    WHERE hospital_id = ? AND medicine_id = ? AND quantity > 0 AND expiry_date > ?
                    ORDER BY expiry_date, received_at FOR UPDATE
                    """, h, want.getKey(), today);
            int stillNeeded = want.getValue();
            int inStock = batches.stream().mapToInt(b -> ((Number) b.get("quantity")).intValue()).sum();
            if (inStock < stillNeeded) {
                throw new ConflictException("Only " + inStock + " of " + name + " in stock (" + stillNeeded + " needed)");
            }
            for (Map<String, Object> b : batches) {
                if (stillNeeded == 0) break;
                int take = Math.min(stillNeeded, ((Number) b.get("quantity")).intValue());
                BigDecimal unit = ((BigDecimal) b.get("mrp")).setScale(2, RoundingMode.HALF_UP);
                BigDecimal amount = unit.multiply(BigDecimal.valueOf(take));
                total = total.add(amount);
                // Medicines charged to an inpatient's bill are part of the treatment: no separate tax lines.
                Gst.Split tax = admissionId == null ? Gst.fromInclusive(amount, rate) : null;
                lines.add(new Object[]{want.getKey(), name, b.get("id"), b.get("batch_number"), b.get("expiry_date"), take, unit, amount,
                        hsn, rate, tax == null ? null : tax.taxableValue(), tax == null ? null : tax.cgst(), tax == null ? null : tax.sgst(),
                        schedule});
                stillNeeded -= take;
            }
        }
        String fy = IndiaTime.financialYear(today);
        String number = "PH/" + fy + "/" + String.format("%06d", counters.next(h, "PH:" + fy));
        jdbc.update("""
                INSERT INTO pharmacy_sales (id, hospital_id, sale_number, patient_id, customer_name, consultation_id,
                    admission_id, total, payment_mode, payment_reference, charged_to_admission, idempotency_key,
                    created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, saleId, h, number, patientId, customerName == null || customerName.isBlank() ? null : customerName.trim(),
                consultationId, admissionId, total.setScale(2, RoundingMode.HALF_UP), paymentMode,
                paymentReference == null || paymentReference.isBlank() ? null : paymentReference.trim(), admissionId != null,
                idempotencyKey, userId, Db.ts(at));
        for (Object[] l : lines) {
            jdbc.update("""
                    INSERT INTO pharmacy_sale_lines (id, hospital_id, sale_id, medicine_id, medicine_name, batch_id,
                        batch_number, expiry_date, quantity, unit_price, amount, hsn_code, gst_rate, taxable_value, cgst, sgst,
                        schedule)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, saleId, l[0], l[1], l[2], l[3], l[4], l[5], l[6], l[7], l[8], l[9], l[10],
                    l[11], l[12], l[13]);
            jdbc.update("UPDATE medicine_batches SET quantity = quantity - ?, version = version + 1 WHERE id = ?", l[5], l[2]);
            movement(h, (UUID) l[2], -((Integer) l[5]), "SALE", saleId, number, userId, at);
        }
        return saleId;
    }

    @Transactional(readOnly = true)
    public SaleView sale(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        List<SaleView> list = jdbc.query(SALE_SQL + " WHERE s.id = ? AND s.hospital_id = ?", (rs, i) -> saleRow(rs), id, h);
        if (list.isEmpty()) {
            throw new NotFoundException("Pharmacy bill not found");
        }
        SaleView s = list.get(0);
        List<SaleLineView> lines = jdbc.query("""
                SELECT medicine_name, batch_number, expiry_date, quantity, unit_price, amount, hsn_code, gst_rate,
                       taxable_value, cgst, sgst FROM pharmacy_sale_lines
                WHERE sale_id = ? AND hospital_id = ? ORDER BY medicine_name, expiry_date
                """, (rs, i) -> new SaleLineView(rs.getString("medicine_name"), rs.getString("batch_number"),
                Db.date(rs, "expiry_date"), rs.getInt("quantity"), Db.money(rs, "unit_price"), Db.money(rs, "amount"),
                rs.getString("hsn_code"), rs.getBigDecimal("gst_rate"), rs.getBigDecimal("taxable_value"),
                rs.getBigDecimal("cgst"), rs.getBigDecimal("sgst")), id, h);
        BigDecimal taxable = null, cgst = null, sgst = null;
        if (!s.chargedToAdmission()) {
            taxable = lines.stream().map(l -> l.taxableValue() == null ? l.amount() : l.taxableValue()).reduce(BigDecimal.ZERO, BigDecimal::add);
            cgst = lines.stream().map(l -> l.cgst() == null ? BigDecimal.ZERO : l.cgst()).reduce(BigDecimal.ZERO, BigDecimal::add);
            sgst = lines.stream().map(l -> l.sgst() == null ? BigDecimal.ZERO : l.sgst()).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        return new SaleView(s.id(), s.saleNumber(), s.createdAt(), s.patientId(), s.patientName(), s.uhid(), s.doctorName(),
                s.consultationId(), s.admissionId(), s.chargedToAdmission(), s.paymentMode(), s.paymentReference(),
                s.total(), s.createdByName(), lines, taxable, cgst, sgst);
    }

    @Transactional(readOnly = true)
    public List<SaleView> sales(LocalDate date, UUID admissionId) {
        UUID h = CurrentUser.get().hospitalId();
        if (admissionId != null) {
            return jdbc.query(SALE_SQL + " WHERE s.hospital_id = ? AND s.admission_id = ? ORDER BY s.created_at DESC",
                    (rs, i) -> saleRow(rs), h, admissionId);
        }
        LocalDate day = date == null ? IndiaTime.today() : date;
        return jdbc.query(SALE_SQL + " WHERE s.hospital_id = ? AND s.created_at >= ? AND s.created_at < ? ORDER BY s.created_at DESC",
                (rs, i) -> saleRow(rs), h, Db.ts(IndiaTime.startOf(day)), Db.ts(IndiaTime.startOf(day.plusDays(1))));
    }

    private static final String SALE_SQL = """
            SELECT s.id, s.sale_number, s.created_at, s.patient_id,
                   COALESCE(p.first_name || ' ' || p.last_name, s.customer_name) AS patient_name, p.uhid,
                   d.full_name AS doctor_name, s.consultation_id, s.admission_id, s.charged_to_admission,
                   s.payment_mode, s.payment_reference, s.total, u.full_name AS created_by_name
            FROM pharmacy_sales s
            LEFT JOIN patients p ON p.id = s.patient_id
            LEFT JOIN consultations c ON c.id = s.consultation_id
            LEFT JOIN doctors d ON d.id = c.doctor_id
            LEFT JOIN user_accounts u ON u.id = s.created_by
            """;

    private static SaleView saleRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SaleView(Db.uuid(rs, "id"), rs.getString("sale_number"), Db.instant(rs, "created_at"),
                Db.uuid(rs, "patient_id"), rs.getString("patient_name"), rs.getString("uhid"), rs.getString("doctor_name"),
                Db.uuid(rs, "consultation_id"), Db.uuid(rs, "admission_id"), rs.getBoolean("charged_to_admission"),
                rs.getString("payment_mode"), rs.getString("payment_reference"), Db.money(rs, "total"),
                rs.getString("created_by_name"), List.of(), null, null, null);
    }

    // ------------------------------------------------------------------ GST rates

    @Transactional(readOnly = true)
    public List<TaxRateView> taxRates() {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("""
                SELECT id, name, strength, form, hsn_code, gst_rate, gst_sample FROM medicines WHERE hospital_id = ? AND active
                ORDER BY name, strength
                """, (rs, i) -> new TaxRateView(Db.uuid(rs, "id"), display(rs.getString("name"), rs.getString("strength"),
                rs.getString("form")), rs.getString("form"), rs.getString("hsn_code"), Db.money(rs, "gst_rate"),
                rs.getBoolean("gst_sample")), h);
    }

    /** Changes the HSN code and GST rate for future sales; bills already made keep the rate they were made with. */
    @Transactional
    public TaxRateView setTaxRate(UUID medicineId, TaxRateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        if (!Gst.allowedRate(r.gstRate())) {
            throw new BadRequestException("GST rate must be 0, 5, 12 or 18 per cent");
        }
        String hsn = r.hsnCode() == null || r.hsnCode().isBlank() ? null : r.hsnCode().trim();
        int n = jdbc.update("UPDATE medicines SET hsn_code = ?, gst_rate = ?, gst_sample = FALSE WHERE id = ? AND hospital_id = ?",
                hsn, r.gstRate().setScale(2, RoundingMode.HALF_UP), medicineId, h);
        if (n == 0) {
            throw new NotFoundException("Medicine not found");
        }
        audit.record(h, me.userId(), "MEDICINE_GST_CHANGED", "MEDICINE", medicineId, "HSN " + hsn + ", GST " + r.gstRate() + "%");
        return taxRates().stream().filter(t -> t.medicineId().equals(medicineId)).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ helpers

    private void movement(UUID h, UUID batchId, int change, String reason, UUID referenceId, String note, UUID userId,
                          Instant at) {
        jdbc.update("""
                INSERT INTO stock_movements (id, hospital_id, batch_id, change, reason, reference_id, note, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, batchId, change, reason, referenceId, note, userId, Db.ts(at));
    }

    /** Same wording as the doctor's prescription: "Paracetamol 650 mg Tablet". */
    public static String display(String name, String strength, String form) {
        String formLabel = form == null || form.isEmpty() ? "" : " " + form.charAt(0) + form.substring(1).toLowerCase(Locale.ROOT);
        return name + (strength == null || strength.isBlank() ? "" : " " + strength) + formLabel;
    }
}
