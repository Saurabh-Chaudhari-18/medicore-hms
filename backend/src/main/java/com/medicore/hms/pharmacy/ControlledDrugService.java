package com.medicore.hms.pharmacy;

import com.medicore.hms.accounts.Csv;
import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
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

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Controlled-drug registers: the schedule of each medicine, the Schedule H1 register (built from the sales, kept
 * three years) and the narcotics / Schedule X register (a running stock ledger per medicine with destructions and
 * physical counts). Register entries are never edited: a sale is what it was, and a destruction or count is
 * corrected only by a new entry.
 */
@Service
public class ControlledDrugService {

    public static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

    public record ScheduleView(UUID medicineId, String name, String form, String schedule, boolean confirmed,
                               String setByName, Instant setAt, int onHand) {
    }

    public record ScheduleRequest(@NotBlank @Pattern(regexp = "NONE|H|H1|X|NARCOTIC") String schedule) {
    }

    public record H1Row(int serial, Instant soldAt, String saleNumber, UUID saleId, String patientName, String uhid,
                        String patientAddress, String prescriberName, String prescriberAddress, String prescriberRegNo,
                        String prescriptionSource, String medicineName, String batchNumber, LocalDate expiryDate,
                        int quantity, String soldByName) {
    }

    public record H1Register(String month, String hospitalName, String hospitalAddress, List<H1Row> rows, int totalQuantity) {
    }

    public record DestructionRequest(@NotNull UUID medicineId, @NotNull UUID batchId, @Min(1) @Max(100000) int quantity,
                                     @NotBlank @Pattern(regexp = "EXPIRED|DAMAGED|SPOILT|OTHER") String reason,
                                     @NotBlank @Size(max = 300) String details,
                                     @NotBlank @Size(max = 150) String witness1Name,
                                     @NotBlank @Size(max = 100) String witness1Designation,
                                     @NotBlank @Size(max = 150) String witness2Name,
                                     @NotBlank @Size(max = 100) String witness2Designation) {
    }

    public record CountRequest(@NotNull UUID medicineId, @NotNull @Min(0) @Max(1000000) Integer countedQuantity,
                               @Size(max = 300) String note, @Size(max = 150) String witnessName) {
    }

    public record CountView(UUID id, UUID medicineId, Instant countedAt, int bookBalance, int countedQuantity,
                            int difference, String note, String witnessName, String countedByName) {
    }

    /** One line of the register. Kind: RECEIVED, SOLD, WARD_ISSUE, DESTROYED, ADJUSTED or COUNT. */
    public record LedgerEntry(Instant at, String kind, String particulars, String reference, String batchNumber,
                              int received, int issued, int destroyed, int adjusted, int balance, String byName,
                              Integer countedQuantity, Integer difference) {
    }

    public record LedgerDay(LocalDate date, int opening, int received, int issued, int destroyed, int adjusted, int closing) {
    }

    public record BatchBalance(UUID batchId, String batchNumber, LocalDate expiryDate, int quantity, boolean expired) {
    }

    public record Ledger(UUID medicineId, String medicineName, String schedule, String month, int opening, int received,
                         int issuedSales, int issuedWard, int destroyed, int adjusted, int closing, int bookBalanceNow,
                         List<LedgerDay> days, List<LedgerEntry> entries, List<BatchBalance> batches,
                         String hospitalName, String hospitalAddress) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ControlledDrugRules rules;

    public ControlledDrugService(JdbcTemplate jdbc, AuditService audit, ControlledDrugRules rules) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.rules = rules;
    }

    // ------------------------------------------------------------------ schedules

    @Transactional(readOnly = true)
    public List<ScheduleView> schedules() {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("""
                SELECT m.id, m.name, m.strength, m.form, m.schedule, m.schedule_confirmed, u.full_name AS set_by, m.schedule_set_at,
                       COALESCE((SELECT sum(b.quantity) FROM medicine_batches b WHERE b.medicine_id = m.id AND b.hospital_id = m.hospital_id), 0) AS on_hand
                FROM medicines m LEFT JOIN user_accounts u ON u.id = m.schedule_set_by
                WHERE m.hospital_id = ? AND m.active ORDER BY m.name, m.strength
                """, (rs, i) -> new ScheduleView(Db.uuid(rs, "id"), PharmacyService.display(rs.getString("name"),
                rs.getString("strength"), rs.getString("form")), rs.getString("form"), rs.getString("schedule"),
                rs.getBoolean("schedule_confirmed"), rs.getString("set_by"), Db.instant(rs, "schedule_set_at"),
                rs.getInt("on_hand")), h);
    }

    /** The pharmacist (or admin) sets or confirms a medicine's schedule; it applies to sales from now on. */
    @Transactional
    public ScheduleView setSchedule(UUID medicineId, ScheduleRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<String> before = jdbc.queryForList("SELECT schedule FROM medicines WHERE id = ? AND hospital_id = ? FOR UPDATE",
                String.class, medicineId, h);
        if (before.isEmpty()) {
            throw new NotFoundException("Medicine not found");
        }
        jdbc.update("""
                UPDATE medicines SET schedule = ?, schedule_confirmed = TRUE, schedule_set_by = ?, schedule_set_at = ?
                WHERE id = ? AND hospital_id = ?
                """, r.schedule(), me.userId(), Db.ts(Instant.now()), medicineId, h);
        audit.record(h, me.userId(), "MEDICINE_SCHEDULE_SET", "MEDICINE", medicineId,
                ControlledDrugRules.label(before.get(0)) + " -> " + ControlledDrugRules.label(r.schedule()));
        return schedules().stream().filter(s -> s.medicineId().equals(medicineId)).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ H1 register

    @Transactional(readOnly = true)
    public H1Register h1Register(String month) {
        UUID h = CurrentUser.get().hospitalId();
        YearMonth ym = month(month);
        Instant from = IndiaTime.startOf(ym.atDay(1));
        Instant to = IndiaTime.startOf(ym.plusMonths(1).atDay(1));
        String hospitalAddress = rules.hospitalAddress(h);
        int[] serial = {0};
        List<H1Row> rows = jdbc.query("""
                SELECT s.id AS sale_id, s.created_at, s.sale_number,
                       COALESCE(p.first_name || ' ' || p.last_name, s.customer_name) AS patient_name, p.uhid,
                       COALESCE(s.patient_address, NULLIF(concat_ws(', ', NULLIF(p.address, ''), NULLIF(p.city, '')), '')) AS patient_address,
                       COALESCE(s.prescriber_name, dc.full_name, da.full_name) AS prescriber_name,
                       COALESCE(s.prescriber_address, CASE WHEN dc.id IS NOT NULL OR da.id IS NOT NULL THEN ? END) AS prescriber_address,
                       COALESCE(s.prescriber_reg_no, dc.registration_number, da.registration_number) AS prescriber_reg_no,
                       COALESCE(s.prescription_source, CASE WHEN s.consultation_id IS NOT NULL THEN 'CONSULTATION'
                                WHEN s.admission_id IS NOT NULL THEN 'ADMISSION' ELSE 'OUTSIDE' END) AS source,
                       l.medicine_name, l.batch_number, l.expiry_date, l.quantity, u.full_name AS sold_by
                FROM pharmacy_sale_lines l
                JOIN pharmacy_sales s ON s.id = l.sale_id AND s.hospital_id = l.hospital_id
                LEFT JOIN patients p ON p.id = s.patient_id
                LEFT JOIN consultations c ON c.id = s.consultation_id
                LEFT JOIN doctors dc ON dc.id = c.doctor_id
                LEFT JOIN admissions a ON a.id = s.admission_id
                LEFT JOIN doctors da ON da.id = a.doctor_id
                LEFT JOIN user_accounts u ON u.id = s.created_by
                WHERE l.hospital_id = ? AND l.schedule = 'H1' AND s.created_at >= ? AND s.created_at < ?
                ORDER BY s.created_at, s.sale_number, l.medicine_name, l.expiry_date
                """, (rs, i) -> new H1Row(++serial[0], Db.instant(rs, "created_at"), rs.getString("sale_number"),
                Db.uuid(rs, "sale_id"), rs.getString("patient_name"), rs.getString("uhid"), rs.getString("patient_address"),
                rs.getString("prescriber_name"), rs.getString("prescriber_address"), rs.getString("prescriber_reg_no"),
                rs.getString("source"), rs.getString("medicine_name"), rs.getString("batch_number"),
                Db.date(rs, "expiry_date"), rs.getInt("quantity"), rs.getString("sold_by")),
                hospitalAddress, h, Db.ts(from), Db.ts(to));
        String hospitalName = jdbc.queryForObject("SELECT name FROM hospitals WHERE id = ?", String.class, h);
        return new H1Register(ym.format(MONTH), hospitalName, hospitalAddress, rows,
                rows.stream().mapToInt(H1Row::quantity).sum());
    }

    @Transactional
    public String h1Csv(String month) {
        H1Register reg = h1Register(month);
        Csv csv = new Csv("Sr. no.", "Date", "Time", "Bill no.", "Patient", "UHID", "Patient's address", "Prescriber",
                "Prescriber's address", "Registration no.", "Prescription", "Medicine", "Batch", "Expiry", "Quantity", "Sold by");
        for (H1Row r : reg.rows()) {
            var t = r.soldAt().atZone(IndiaTime.ZONE);
            csv.row(r.serial(), t.toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")),
                    t.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")), r.saleNumber(), r.patientName(), r.uhid(),
                    r.patientAddress(), r.prescriberName(), r.prescriberAddress(), r.prescriberRegNo(),
                    sourceLabel(r.prescriptionSource()), r.medicineName(), r.batchNumber(),
                    r.expiryDate() == null ? null : r.expiryDate().format(DateTimeFormatter.ofPattern("MM-yyyy")), r.quantity(),
                    r.soldByName());
        }
        csv.row("Total", null, null, null, null, null, null, null, null, null, null, null, null, null, reg.totalQuantity(), null);
        recordExport("H1_REGISTER_EXPORTED", null, "Schedule H1 register " + reg.month() + " (CSV)");
        return csv.toString();
    }

    static String sourceLabel(String source) {
        return switch (source == null ? "" : source) {
            case "CONSULTATION" -> "This hospital (OPD)";
            case "ADMISSION" -> "This hospital (inpatient)";
            default -> "Outside prescription";
        };
    }

    /** A register was printed: kept in the audit log like any other use of a legal record. */
    @Transactional
    public void recordPrint(String register, UUID medicineId, String month) {
        YearMonth ym = month(month);
        CurrentUser me = CurrentUser.get();
        if (medicineId != null) {
            requireLedgerMedicine(me.hospitalId(), medicineId);
        }
        String what = switch (register) {
            case "h1" -> "Schedule H1 register";
            case "narcotics" -> "Narcotics / Schedule X register";
            default -> throw new NotFoundException("Register not found");
        };
        audit.record(me.hospitalId(), me.userId(), "CONTROLLED_REGISTER_PRINTED", "MEDICINE", medicineId,
                what + " " + ym.format(MONTH));
    }

    // ------------------------------------------------------------------ narcotics and Schedule X register

    @Transactional(readOnly = true)
    public Ledger ledger(UUID medicineId, String month) {
        UUID h = CurrentUser.get().hospitalId();
        Map<String, Object> med = requireLedgerMedicine(h, medicineId);
        YearMonth ym = month(month);
        Instant from = IndiaTime.startOf(ym.atDay(1));
        Instant to = IndiaTime.startOf(ym.plusMonths(1).atDay(1));
        Integer opening = jdbc.queryForObject("""
                SELECT COALESCE(sum(m.change), 0) FROM stock_movements m JOIN medicine_batches b ON b.id = m.batch_id
                WHERE m.hospital_id = ? AND b.medicine_id = ? AND m.created_at < ?
                """, Integer.class, h, medicineId, Db.ts(from));
        List<Map<String, Object>> moves = jdbc.queryForList("""
                SELECT m.id, m.change, m.reason, m.note, m.created_at, b.batch_number, b.supplier, u.full_name AS by_name,
                       s.sale_number, s.admission_id, ad.admission_number,
                       COALESCE(p.first_name || ' ' || p.last_name, s.customer_name) AS patient_name, p.uhid,
                       COALESCE(s.prescriber_name, dc.full_name, da.full_name) AS prescriber_name,
                       d.reason AS destroy_reason, d.details AS destroy_details, d.witness1_name, d.witness1_designation,
                       d.witness2_name, d.witness2_designation
                FROM stock_movements m
                JOIN medicine_batches b ON b.id = m.batch_id
                LEFT JOIN user_accounts u ON u.id = m.created_by
                LEFT JOIN pharmacy_sales s ON m.reason = 'SALE' AND s.id = m.reference_id AND s.hospital_id = m.hospital_id
                LEFT JOIN patients p ON p.id = s.patient_id
                LEFT JOIN admissions ad ON ad.id = s.admission_id
                LEFT JOIN doctors da ON da.id = ad.doctor_id
                LEFT JOIN consultations c ON c.id = s.consultation_id
                LEFT JOIN doctors dc ON dc.id = c.doctor_id
                LEFT JOIN controlled_destructions d ON m.reason = 'ADJUSTMENT' AND d.id = m.reference_id AND d.hospital_id = m.hospital_id
                WHERE m.hospital_id = ? AND b.medicine_id = ? AND m.created_at >= ? AND m.created_at < ?
                ORDER BY m.created_at, m.id
                """, h, medicineId, Db.ts(from), Db.ts(to));
        List<Map<String, Object>> counts = jdbc.queryForList("""
                SELECT k.counted_at, k.book_balance, k.counted_quantity, k.difference, k.note, k.witness_name, u.full_name AS by_name
                FROM controlled_counts k LEFT JOIN user_accounts u ON u.id = k.counted_by
                WHERE k.hospital_id = ? AND k.medicine_id = ? AND k.counted_at >= ? AND k.counted_at < ?
                ORDER BY k.counted_at
                """, h, medicineId, Db.ts(from), Db.ts(to));

        int balance = opening == null ? 0 : opening;
        int received = 0, sold = 0, ward = 0, destroyed = 0, adjusted = 0;
        List<LedgerEntry> entries = new ArrayList<>();
        int ci = 0;
        for (Map<String, Object> m : moves) {
            Instant at = ((java.sql.Timestamp) m.get("created_at")).toInstant();
            while (ci < counts.size() && !((java.sql.Timestamp) counts.get(ci).get("counted_at")).toInstant().isAfter(at)) {
                entries.add(countEntry(counts.get(ci++), balance));
            }
            int change = ((Number) m.get("change")).intValue();
            balance += change;
            String reason = (String) m.get("reason");
            String batch = (String) m.get("batch_number");
            String by = (String) m.get("by_name");
            if ("RECEIPT".equals(reason)) {
                received += change;
                String supplier = (String) m.get("supplier");
                entries.add(new LedgerEntry(at, "RECEIVED", "Received" + (supplier == null ? "" : " from " + supplier), null, batch,
                        change, 0, 0, 0, balance, by, null, null));
            } else if ("SALE".equals(reason)) {
                boolean toWard = m.get("admission_id") != null;
                if (toWard) ward -= change; else sold -= change;
                String patient = (String) m.get("patient_name");
                String uhid = (String) m.get("uhid");
                String doctor = (String) m.get("prescriber_name");
                String text = (toWard ? "Issued to ward for " : "Sold to ") + (patient == null ? "—" : patient)
                        + (uhid == null ? "" : " (" + uhid + ")")
                        + (toWard && m.get("admission_number") != null ? ", admission " + m.get("admission_number") : "")
                        + (doctor == null ? "" : ", prescribed by " + doctor);
                entries.add(new LedgerEntry(at, toWard ? "WARD_ISSUE" : "SOLD", text, (String) m.get("sale_number"), batch,
                        0, -change, 0, 0, balance, by, null, null));
            } else if (m.get("destroy_reason") != null) {
                destroyed -= change;
                String text = "Destroyed (" + destroyLabel((String) m.get("destroy_reason")) + "): " + m.get("destroy_details")
                        + ". Witnesses: " + m.get("witness1_name") + " (" + m.get("witness1_designation") + "), "
                        + m.get("witness2_name") + " (" + m.get("witness2_designation") + ")";
                entries.add(new LedgerEntry(at, "DESTROYED", text, null, batch, 0, 0, -change, 0, balance, by, null, null));
            } else {
                adjusted += change;
                entries.add(new LedgerEntry(at, "ADJUSTED", "Stock adjustment" + (m.get("note") == null ? "" : ": " + m.get("note")),
                        null, batch, 0, 0, 0, change, balance, by, null, null));
            }
        }
        while (ci < counts.size()) {
            entries.add(countEntry(counts.get(ci++), balance));
        }

        // Day by day: opening, movements and closing on each day that had any.
        List<LedgerDay> days = new ArrayList<>();
        Map<LocalDate, int[]> byDay = new LinkedHashMap<>();
        for (LedgerEntry e : entries) {
            if ("COUNT".equals(e.kind())) continue;
            int[] d = byDay.computeIfAbsent(IndiaTime.dateOf(e.at()), k -> new int[5]);
            d[0] += e.received();
            d[1] += e.issued();
            d[2] += e.destroyed();
            d[3] += e.adjusted();
            d[4] = e.balance();
        }
        int running = opening == null ? 0 : opening;
        for (Map.Entry<LocalDate, int[]> d : byDay.entrySet()) {
            int[] v = d.getValue();
            days.add(new LedgerDay(d.getKey(), running, v[0], v[1], v[2], v[3], v[4]));
            running = v[4];
        }

        Integer now = jdbc.queryForObject("SELECT COALESCE(sum(quantity), 0) FROM medicine_batches WHERE hospital_id = ? AND medicine_id = ?",
                Integer.class, h, medicineId);
        LocalDate today = IndiaTime.today();
        List<BatchBalance> batches = jdbc.query("""
                SELECT id, batch_number, expiry_date, quantity FROM medicine_batches
                WHERE hospital_id = ? AND medicine_id = ? AND quantity > 0 ORDER BY expiry_date
                """, (rs, i) -> new BatchBalance(Db.uuid(rs, "id"), rs.getString("batch_number"), Db.date(rs, "expiry_date"),
                rs.getInt("quantity"), !Db.date(rs, "expiry_date").isAfter(today)), h, medicineId);
        String hospitalName = jdbc.queryForObject("SELECT name FROM hospitals WHERE id = ?", String.class, h);
        return new Ledger(medicineId, PharmacyService.display((String) med.get("name"), (String) med.get("strength"),
                (String) med.get("form")), (String) med.get("schedule"), ym.format(MONTH), opening == null ? 0 : opening,
                received, sold, ward, destroyed, adjusted, balance, now == null ? 0 : now, days, entries, batches,
                hospitalName, rules.hospitalAddress(h));
    }

    private static LedgerEntry countEntry(Map<String, Object> k, int balance) {
        int diff = ((Number) k.get("difference")).intValue();
        String text = "Physical count: " + k.get("counted_quantity") + " counted against " + k.get("book_balance") + " in the book"
                + (diff == 0 ? ", no difference" : ", difference " + (diff > 0 ? "+" : "") + diff)
                + (k.get("note") == null ? "" : ". " + k.get("note"))
                + (k.get("witness_name") == null ? "" : ". Witness: " + k.get("witness_name"));
        return new LedgerEntry(((java.sql.Timestamp) k.get("counted_at")).toInstant(), "COUNT", text, null, null, 0, 0, 0, 0,
                balance, (String) k.get("by_name"), ((Number) k.get("counted_quantity")).intValue(), diff);
    }

    static String destroyLabel(String reason) {
        return switch (reason) {
            case "EXPIRED" -> "expired";
            case "DAMAGED" -> "broken or damaged";
            case "SPOILT" -> "spoilt or contaminated";
            default -> "other";
        };
    }

    /** Expired or broken narcotic stock destroyed before two witnesses. Takes it out of stock at once. */
    @Transactional
    public Ledger destroy(DestructionRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireLedgerMedicine(h, r.medicineId());
        if (r.witness1Name().trim().equalsIgnoreCase(r.witness2Name().trim())) {
            throw new BadRequestException("The two witnesses must be two different people");
        }
        // Same lock order as a sale: every batch of the medicine, by id.
        jdbc.queryForList("SELECT id FROM medicine_batches WHERE hospital_id = ? AND medicine_id = ? ORDER BY id FOR UPDATE",
                UUID.class, h, r.medicineId());
        List<Map<String, Object>> batch = jdbc.queryForList(
                "SELECT batch_number, quantity FROM medicine_batches WHERE id = ? AND hospital_id = ? AND medicine_id = ?",
                r.batchId(), h, r.medicineId());
        if (batch.isEmpty()) {
            throw new NotFoundException("Batch not found for this medicine");
        }
        int inBatch = ((Number) batch.get(0).get("quantity")).intValue();
        if (r.quantity() > inBatch) {
            throw new BadRequestException("Batch " + batch.get(0).get("batch_number") + " has only " + inBatch
                    + " in stock. Check the quantity being destroyed.");
        }
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO controlled_destructions (id, hospital_id, medicine_id, batch_id, quantity, reason, details,
                    witness1_name, witness1_designation, witness2_name, witness2_designation, destroyed_at, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, r.medicineId(), r.batchId(), r.quantity(), r.reason(), r.details().trim(), r.witness1Name().trim(),
                r.witness1Designation().trim(), r.witness2Name().trim(), r.witness2Designation().trim(), Db.ts(now), me.userId(),
                Db.ts(now));
        jdbc.update("UPDATE medicine_batches SET quantity = quantity - ?, version = version + 1 WHERE id = ? AND hospital_id = ?",
                r.quantity(), r.batchId(), h);
        jdbc.update("""
                INSERT INTO stock_movements (id, hospital_id, batch_id, change, reason, reference_id, note, created_by, created_at)
                VALUES (?, ?, ?, ?, 'ADJUSTMENT', ?, ?, ?, ?)
                """, UUID.randomUUID(), h, r.batchId(), -r.quantity(), id, "Destroyed: " + destroyLabel(r.reason()), me.userId(),
                Db.ts(now));
        audit.record(h, me.userId(), "CONTROLLED_DRUG_DESTROYED", "MEDICINE", r.medicineId(),
                batch.get(0).get("batch_number") + " x" + r.quantity() + " (" + r.reason() + "), witnesses " + r.witness1Name().trim()
                        + " and " + r.witness2Name().trim());
        return ledger(r.medicineId(), YearMonth.from(IndiaTime.today()).format(MONTH));
    }

    /** A physical count against the book balance. Any difference is recorded with a note; stock is not changed. */
    @Transactional
    public CountView count(CountRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireLedgerMedicine(h, r.medicineId());
        jdbc.queryForList("SELECT id FROM medicine_batches WHERE hospital_id = ? AND medicine_id = ? ORDER BY id FOR UPDATE",
                UUID.class, h, r.medicineId());
        Integer book = jdbc.queryForObject("SELECT COALESCE(sum(quantity), 0) FROM medicine_batches WHERE hospital_id = ? AND medicine_id = ?",
                Integer.class, h, r.medicineId());
        int bookBalance = book == null ? 0 : book;
        int difference = r.countedQuantity() - bookBalance;
        String note = r.note() == null || r.note().isBlank() ? null : r.note().trim();
        if (difference != 0 && note == null) {
            throw new BadRequestException("The count differs from the book by " + (difference > 0 ? "+" : "") + difference
                    + ". Write what was found and who was told, then save the count.");
        }
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO controlled_counts (id, hospital_id, medicine_id, counted_at, book_balance, counted_quantity, difference,
                    note, witness_name, counted_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, r.medicineId(), Db.ts(now), bookBalance, r.countedQuantity(), difference, note,
                r.witnessName() == null || r.witnessName().isBlank() ? null : r.witnessName().trim(), me.userId(), Db.ts(now));
        audit.record(h, me.userId(), "CONTROLLED_DRUG_COUNTED", "MEDICINE", r.medicineId(),
                "Counted " + r.countedQuantity() + ", book " + bookBalance + ", difference " + difference);
        return new CountView(id, r.medicineId(), now, bookBalance, r.countedQuantity(), difference, note, r.witnessName(),
                me.fullName());
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> requireLedgerMedicine(UUID h, UUID medicineId) {
        List<Map<String, Object>> med = jdbc.queryForList(
                "SELECT name, strength, form, schedule FROM medicines WHERE id = ? AND hospital_id = ?", medicineId, h);
        if (med.isEmpty()) {
            throw new NotFoundException("Medicine not found");
        }
        if (!ControlledDrugRules.strict((String) med.get(0).get("schedule"))) {
            throw new BadRequestException("This register is kept for narcotic and Schedule X medicines only. Set the medicine's schedule first.");
        }
        return med.get(0);
    }

    private void recordExport(String action, UUID entityId, String detail) {
        CurrentUser me = CurrentUser.get();
        audit.record(me.hospitalId(), me.userId(), action, "MEDICINE", entityId, detail);
    }

    /** "2026-12" to a month; empty means this month. Only months from 2000 to next year make sense here. */
    static YearMonth month(String month) {
        YearMonth ym;
        if (month == null || month.isBlank()) {
            ym = YearMonth.from(IndiaTime.today());
        } else {
            try {
                ym = YearMonth.parse(month.trim(), MONTH);
            } catch (java.time.format.DateTimeParseException e) {
                throw new BadRequestException("Month must be written as YYYY-MM, for example 2026-12");
            }
        }
        if (ym.getYear() < 2000 || ym.isAfter(YearMonth.from(IndiaTime.today()).plusMonths(1))) {
            throw new BadRequestException("Choose a month from 2000 up to this month");
        }
        return ym;
    }
}
