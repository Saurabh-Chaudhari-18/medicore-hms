package com.medicore.hms.demo;

import com.medicore.hms.bmw.BmwService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.identity.Role;
import com.medicore.hms.ipd.IpdService;
import com.medicore.hms.pharmacy.ControlledDrugRules;
import com.medicore.hms.pharmacy.PharmacyService;
import com.medicore.hms.pharmacy.PharmacyService.SaleLineRequest;
import com.medicore.hms.store.StoreService;
import com.medicore.hms.store.StoreService.IssueLine;
import com.medicore.hms.store.StoreService.IssueRequest;
import com.medicore.hms.store.StoreService.ReceiptLine;
import com.medicore.hms.store.StoreService.ReceiptRequest;
import com.medicore.hms.tenant.Hospital;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Demo data for the stores round, all synthetic: medicine schedules (marked as suggestions for the pharmacist to
 * confirm), a few added controlled medicines, three months of Schedule H1 sales, narcotics received, issued to the
 * wards, destroyed and counted; the OT and ward consumables store with invoices, transfers and issues; and daily
 * biomedical waste weights with CBWTF handovers. Each part is added only if that part is still empty.
 */
@Component
@Profile("demo")
public class DemoStores {

    private static final Logger log = LoggerFactory.getLogger(DemoStores.class);

    /** name | form | strength | schedule | mrp (₹ per unit). Added to the catalogue if missing. */
    static final List<String> ADDED_MEDICINES = List.of(
            "Alprazolam|TABLET|0.25 mg|H1|2.10",
            "Zolpidem|TABLET|5 mg|H1|6.50",
            "Ceftriaxone|INJECTION|1 g|H1|48.00",
            "Midazolam|INJECTION|1 mg/ml|H1|22.00",
            "Morphine|INJECTION|10 mg/ml|NARCOTIC|38.00",
            "Pethidine|INJECTION|50 mg/ml|NARCOTIC|30.00",
            "Fentanyl|INJECTION|50 mcg/ml|NARCOTIC|45.00");

    /** Suggested schedules for medicines already in the catalogue (name | strength or * | schedule). */
    static final List<String> SUGGESTED = List.of(
            "Cefixime|*|H1", "Cefpodoxime|*|H1", "Levofloxacin|*|H1", "Tramadol|*|H1",
            "Amoxicillin|*|H", "Amoxicillin + Clavulanic acid|*|H", "Azithromycin|*|H", "Cefuroxime|*|H",
            "Ciprofloxacin|500 mg|H", "Ofloxacin|*|H", "Doxycycline|*|H", "Metronidazole|*|H", "Fluconazole|*|H",
            "Prednisolone|*|H", "Methylprednisolone|*|H", "Pregabalin|*|H", "Amitriptyline|*|H", "Insulin glargine|*|H",
            "Glimepiride|*|H", "Telmisartan|*|H", "Amlodipine|*|H", "Clopidogrel|*|H");

    /** Outside doctors whose prescriptions come to the counter (fictional names and numbers). */
    static final List<String[]> OUTSIDE_DOCTORS = List.of(
            new String[]{"Dr. Mangesh Wani", "Wani Clinic, Main Road, Chopda", "MMC 2009/04/1873"},
            new String[]{"Dr. Swati Deshmukh", "Shree Clinic, Station Road, Amalner", "MMC 2014/07/2631"},
            new String[]{"Dr. Anil Sonar", "Sonar Hospital, Navi Peth, Jalgaon", "MMC 2002/11/0952"},
            new String[]{"Dr. Kiran Bhole", "Bhole Nursing Home, Yawal", "MMC 2011/03/4410"},
            new String[]{"Dr. Rahul Marathe", "Marathe Clinic, Dharangaon", "MMC 2017/09/5128"});

    /** name | category | unit | reorder level | billable price (blank = not billable) | unit cost. */
    static final List<String> STORE_ITEMS = List.of(
            "Surgical gloves, sterile, size 6.5|GLOVES|pair|100|25|14",
            "Surgical gloves, sterile, size 7|GLOVES|pair|150|25|14",
            "Surgical gloves, sterile, size 7.5|GLOVES|pair|100|25|14",
            "Examination gloves, nitrile, medium|GLOVES|pair|400||3.20",
            "Disposable syringe 2 ml|SYRINGES|piece|300|6|2.40",
            "Disposable syringe 5 ml|SYRINGES|piece|300|8|3.10",
            "Disposable syringe 10 ml|SYRINGES|piece|150|12|4.60",
            "Insulin syringe 1 ml|SYRINGES|piece|100|10|3.90",
            "IV cannula 18G|IV|piece|50|95|38",
            "IV cannula 20G|IV|piece|80|90|36",
            "IV cannula 22G|IV|piece|80|90|36",
            "IV cannula 24G (paediatric)|IV|piece|40|110|44",
            "IV infusion set|IV|piece|120|45|17",
            "Paediatric microdrip set|IV|piece|30|75|29",
            "Blood transfusion set|IV|piece|20|120|48",
            "Three-way stopcock|IV|piece|50|40|15",
            "Absorbable suture, polyglactin 1-0|SUTURES|packet|24|450|210",
            "Absorbable suture, polyglactin 2-0|SUTURES|packet|24|420|195",
            "Non-absorbable suture, silk 2-0|SUTURES|packet|24|180|72",
            "Nylon suture 3-0, cutting|SUTURES|packet|24|160|66",
            "Foley catheter 14 Fr|CATHETERS|piece|20|120|45",
            "Foley catheter 16 Fr|CATHETERS|piece|20|120|45",
            "Urine collection bag 2 litre|CATHETERS|piece|30|60|22",
            "Ryles tube 16 Fr|CATHETERS|piece|15|55|19",
            "Suction catheter 12 Fr|CATHETERS|piece|30|30|10",
            "Gauze swab 10 x 10 cm (pack of 10)|DRESSINGS|pack|60||18",
            "Gauze roll 1 metre|DRESSINGS|roll|40||32",
            "Cotton roll 500 g|DRESSINGS|roll|20||145",
            "Adhesive plaster 7.5 cm|DRESSINGS|roll|20||68",
            "Crepe bandage 10 cm|DRESSINGS|roll|20|95|38",
            "Surgical mask, 3-ply|MASKS_GOWNS|piece|500||1.60",
            "N95 mask|MASKS_GOWNS|piece|50||22",
            "Disposable surgeon's gown, sterile|MASKS_GOWNS|piece|30|250|110",
            "Disposable cap|MASKS_GOWNS|piece|200||1.20",
            "Sterile drape sheet 120 x 150 cm|DRAPES|piece|30||65",
            "Laparotomy drape kit|DRAPES|kit|10|650|280",
            "ECG electrodes (pack of 3)|OTHER|pack|30|45|15",
            "Spinal needle 25G|OTHER|piece|20|140|55");

    private final JdbcTemplate jdbc;
    private final PharmacyService pharmacy;
    private final ControlledDrugRules controlled;
    private final StoreService store;
    private final BmwService bmw;
    private final IpdService ipd;

    public DemoStores(JdbcTemplate jdbc, PharmacyService pharmacy, ControlledDrugRules controlled, StoreService store,
                      BmwService bmw, IpdService ipd) {
        this.jdbc = jdbc;
        this.pharmacy = pharmacy;
        this.controlled = controlled;
        this.store = store;
        this.bmw = bmw;
        this.ipd = ipd;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        Random r = new Random(hospital.getCode().hashCode() * 41L + 11);
        UUID pharmacist = user(h, "pharmacy@patilhospital.demo");
        UUID nurse = user(h, "nurse@patilhospital.demo");
        UUID admin = user(h, "admin@patilhospital.demo");
        if (pharmacist == null || nurse == null || admin == null) {
            return;
        }
        controlledDrugs(h, r, pharmacist);
        consumables(h, r, pharmacist, nurse);
        waste(h, r, nurse, admin);
    }

    // ================================================================== controlled drugs

    private void controlledDrugs(UUID h, Random r, UUID pharmacist) {
        if (count("SELECT count(*) FROM medicines WHERE hospital_id = ? AND schedule <> 'NONE'", h) > 0) {
            return;
        }
        LocalDate today = IndiaTime.today();
        Instant now = Instant.now();
        Map<String, UUID> added = new HashMap<>();
        for (String row : ADDED_MEDICINES) {
            String[] p = row.split("\\|");
            List<UUID> existing = jdbc.queryForList("SELECT id FROM medicines WHERE hospital_id = ? AND lower(name) = lower(?) AND strength = ?",
                    UUID.class, h, p[0], p[2]);
            UUID id = existing.isEmpty() ? UUID.randomUUID() : existing.get(0);
            if (existing.isEmpty()) {
                jdbc.update("""
                        INSERT INTO medicines (id, hospital_id, name, form, strength, active, mrp, reorder_level, gst_rate, gst_sample)
                        VALUES (?, ?, ?, ?, ?, TRUE, ?, ?, 5, TRUE)
                        """, id, h, p[0], p[1], p[2], new BigDecimal(p[4]), "TABLET".equals(p[1]) ? 60 : 20);
            }
            jdbc.update("UPDATE medicines SET schedule = ? WHERE id = ?", p[3], id);
            added.put(p[0], id);
        }
        for (String row : SUGGESTED) {
            String[] p = row.split("\\|");
            if ("*".equals(p[1])) {
                jdbc.update("UPDATE medicines SET schedule = ? WHERE hospital_id = ? AND name = ?", p[2], h, p[0]);
            } else {
                jdbc.update("UPDATE medicines SET schedule = ? WHERE hospital_id = ? AND name = ? AND strength = ?", p[2], h, p[0], p[1]);
            }
        }
        // The narcotics were checked by the pharmacist when they were first stocked; the rest wait for confirmation.
        jdbc.update("""
                UPDATE medicines SET schedule_confirmed = TRUE, schedule_set_by = ?, schedule_set_at = ?
                WHERE hospital_id = ? AND schedule = 'NARCOTIC'
                """, pharmacist, Db.ts(now.minus(Duration.ofDays(120))), h);
        // Sales made before the schedules existed take the schedule their medicine has now.
        jdbc.update("""
                UPDATE pharmacy_sale_lines l SET schedule = m.schedule FROM medicines m
                WHERE m.id = l.medicine_id AND l.hospital_id = ? AND l.schedule = 'NONE' AND m.schedule <> 'NONE'
                """, h);

        // Stock of the added medicines: a first supply 110 days ago and a second 45 days ago.
        Instant first = now.minus(Duration.ofDays(110)).minus(Duration.ofHours(3));
        Instant second = now.minus(Duration.ofDays(45)).minus(Duration.ofHours(5));
        String distributor = "Jalgaon Medical Distributors";
        receive(h, added.get("Alprazolam"), "ALP5521", today.plusMonths(14), 300, "2.10", distributor, pharmacist, first);
        receive(h, added.get("Zolpidem"), "ZOL2207", today.plusMonths(11), 200, "6.50", distributor, pharmacist, first);
        receive(h, added.get("Ceftriaxone"), "CTX8840", today.plusMonths(9), 150, "48.00", "Khandesh Healthcare Supplies", pharmacist, first);
        receive(h, added.get("Ceftriaxone"), "CTX9013", today.plusMonths(16), 150, "48.00", "Khandesh Healthcare Supplies", pharmacist, second);
        receive(h, added.get("Midazolam"), "MDZ3310", today.plusMonths(13), 40, "22.00", distributor, pharmacist, first);
        // Narcotics come from one licensed distributor, against the hospital's narcotics licence.
        String narcotics = "Tapi Medicos Wholesale (narcotics licence)";
        UUID morphine = added.get("Morphine"), pethidine = added.get("Pethidine"), fentanyl = added.get("Fentanyl");
        // An old morphine batch that ran out of date 20 days ago: what is left is destroyed before witnesses.
        UUID oldMorphine = receive(h, morphine, "MOR1187", today.minusDays(20), 25, "36.00", narcotics, pharmacist,
                now.minus(Duration.ofDays(300)));
        receive(h, morphine, "MOR1342", today.plusMonths(10), 50, "38.00", narcotics, pharmacist, first);
        receive(h, morphine, "MOR1409", today.plusMonths(19), 25, "38.00", narcotics, pharmacist, second);
        receive(h, pethidine, "PTD0731", today.plusMonths(8), 30, "30.00", narcotics, pharmacist, first);
        receive(h, fentanyl, "FNT2264", today.plusMonths(12), 50, "45.00", narcotics, pharmacist, first);
        receive(h, fentanyl, "FNT2390", today.plusMonths(21), 30, "45.00", narcotics, pharmacist, second);

        int h1 = h1Sales(h, r, pharmacist, today);
        int ward = narcoticIssues(h, r, pharmacist, today, morphine, pethidine, fentanyl);
        // The expired morphine batch, destroyed 15 days ago before two witnesses.
        destroyExpired(h, morphine, oldMorphine, pharmacist, now.minus(Duration.ofDays(15)).minus(Duration.ofHours(2)));
        int counts = monthlyCounts(h, pharmacist, List.of(morphine, pethidine, fentanyl), today);
        log.info("Demo stores: medicine schedules set, {} H1 sales, {} narcotic ward issues, {} narcotic counts", h1, ward, counts);
    }

    private UUID receive(UUID h, UUID medicineId, String batch, LocalDate expiry, int qty, String mrp, String supplier,
                         UUID user, Instant at) {
        BigDecimal price = new BigDecimal(mrp);
        return pharmacy.receiveBatch(h, medicineId, batch, expiry, qty, price,
                price.multiply(new BigDecimal("0.70")).setScale(2, RoundingMode.HALF_UP), supplier, user, at);
    }

    /** Counter sales against outside prescriptions and OPD sales of H1 medicines, from 100 days ago up to a week ago. */
    private int h1Sales(UUID h, Random r, UUID pharmacist, LocalDate today) {
        List<Map<String, Object>> meds = jdbc.queryForList("""
                SELECT m.id, m.name, m.form, (SELECT min(b.received_at) FROM medicine_batches b WHERE b.medicine_id = m.id) AS first_stock
                FROM medicines m WHERE m.hospital_id = ? AND m.schedule = 'H1' AND m.form IN ('TABLET', 'CAPSULE', 'SYRUP')
                ORDER BY m.name, m.strength
                """, h);
        List<Map<String, Object>> patients = jdbc.queryForList("""
                SELECT id FROM patients WHERE hospital_id = ? AND (address IS NOT NULL OR city IS NOT NULL) AND date_of_birth < ? ORDER BY created_at LIMIT 400
                """, h, today.minusYears(18));
        if (meds.isEmpty() || patients.isEmpty()) return 0;
        int sold = 0;
        for (int back = 100; back >= 8; back--) {
            LocalDate day = today.minusDays(back);
            int n = r.nextInt(100) < 70 ? 1 + r.nextInt(2) : 0;
            for (int k = 0; k < n; k++) {
                Instant at = day.atTime(LocalTime.of(10 + r.nextInt(10), r.nextInt(60))).atZone(IndiaTime.ZONE).toInstant();
                Map<String, Object> m = meds.get(r.nextInt(meds.size()));
                Instant firstStock = toInstant(m.get("first_stock"));
                if (firstStock == null || !at.isAfter(firstStock.plus(Duration.ofHours(2)))) continue;
                String name = (String) m.get("name");
                int qty = "SYRUP".equals(m.get("form")) ? 1 : name.startsWith("Alprazolam") || name.startsWith("Zolpidem")
                        ? 10 + 5 * r.nextInt(3) : name.startsWith("Tramadol") ? 10 : 6 + 4 * r.nextInt(3);
                Integer stock = jdbc.queryForObject("""
                        SELECT COALESCE(sum(quantity), 0) FROM medicine_batches WHERE medicine_id = ? AND expiry_date > ?
                        """, Integer.class, m.get("id"), day);
                if (stock == null || stock < qty + 40) continue;
                UUID patientId = (UUID) patients.get(r.nextInt(patients.size())).get("id");
                // Two in five come with this hospital's OPD prescription that day; the rest from outside doctors.
                UUID consultation = null;
                if (r.nextInt(5) < 2) {
                    List<Map<String, Object>> c = jdbc.queryForList("""
                            SELECT id, patient_id, finalized_at FROM consultations WHERE hospital_id = ? AND status = 'FINALIZED'
                              AND finalized_at >= ? AND finalized_at < ? ORDER BY finalized_at LIMIT 1 OFFSET ?
                            """, h, Db.ts(IndiaTime.startOf(day)), Db.ts(IndiaTime.startOf(day.plusDays(1))), r.nextInt(6));
                    if (!c.isEmpty()) {
                        consultation = (UUID) c.get(0).get("id");
                        patientId = (UUID) c.get(0).get("patient_id");
                        at = toInstant(c.get(0).get("finalized_at")).plus(Duration.ofMinutes(10 + r.nextInt(25)));
                    }
                }
                List<SaleLineRequest> lines = List.of(new SaleLineRequest((UUID) m.get("id"), qty));
                String[] doctor = OUTSIDE_DOCTORS.get(r.nextInt(OUTSIDE_DOCTORS.size()));
                ControlledDrugRules.Prescription rx = controlled.check(h, consultation, null, patientId, lines,
                        doctor[0], doctor[1], doctor[2], null);
                UUID saleId = pharmacy.createSale(h, patientId, null, consultation, null, lines, r.nextInt(100) < 60 ? "UPI" : "CASH",
                        null, "demo-h1-" + back + "-" + k, pharmacist, at);
                controlled.recordPrescription(h, saleId, rx);
                sold++;
            }
        }
        return sold;
    }

    /**
     * Morphine, pethidine and fentanyl issued to inpatients: past stays (the bill already settled at discharge takes
     * the charge and the final payment grows by the same amount) and patients in a bed now.
     */
    private int narcoticIssues(UUID h, Random r, UUID pharmacist, LocalDate today, UUID morphine, UUID pethidine, UUID fentanyl) {
        Instant now = Instant.now();
        List<Map<String, Object>> past = jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.admitted_at, a.discharged_at FROM admissions a JOIN patients p ON p.id = a.patient_id
                WHERE a.hospital_id = ? AND a.status = 'DISCHARGED' AND a.discharged_at BETWEEN ? AND ?
                  AND a.admitted_at > ? AND p.date_of_birth < ?
                  AND NOT EXISTS (SELECT 1 FROM admission_payers ap WHERE ap.admission_id = a.id AND ap.payer_type <> 'SELF')
                  AND EXISTS (SELECT 1 FROM ipd_payments p WHERE p.admission_id = a.id AND p.kind = 'PAYMENT')
                ORDER BY a.admitted_at
                """, h, Db.ts(now.minus(Duration.ofDays(100))), Db.ts(now.minus(Duration.ofDays(8))),
                Db.ts(now.minus(Duration.ofDays(108))), today.minusYears(16));
        int issued = 0;
        int i = 0;
        for (Map<String, Object> a : past) {
            if (i++ % 3 != 0) continue;
            Instant admitted = toInstant(a.get("admitted_at"));
            Instant discharged = toInstant(a.get("discharged_at"));
            UUID med = switch (r.nextInt(3)) { case 0 -> morphine; case 1 -> pethidine; default -> fentanyl; };
            int qty = 1 + r.nextInt(3);
            Instant at = admitted.plus(Duration.ofHours(2 + r.nextInt(20)));
            if (!at.isBefore(discharged.minus(Duration.ofHours(2)))) continue;
            if (!inStock(h, med, qty, IndiaTime.dateOf(at), at)) continue;
            UUID admissionId = (UUID) a.get("id");
            BigDecimal total = issueToWard(h, admissionId, (UUID) a.get("patient_id"), med, qty, pharmacist, at, "demo-ndps-" + admissionId);
            // Keep the settled bill settled: the final payment at discharge covers the extra charge.
            jdbc.update("""
                    UPDATE ipd_payments SET amount = amount + ? WHERE id = (SELECT id FROM ipd_payments WHERE admission_id = ? AND kind = 'PAYMENT'
                        ORDER BY received_at DESC LIMIT 1)
                    """, total, admissionId);
            issued++;
        }
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.admitted_at FROM admissions a JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                JOIN patients p ON p.id = a.patient_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' AND p.date_of_birth < ?
                ORDER BY (w.ward_type = 'ICU') DESC, a.admitted_at LIMIT 3
                """, h, today.minusYears(16))) {
            Instant at = toInstant(a.get("admitted_at")).plus(Duration.ofHours(3));
            if (at.isAfter(now.minus(Duration.ofMinutes(30)))) at = now.minus(Duration.ofMinutes(30));
            UUID med = issued % 2 == 0 ? morphine : fentanyl;
            if (!inStock(h, med, 2, IndiaTime.dateOf(at), at)) continue;
            issueToWard(h, (UUID) a.get("id"), (UUID) a.get("patient_id"), med, 2, pharmacist, at, "demo-ndps-" + a.get("id"));
            issued++;
        }
        return issued;
    }

    private boolean inStock(UUID h, UUID medicineId, int qty, LocalDate day, Instant at) {
        Integer n = jdbc.queryForObject("""
                SELECT COALESCE(sum(quantity), 0) FROM medicine_batches WHERE hospital_id = ? AND medicine_id = ? AND expiry_date > ?
                  AND received_at < ?
                """, Integer.class, h, medicineId, day, Db.ts(at));
        return n != null && n >= qty + 2;
    }

    private BigDecimal issueToWard(UUID h, UUID admissionId, UUID patientId, UUID medicineId, int qty, UUID pharmacist,
                                   Instant at, String key) {
        List<SaleLineRequest> lines = List.of(new SaleLineRequest(medicineId, qty));
        ControlledDrugRules.Prescription rx = controlled.check(h, null, admissionId, patientId, lines, null, null, null, null);
        UUID saleId = pharmacy.createSale(h, patientId, null, null, admissionId, lines, null, null, key, pharmacist, at);
        controlled.recordPrescription(h, saleId, rx);
        Map<String, Object> s = jdbc.queryForMap("SELECT sale_number, total FROM pharmacy_sales WHERE id = ?", saleId);
        BigDecimal total = (BigDecimal) s.get("total");
        ipd.insertCharge(h, admissionId, "PHARMACY", "Pharmacy issue " + s.get("sale_number"), 1, total, saleId, pharmacist, at);
        return total;
    }

    private void destroyExpired(UUID h, UUID medicineId, UUID batchId, UUID pharmacist, Instant at) {
        Integer left = jdbc.queryForObject("SELECT quantity FROM medicine_batches WHERE id = ?", Integer.class, batchId);
        if (left == null || left == 0) return;
        destroy(h, medicineId, batchId, left, "EXPIRED", "Ampoules out of date; broken and emptied into the sink, glass into the blue box",
                pharmacist, at);
    }

    private void destroy(UUID h, UUID medicineId, UUID batchId, int quantity, String reason, String details, UUID pharmacist, Instant at) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO controlled_destructions (id, hospital_id, medicine_id, batch_id, quantity, reason, details,
                    witness1_name, witness1_designation, witness2_name, witness2_designation, destroyed_at, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'Rekha Patil', 'Nursing in-charge', 'Dr. Chandrakant Barela', 'Medical officer', ?, ?, ?)
                """, id, h, medicineId, batchId, quantity, reason, details, Db.ts(at), pharmacist, Db.ts(at));
        jdbc.update("UPDATE medicine_batches SET quantity = quantity - ? WHERE id = ?", quantity, batchId);
        jdbc.update("""
                INSERT INTO stock_movements (id, hospital_id, batch_id, change, reason, reference_id, note, created_by, created_at)
                VALUES (?, ?, ?, ?, 'ADJUSTMENT', ?, ?, ?, ?)
                """, UUID.randomUUID(), h, batchId, -quantity, id, "Destroyed: " + reason.toLowerCase(), pharmacist, Db.ts(at));
    }

    /** A physical count of each narcotic on the last day of each past month; one ampoule short once, explained. */
    private int monthlyCounts(UUID h, UUID pharmacist, List<UUID> medicines, LocalDate today) {
        int n = 0;
        for (int back = 3; back >= 1; back--) {
            LocalDate last = today.withDayOfMonth(1).minusMonths(back - 1).minusDays(1);
            Instant at = last.atTime(LocalTime.of(20, 15)).atZone(IndiaTime.ZONE).toInstant();
            for (UUID m : medicines) {
                Integer book = jdbc.queryForObject("""
                        SELECT COALESCE(sum(s.change), 0) FROM stock_movements s JOIN medicine_batches b ON b.id = s.batch_id
                        WHERE b.medicine_id = ? AND s.created_at <= ?
                        """, Integer.class, m, Db.ts(at));
                if (book == null || book == 0) continue;
                boolean short1 = back == 2 && m.equals(medicines.get(1));
                int counted = short1 ? book - 1 : book;
                jdbc.update("""
                        INSERT INTO controlled_counts (id, hospital_id, medicine_id, counted_at, book_balance, counted_quantity, difference,
                            note, witness_name, counted_by, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, m, Db.ts(at), book, counted, counted - book,
                        short1 ? "One ampoule broken in the ICU on night duty, not entered; reported to the medical superintendent" : null,
                        "Rekha Patil (nursing in-charge)", pharmacist, Db.ts(at));
                n++;
                if (short1) {
                    // The broken ampoule's remains were found and seen by two witnesses, so it is written off as destroyed.
                    List<UUID> batch = jdbc.queryForList("""
                            SELECT id FROM medicine_batches WHERE medicine_id = ? AND quantity > 0 ORDER BY expiry_date LIMIT 1
                            """, UUID.class, m);
                    if (!batch.isEmpty()) {
                        destroy(h, m, batch.get(0), 1, "DAMAGED", "Ampoule broken in the ICU on night duty; broken glass and label seen",
                                pharmacist, at.plus(Duration.ofMinutes(20)));
                    }
                }
            }
        }
        return n;
    }

    // ================================================================== consumables store

    private void consumables(UUID h, Random r, UUID pharmacist, UUID nurse) {
        if (count("SELECT count(*) FROM store_items WHERE hospital_id = ?", h) > 0) {
            return;
        }
        Instant now = Instant.now();
        LocalDate today = IndiaTime.today();
        Map<String, UUID> items = new HashMap<>();
        Map<String, BigDecimal> cost = new HashMap<>();
        for (String row : STORE_ITEMS) {
            String[] p = row.split("\\|", -1);
            UUID id = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO store_items (id, hospital_id, name, category, unit, reorder_level, billable, patient_price, active, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?)
                    """, id, h, p[0], p[1], p[2], Integer.parseInt(p[3]), !p[4].isEmpty(), p[4].isEmpty() ? null : new BigDecimal(p[4]),
                    Db.ts(now.minus(Duration.ofDays(120))));
            items.put(p[0], id);
            cost.put(p[0], new BigDecimal(p[5]));
        }
        // Three supplier invoices: 100, 60 and 25 days ago.
        String[][] suppliers = {{"Shree Surgicals, Jalgaon", "SS/2026/"}, {"Khandesh Surgical Agencies, Jalgaon", "KSA-"},
                {"Om Sai Surgical, Dhule", "OSS/"}};
        int[] daysBack = {100, 60, 25};
        int invoice = 0;
        for (int k = 0; k < 3; k++) {
            Instant at = now.minus(Duration.ofDays(daysBack[k])).minus(Duration.ofHours(4));
            List<ReceiptLine> lines = new ArrayList<>();
            for (String row : STORE_ITEMS) {
                String name = row.split("\\|")[0];
                int reorder = Integer.parseInt(row.split("\\|")[3]);
                // Not every item on every invoice; a few run low on purpose.
                if (k > 0 && r.nextInt(100) < 40) continue;
                boolean runsLow = name.contains("cannula 24G") || name.contains("Ryles") || name.contains("N95") || name.contains("size 7.5");
                // Fast movers (gloves, masks, syringes) come by the carton.
                int qty = runsLow ? Math.max(5, reorder / 2) : reorder >= 150 ? reorder * (6 + r.nextInt(3)) : reorder + 50 * (1 + r.nextInt(4));
                if (k > 0 && runsLow) continue;
                LocalDate expiry = name.contains("Cotton") || name.contains("plaster") || name.contains("Crepe") ? null
                        : today.plusMonths(8 + r.nextInt(30));
                // Slow movers kept in the main store: one batch close to expiry and one already out of date, for the alerts.
                if (k == 0 && (name.startsWith("Three-way stopcock") || name.startsWith("Blood transfusion set"))) {
                    expiry = today.plusDays(25 + r.nextInt(20));
                }
                if (k == 0 && name.startsWith("Paediatric microdrip")) {
                    expiry = today.minusDays(10);
                }
                String code = name.replaceAll("[^A-Za-z]", "").toUpperCase();
                lines.add(new ReceiptLine(items.get(name), code.substring(0, Math.min(3, code.length())) + (10000 + r.nextInt(89999)),
                        expiry, qty, cost.get(name)));
            }
            store.receiveAt(h, pharmacist, at, new ReceiptRequest(suppliers[k][0], suppliers[k][1] + (4100 + 37 * k + invoice++),
                    IndiaTime.dateOf(at).minusDays(2), lines));
        }

        List<Map<String, Object>> wards = jdbc.queryForList("SELECT id, name, ward_type FROM wards WHERE hospital_id = ? ORDER BY sort_order", h);
        String[] wardKit = {"Examination gloves, nitrile, medium", "Disposable syringe 2 ml", "Disposable syringe 5 ml",
                "IV cannula 20G", "IV cannula 22G", "IV infusion set", "Surgical mask, 3-ply", "Gauze swab 10 x 10 cm (pack of 10)",
                "Urine collection bag 2 litre", "Foley catheter 16 Fr", "Adhesive plaster 7.5 cm"};
        String[] otKit = {"Surgical gloves, sterile, size 6.5", "Surgical gloves, sterile, size 7", "Surgical gloves, sterile, size 7.5",
                "Absorbable suture, polyglactin 1-0", "Absorbable suture, polyglactin 2-0", "Non-absorbable suture, silk 2-0",
                "Nylon suture 3-0, cutting", "Disposable surgeon's gown, sterile", "Disposable cap", "Sterile drape sheet 120 x 150 cm",
                "Laparotomy drape kit", "Spinal needle 25G", "Gauze roll 1 metre", "Foley catheter 14 Fr"};
        int transfers = 0, uses = 0, patientIssues = 0, surgeryIssues = 0;
        // Weekly top-up of each ward cupboard and the theatre store, then the week's general ward use.
        for (int week = 13; week >= 0; week--) {
            Instant at = now.minus(Duration.ofDays(week * 7L + 3)).minus(Duration.ofHours(r.nextInt(5)));
            if (at.isBefore(now.minus(Duration.ofDays(99)))) continue;
            for (Map<String, Object> w : wards) {
                List<IssueLine> lines = new ArrayList<>();
                for (String name : wardKit) {
                    if (r.nextInt(100) < 35) continue;
                    lines.add(new IssueLine(items.get(name), name.contains("gloves") || name.contains("mask") ? 20 + 10 * r.nextInt(3)
                            : name.contains("syringe") ? 15 + 5 * r.nextInt(3) : 2 + r.nextInt(4)));
                }
                if (tryIssue(h, pharmacist, Role.PHARMACIST, at, new IssueRequest("TO_WARD", "MAIN", null, (UUID) w.get("id"), null, null,
                        lines, "Weekly ward indent", "demo-store-ward-" + week + "-" + w.get("id")))) transfers++;
                // General use on the ward later in the week (gloves, masks, syringes): what the indent was for.
                List<IssueLine> used = new ArrayList<>();
                for (IssueLine l : lines) {
                    String name = nameOf(items, l.itemId());
                    if (name.contains("gloves") || name.contains("mask") || name.contains("syringe") || name.contains("Gauze")) {
                        used.add(new IssueLine(l.itemId(), Math.max(1, l.quantity() * (60 + r.nextInt(30)) / 100)));
                    }
                }
                if (!used.isEmpty() && tryIssue(h, nurse, Role.NURSE, at.plus(Duration.ofDays(2)), new IssueRequest("USE", "WARD",
                        (UUID) w.get("id"), null, null, null, used, "Ward use this week", "demo-store-use-" + week + "-" + w.get("id")))) uses++;
            }
            List<IssueLine> ot = new ArrayList<>();
            for (String name : otKit) {
                if (r.nextInt(100) < 25) continue;
                ot.add(new IssueLine(items.get(name), name.contains("gloves") ? 20 + 5 * r.nextInt(3) : name.contains("cap") ? 30
                        : 2 + r.nextInt(5)));
            }
            if (tryIssue(h, pharmacist, Role.PHARMACIST, at, new IssueRequest("TO_OT", "MAIN", null, null, null, null, ot,
                    "Theatre indent", "demo-store-ot-" + week))) transfers++;
        }

        // Theatre: what each recent surgery used, from the theatre store; billable items go on the bill while the
        // patient is still admitted.
        for (Map<String, Object> s : jdbc.queryForList("""
                SELECT s.id, s.completed_at, s.started_at, a.status AS adm_status FROM surgeries s LEFT JOIN admissions a ON a.id = s.admission_id
                WHERE s.hospital_id = ? AND s.status IN ('COMPLETED', 'IN_THEATRE') AND s.scheduled_date BETWEEN ? AND ?
                ORDER BY s.scheduled_date
                """, h, today.minusDays(2), today)) {
            boolean open = "ADMITTED".equals(s.get("adm_status"));
            List<IssueLine> lines = new ArrayList<>();
            lines.add(new IssueLine(items.get("Surgical gloves, sterile, size 7"), 4));
            lines.add(new IssueLine(items.get("Sterile drape sheet 120 x 150 cm"), 2));
            lines.add(new IssueLine(items.get("Disposable cap"), 4));
            if (open) {
                lines.add(new IssueLine(items.get("Absorbable suture, polyglactin 1-0"), 1 + r.nextInt(2)));
                lines.add(new IssueLine(items.get("Disposable surgeon's gown, sterile"), 2));
                lines.add(new IssueLine(items.get("Foley catheter 14 Fr"), 1));
            }
            Instant at = s.get("started_at") == null ? now.minus(Duration.ofHours(2)) : toInstant(s.get("started_at")).plus(Duration.ofMinutes(20));
            if (at.isBefore(now.minus(Duration.ofDays(2)))) at = now.minus(Duration.ofDays(2));
            if (at.isAfter(now.minus(Duration.ofMinutes(5)))) at = now.minus(Duration.ofMinutes(5));
            if (tryIssue(h, nurse, Role.NURSE, at, new IssueRequest("SURGERY", "OT", null, null, null, (UUID) s.get("id"), lines,
                    null, "demo-store-surgery-" + s.get("id")))) surgeryIssues++;
        }

        // Patients in a bed now: cannula, drip set and syringes from their ward's cupboard, on the bill.
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.admitted_at, b.ward_id, w.ward_type FROM admissions a JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY a.admitted_at
                """, h)) {
            // After the last weekly indent reached the ward.
            Instant at = toInstant(a.get("admitted_at")).plus(Duration.ofMinutes(40));
            if (at.isBefore(now.minus(Duration.ofHours(18)))) at = now.minus(Duration.ofHours(18)).plus(Duration.ofMinutes(r.nextInt(600)));
            if (at.isAfter(now.minus(Duration.ofMinutes(10)))) at = now.minus(Duration.ofMinutes(10));
            List<IssueLine> lines = new ArrayList<>();
            lines.add(new IssueLine(items.get("IV cannula 20G"), 1));
            lines.add(new IssueLine(items.get("IV infusion set"), 1 + r.nextInt(2)));
            lines.add(new IssueLine(items.get("Disposable syringe 5 ml"), 2 + r.nextInt(4)));
            if (r.nextInt(100) < 35) lines.add(new IssueLine(items.get("Foley catheter 16 Fr"), 1));
            if (r.nextInt(100) < 35) lines.add(new IssueLine(items.get("Urine collection bag 2 litre"), 1));
            if (tryIssue(h, nurse, Role.NURSE, at, new IssueRequest("PATIENT", "WARD", (UUID) a.get("ward_id"), null, (UUID) a.get("id"),
                    null, lines, null, "demo-store-patient-" + a.get("id")))) patientIssues++;
        }
        log.info("Demo stores: {} store items, {} transfers, {} ward-use entries, {} surgery issues, {} patient issues",
                items.size(), transfers, uses, surgeryIssues, patientIssues);
    }

    /**
     * Issues through the store's own rules. Quantities are first cut to what is in that place, so a demo issue never
     * fails (a failure inside the seeding transaction would undo all of it).
     */
    private boolean tryIssue(UUID h, UUID user, Role role, Instant at, IssueRequest request) {
        LocalDate day = IndiaTime.dateOf(at);
        UUID ward = "WARD".equals(request.from()) ? request.fromWardId() : null;
        List<IssueLine> ok = new ArrayList<>();
        for (IssueLine l : request.lines()) {
            Integer available = jdbc.queryForObject("""
                    SELECT COALESCE(sum(s.quantity), 0) FROM store_stock s JOIN store_batches b ON b.id = s.batch_id
                    WHERE s.hospital_id = ? AND s.item_id = ? AND s.location = ? AND s.ward_id IS NOT DISTINCT FROM ?
                      AND (b.expiry_date IS NULL OR b.expiry_date > ?)
                    """, Integer.class, h, l.itemId(), request.from(), ward, day);
            int q = Math.min(l.quantity(), available == null ? 0 : available);
            if (q > 0) ok.add(new IssueLine(l.itemId(), q));
        }
        if (ok.isEmpty()) return false;
        store.issueAt(h, user, role, at, new IssueRequest(request.kind(), request.from(), request.fromWardId(), request.toWardId(),
                request.admissionId(), request.surgeryId(), ok, request.note(), request.idempotencyKey()));
        return true;
    }

    private static String nameOf(Map<String, UUID> items, UUID id) {
        for (Map.Entry<String, UUID> e : items.entrySet()) {
            if (e.getValue().equals(id)) return e.getKey();
        }
        return "";
    }

    // ================================================================== biomedical waste

    private void waste(UUID h, Random r, UUID nurse, UUID admin) {
        if (count("SELECT count(*) FROM bmw_entries WHERE hospital_id = ?", h) > 0) {
            return;
        }
        Instant now = Instant.now();
        LocalDate today = IndiaTime.today();
        jdbc.update("""
                INSERT INTO bmw_settings (hospital_id, authorisation_number, authorisation_valid_until, cbwtf_name, cbwtf_address,
                    updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (hospital_id) DO NOTHING
                """, h, "MPCB-BMW-DEMO-0187", LocalDate.of(2029, 3, 31), "Khandesh Common Biomedical Waste Treatment Facility (demo)",
                "Plot W-14, MIDC Area, Jalgaon 425003", admin, Db.ts(now.minus(Duration.ofDays(120))));
        List<Map<String, Object>> wards = jdbc.queryForList("SELECT id, name, ward_type FROM wards WHERE hospital_id = ? ORDER BY sort_order", h);
        String[] drivers = {"Sachin Koli", "Dnyaneshwar Patil", "Imran Shaikh"};
        String[] receivers = {"Vaishali More (CBWTF supervisor)", "Ganesh Baviskar (CBWTF supervisor)"};
        BigDecimal[] pending = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        int entries = 0, handovers = 0;
        int manifest = 26100;
        LocalDate start = today.withDayOfMonth(1).minusMonths(3);
        for (int back = (int) (today.toEpochDay() - start.toEpochDay()); back >= 1; back--) {
            LocalDate day = today.minusDays(back);
            if (back == 9) continue; // one day nobody weighed: shows as "not recorded" on the summary
            Instant at = day.atTime(LocalTime.of(21, 10 + r.nextInt(30))).atZone(IndiaTime.ZONE).toInstant();
            double load = 0.85 + r.nextInt(30) / 100.0;
            if (back <= 30) {
                // The last month weighed ward by ward and in the theatre.
                for (Map<String, Object> w : wards) {
                    boolean icu = "ICU".equals(w.get("ward_type"));
                    double scale = (icu ? 1.6 : 1.0) * load;
                    entries += entry(h, nurse, at, day, "WARD", (UUID) w.get("id"), kg(r, 1.2 * scale, 0.6), kg(r, 0.6 * scale, 0.4),
                            kg(r, 0.12 * scale, 0.1), kg(r, 0.08 * scale, 0.1), pending);
                }
                entries += entry(h, nurse, at, day, "OT", null, kg(r, 3.5 * load, 1.5), kg(r, 1.2 * load, 0.6), kg(r, 0.3, 0.2),
                        kg(r, 0.2, 0.2), pending);
            } else {
                entries += entry(h, nurse, at, day, "HOSPITAL", null, kg(r, 11.0 * load, 2.0), kg(r, 5.0 * load, 1.2),
                        kg(r, 1.0 * load, 0.4), kg(r, 0.7 * load, 0.4), pending);
            }
            // The CBWTF van comes every second day in the morning and takes everything waiting.
            if (back % 2 == 0) {
                Instant pickUp = day.plusDays(1).atTime(LocalTime.of(9, 20 + r.nextInt(40))).atZone(IndiaTime.ZONE).toInstant();
                if (pickUp.isAfter(now)) continue;
                BigDecimal y = pending[0].setScale(2, RoundingMode.HALF_UP), rd = pending[1].setScale(2, RoundingMode.HALF_UP),
                        wh = pending[2].setScale(2, RoundingMode.HALF_UP), bl = pending[3].setScale(2, RoundingMode.HALF_UP);
                if (y.add(rd).add(wh).add(bl).signum() == 0) continue;
                LocalDate d = IndiaTime.dateOf(pickUp);
                bmw.recordHandoverAt(h, nurse, pickUp.plus(Duration.ofMinutes(5)), new BmwService.HandoverRequest(d,
                        pickUp.atZone(IndiaTime.ZONE).toLocalTime().withSecond(0).withNano(0), drivers[r.nextInt(drivers.length)],
                        r.nextInt(4) == 0 ? "MH 19 CY 7380" : "MH 19 BM 4471", "KBW/26/" + (manifest++),
                        bags(y, 4.5), y, bags(rd, 3.5), rd, bags(wh, 1.5), wh, bags(bl, 2.0), bl,
                        receivers[r.nextInt(receivers.length)], null, null));
                handovers++;
                pending[0] = pending[1] = pending[2] = pending[3] = BigDecimal.ZERO;
            }
        }
        // One correction, kept with its reason and the weights it replaced.
        List<Map<String, Object>> one = jdbc.queryForList("""
                SELECT * FROM bmw_entries WHERE hospital_id = ? AND location = 'HOSPITAL' ORDER BY entry_date DESC LIMIT 1
                """, h);
        if (!one.isEmpty()) {
            Map<String, Object> e = one.get(0);
            BigDecimal oldRed = (BigDecimal) e.get("red_kg");
            String previous = "{\"entry_date\":\"" + e.get("entry_date") + "\",\"location\":\"HOSPITAL\",\"ward_id\":null,\"yellow_kg\":\""
                    + e.get("yellow_kg") + "\",\"red_kg\":\"" + oldRed.add(new BigDecimal("2.40")) + "\",\"white_kg\":\"" + e.get("white_kg")
                    + "\",\"blue_kg\":\"" + e.get("blue_kg") + "\",\"note\":null}";
            jdbc.update("""
                    INSERT INTO clinical_amendments (id, hospital_id, entity_type, entity_id, amended_by, amended_by_name, reason,
                        previous_version, created_at)
                    VALUES (?, ?, 'BMW_ENTRY', ?, ?, 'Rekha Patil', 'Red bag from the female ward was weighed twice', ?, ?)
                    """, UUID.randomUUID(), h, e.get("id"), nurse, previous,
                    Db.ts(((java.sql.Timestamp) e.get("recorded_at")).toInstant().plus(Duration.ofHours(11))));
            jdbc.update("UPDATE bmw_entries SET amendment_count = amendment_count + 1 WHERE id = ?", e.get("id"));
        }
        log.info("Demo stores: {} biomedical waste entries, {} CBWTF handovers", entries, handovers);
    }

    private int entry(UUID h, UUID nurse, Instant at, LocalDate day, String location, UUID ward, BigDecimal y, BigDecimal rd,
                      BigDecimal wh, BigDecimal bl, BigDecimal[] pending) {
        bmw.recordAt(h, nurse, at, new BmwService.EntryRequest(day, location, ward, y, rd, wh, bl, null, null));
        pending[0] = pending[0].add(y);
        pending[1] = pending[1].add(rd);
        pending[2] = pending[2].add(wh);
        pending[3] = pending[3].add(bl);
        return 1;
    }

    private static BigDecimal kg(Random r, double mean, double spread) {
        double v = Math.max(0, mean + (r.nextDouble() - 0.5) * 2 * spread);
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
    }

    private static int bags(BigDecimal kg, double perBag) {
        return kg.signum() == 0 ? 0 : Math.max(1, (int) Math.ceil(kg.doubleValue() / perBag));
    }

    // ================================================================== helpers

    private UUID user(UUID h, String email) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND lower(email) = ?", UUID.class, h, email);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private int count(String sql, UUID h) {
        Integer n = jdbc.queryForObject(sql, Integer.class, h);
        return n == null ? 0 : n;
    }

    private static Instant toInstant(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        if (value instanceof java.time.OffsetDateTime o) return o.toInstant();
        return Instant.parse(value.toString());
    }
}
