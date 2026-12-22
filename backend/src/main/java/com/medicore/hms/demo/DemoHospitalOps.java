package com.medicore.hms.demo;

import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.ipd.IpdService;
import com.medicore.hms.lab.LabService;
import com.medicore.hms.lab.LabService.ParameterView;
import com.medicore.hms.pharmacy.PharmacyService;
import com.medicore.hms.pharmacy.PharmacyService.SaleLineRequest;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Demo data for the hospital side: wards and beds with inpatients in them, the lab catalogue with past and
 * pending reports, and pharmacy stock with a few low and soon-to-expire items. All names and figures are invented.
 * Each part runs only when that part is still empty, so restarting the app never duplicates it.
 */
@Component
@Profile("demo")
public class DemoHospitalOps {

    private static final Logger log = LoggerFactory.getLogger(DemoHospitalOps.class);

    private record WardSpec(String name, String type, int rate, String floor, String prefix, int beds, int firstNumber) {
    }

    /** Patil Hospital's 62 beds: general wards, maternity, semi-special, special and deluxe AC rooms, ICU and PICU. */
    private static final List<WardSpec> WARDS = List.of(
            new WardSpec("General ward (male)", "GENERAL", 600, "Ground floor", "GM-", 18, 1),
            new WardSpec("General ward (female)", "GENERAL", 600, "Ground floor", "GF-", 16, 1),
            new WardSpec("Maternity ward", "GENERAL", 700, "First floor", "MW-", 8, 1),
            new WardSpec("Semi-special rooms", "SEMI_PRIVATE", 1200, "First floor", "SS-", 8, 1),
            new WardSpec("Special rooms", "PRIVATE", 1800, "First floor", "SR-", 4, 101),
            new WardSpec("Deluxe AC rooms", "PRIVATE", 2500, "First floor", "DX-", 2, 201),
            new WardSpec("ICU (3 ventilators)", "ICU", 5000, "Ground floor", "ICU-", 4, 1),
            new WardSpec("Paediatric ICU", "ICU", 5000, "Ground floor", "PICU-", 2, 1));

    /** code | name | sample | price | hours | parameters (name;unit;low;high;text, separated by ^) */
    private static final List<String> LAB_TESTS = List.of(
            "CBC|Complete blood count (CBC)|Blood (EDTA)|350|4|Haemoglobin;g/dL;12;17;^Total WBC count;cells/cumm;4000;11000;^Neutrophils;%;40;75;^Lymphocytes;%;20;45;^Platelet count;cells/cumm;150000;450000;^RBC count;million/cumm;4;5.5;^PCV;%;36;48;",
            "FBS|Blood sugar fasting|Blood (fluoride)|80|2|Glucose, fasting;mg/dL;70;100;",
            "RBS|Blood sugar random|Blood (fluoride)|80|1|Glucose, random;mg/dL;70;140;",
            "PPBS|Blood sugar post-prandial|Blood (fluoride)|80|2|Glucose, 2 hours after food;mg/dL;70;140;",
            "HBA1C|HbA1c|Blood (EDTA)|550|6|HbA1c;%;4;5.6;",
            "LFT|Liver function test|Serum|650|6|Total bilirubin;mg/dL;0.2;1.2;^Direct bilirubin;mg/dL;0;0.3;^SGOT (AST);U/L;5;40;^SGPT (ALT);U/L;7;56;^Alkaline phosphatase;U/L;44;147;^Total protein;g/dL;6;8.3;^Albumin;g/dL;3.5;5;",
            "KFT|Kidney function test|Serum|600|6|Blood urea;mg/dL;15;40;^Serum creatinine;mg/dL;0.6;1.2;^Uric acid;mg/dL;3.5;7.2;^Sodium;mmol/L;135;145;^Potassium;mmol/L;3.5;5.1;",
            "LIPID|Lipid profile|Serum (fasting)|600|6|Total cholesterol;mg/dL;;200;^Triglycerides;mg/dL;;150;^HDL cholesterol;mg/dL;40;;^LDL cholesterol;mg/dL;;100;^VLDL cholesterol;mg/dL;5;40;",
            "TFT|Thyroid profile|Serum|550|8|T3;ng/dL;80;200;^T4;µg/dL;5.1;14.1;^TSH;µIU/mL;0.27;4.2;",
            "URINE|Urine routine|Urine|150|2|Colour;;;;Pale yellow^Protein;;;;Nil^Sugar;;;;Nil^Pus cells;/hpf;0;5;^Red blood cells;/hpf;0;2;",
            "NS1|Dengue NS1 antigen|Serum|700|3|Dengue NS1 antigen;;;;Negative",
            "MP|Malaria antigen|Blood (EDTA)|400|2|Malaria antigen (Pf/Pv);;;;Negative",
            "CRP|C-reactive protein|Serum|450|3|CRP;mg/L;0;6;",
            "ESR|ESR|Blood (EDTA)|120|2|ESR;mm/hr;0;20;",
            "WIDAL|Widal test|Serum|300|4|S. typhi O titre;;;;Below 1:80^S. typhi H titre;;;;Below 1:80",
            "ELEC|Serum electrolytes|Serum|450|3|Sodium;mmol/L;135;145;^Potassium;mmol/L;3.5;5.1;^Chloride;mmol/L;98;107;");

    private record Case(String department, String reason, String diagnosis, String wardHint, String course,
                        String advice, List<String> tests) {
    }

    private static final List<Case> CASES = List.of(
            new Case("General Medicine", "High fever with low platelets", "Dengue fever with thrombocytopenia", "ANY",
                    "Managed with IV fluids, antipyretics and daily platelet monitoring. Platelets recovered steadily.",
                    "Oral fluids 3 litres a day. Paracetamol for fever, no painkillers like ibuprofen. CBC after 3 days.",
                    List.of("CBC", "NS1")),
            new Case("General Medicine", "Loose motions and vomiting, unable to keep fluids down",
                    "Acute gastroenteritis with dehydration", "GENERAL",
                    "Rehydrated with IV fluids and antiemetics. Tolerating oral diet from day 2.",
                    "ORS after every loose motion. Light home food. Return if vomiting or fever comes back.",
                    List.of("CBC", "ELEC")),
            new Case("General Medicine", "Fever, cough and breathlessness", "Community-acquired pneumonia", "ICU",
                    "Started on IV antibiotics and oxygen. Weaned off oxygen by day 3, switched to oral antibiotics.",
                    "Complete the antibiotic course. Breathing exercises. Chest X-ray review in 2 weeks.",
                    List.of("CBC", "CRP")),
            new Case("General Medicine", "Very high blood sugar with weakness", "Uncontrolled type 2 diabetes mellitus", "SEMI_PRIVATE",
                    "Blood sugar controlled with insulin, then moved to oral medicines. Diet counselling given.",
                    "Diabetic diet. Check fasting sugar at home daily. HbA1c after 3 months.",
                    List.of("FBS", "HBA1C", "KFT")),
            new Case("General Medicine", "Fever for 7 days with abdominal pain", "Enteric fever", "GENERAL",
                    "Treated with IV antibiotics. Fever settled on day 4.",
                    "Complete oral antibiotics for 7 days. Boiled water and home food only.",
                    List.of("CBC", "WIDAL", "LFT")),
            new Case("General Medicine", "Severe headache with very high blood pressure", "Hypertensive urgency", "SEMI_PRIVATE",
                    "Blood pressure brought down gradually with oral medicines. No organ damage found.",
                    "Low salt diet. Take blood pressure tablets daily without missing. BP check every week.",
                    List.of("KFT", "LIPID", "ELEC")),
            new Case("Paediatrics", "Fast breathing and wheeze in a child", "Bronchiolitis", "GENERAL",
                    "Nebulisation and oxygen support. Feeding improved, breathing settled by day 3.",
                    "Small frequent feeds. Saline nose drops. Return at once if breathing becomes fast again.",
                    List.of("CBC")),
            new Case("Paediatrics", "Fever with a fit at home", "Simple febrile seizure", "GENERAL",
                    "Observed for 48 hours, no further fits. Fever controlled.",
                    "Paracetamol for fever above 100 °F. Sponge with lukewarm water. Explained what to do during a fit.",
                    List.of("CBC", "ELEC")),
            new Case("Orthopaedics", "Fall at home, unable to walk", "Fracture neck of femur (right)", "PRIVATE",
                    "Hemiarthroplasty done on day 2. Started walking with a walker from day 4.",
                    "Walker support for 4 weeks. Physiotherapy daily. Suture removal on day 12.",
                    List.of("CBC", "KFT")),
            new Case("Orthopaedics", "Road accident, leg injury", "Fracture both bones of left leg", "GENERAL",
                    "Closed reduction and plaster done. Pain controlled.",
                    "Keep the leg raised. Do not put weight on the leg. X-ray after 3 weeks.",
                    List.of("CBC")),
            new Case("Orthopaedics", "Severe low back pain radiating to leg", "Lumbar disc prolapse (L4-L5)", "SEMI_PRIVATE",
                    "Managed with rest, pain relief and physiotherapy. Pain much better.",
                    "Avoid lifting weights. Back exercises as taught. Review in 2 weeks.",
                    List.of("CBC", "ESR")),
            new Case("Obstetrics & Gynaecology", "Labour pains at term", "Full-term normal vaginal delivery", "PRIVATE",
                    "Delivered a healthy baby. Mother and baby stable, breastfeeding established.",
                    "Iron and calcium for 3 months. Breastfeed on demand. Review after 6 weeks.",
                    List.of("CBC")),
            new Case("Obstetrics & Gynaecology", "Previous caesarean, labour at term", "Elective lower segment caesarean section", "PRIVATE",
                    "LSCS done under spinal anaesthesia. Wound healthy, mother and baby stable.",
                    "Wound care as taught. No heavy lifting for 6 weeks. Suture check on day 7.",
                    List.of("CBC", "RBS")),
            new Case("Obstetrics & Gynaecology", "Severe vomiting in early pregnancy", "Hyperemesis gravidarum", "GENERAL",
                    "IV fluids and antiemetics. Tolerating oral feeds by day 2.",
                    "Small frequent meals. Continue folic acid. Antenatal visit next week.",
                    List.of("ELEC", "URINE")),
            new Case("General Surgery", "Pain in right lower abdomen with vomiting", "Acute appendicitis", "SEMI_PRIVATE",
                    "Laparoscopic appendicectomy done on the day of admission. Recovery uneventful.",
                    "Soft diet for 3 days. Wound check and suture removal on day 7.",
                    List.of("CBC", "URINE")),
            new Case("General Surgery", "Swelling in the groin, planned surgery", "Right inguinal hernia", "GENERAL",
                    "Hernioplasty with mesh done under spinal anaesthesia. Walking from day 1.",
                    "No heavy lifting for 6 weeks. Wound check on day 7.",
                    List.of("CBC", "RBS")),
            new Case("Paediatrics", "Fast breathing and very sick child", "Severe pneumonia", "PICU",
                    "Treated with oxygen, IV antibiotics and close monitoring in the paediatric ICU. Shifted to the ward on day 3.",
                    "Complete antibiotics. Return at once if breathing becomes fast or the child stops feeding.",
                    List.of("CBC", "CRP")));

    private static final List<String> SUPPLIERS = List.of("Jalgaon Medical Distributors", "Shree Ganesh Pharma Agencies",
            "Khandesh Healthcare Supplies", "Tapi Medicos Wholesale");

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final IpdService ipd;
    private final LabService lab;
    private final PharmacyService pharmacy;

    public DemoHospitalOps(JdbcTemplate jdbc, CounterService counters, IpdService ipd, LabService lab,
                           PharmacyService pharmacy) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.ipd = ipd;
        this.lab = lab;
        this.pharmacy = pharmacy;
    }

    @Transactional
    public void seed(Hospital hospital, UUID nurseId, UUID labTechId, UUID pharmacistId, UUID cashierId) {
        UUID h = hospital.getId();
        Random r = new Random(hospital.getCode().hashCode() * 31L + 7);
        wards(h);
        labCatalogue(h);
        stock(h, r, pharmacistId);
        pastLabReports(h, r, labTechId);
        inpatients(h, r, nurseId, labTechId, pharmacistId, cashierId);
        todayLab(h, r, labTechId);
        pastPharmacySales(h, r, pharmacistId);
    }

    // ------------------------------------------------------------------ wards and beds

    private void wards(UUID h) {
        if (count("SELECT count(*) FROM wards WHERE hospital_id = ?", h) > 0) {
            return;
        }
        int order = 0;
        for (WardSpec w : WARDS) {
            UUID wardId = UUID.randomUUID();
            jdbc.update("INSERT INTO wards (id, hospital_id, name, ward_type, daily_rate, floor, sort_order) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    wardId, h, w.name(), w.type(), BigDecimal.valueOf(w.rate()), w.floor(), order++);
            for (int i = 0; i < w.beds(); i++) {
                int n = w.firstNumber() + i;
                String code = w.prefix() + (w.firstNumber() > 100 ? String.valueOf(n) : String.format("%02d", n));
                jdbc.update("INSERT INTO beds (id, hospital_id, ward_id, code, sort_order) VALUES (?, ?, ?, ?, ?)",
                        UUID.randomUUID(), h, wardId, code, i);
            }
        }
    }

    // ------------------------------------------------------------------ lab catalogue

    private void labCatalogue(UUID h) {
        if (count("SELECT count(*) FROM lab_tests WHERE hospital_id = ?", h) > 0) {
            return;
        }
        int order = 0;
        for (String line : LAB_TESTS) {
            String[] f = line.split("\\|", -1);
            UUID testId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO lab_tests (id, hospital_id, code, name, sample_type, price, turnaround_hours, sort_order)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, testId, h, f[0], f[1], f[2], new BigDecimal(f[3]), Integer.parseInt(f[4]), order++);
            int p = 0;
            for (String param : f[5].split("\\^")) {
                String[] q = param.split(";", -1);
                jdbc.update("""
                        INSERT INTO lab_test_parameters (id, hospital_id, test_id, name, unit, ref_low, ref_high, ref_text, sort_order)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, testId, q[0], q[1].isEmpty() ? null : q[1],
                        q[2].isEmpty() ? null : new BigDecimal(q[2]), q[3].isEmpty() ? null : new BigDecimal(q[3]),
                        q[4].isEmpty() ? null : q[4], p++);
            }
        }
    }

    // ------------------------------------------------------------------ pharmacy stock

    private void stock(UUID h, Random r, UUID pharmacistId) {
        if (count("SELECT count(*) FROM medicine_batches WHERE hospital_id = ?", h) > 0) {
            return;
        }
        LocalDate today = IndiaTime.today();
        List<Map<String, Object>> medicines = jdbc.queryForList(
                "SELECT id, name, form FROM medicines WHERE hospital_id = ? ORDER BY name, strength", h);
        int index = 0;
        for (Map<String, Object> m : medicines) {
            String form = (String) m.get("form");
            boolean unit = "TABLET".equals(form) || "CAPSULE".equals(form);
            BigDecimal mrp = BigDecimal.valueOf(switch (form) {
                case "TABLET", "CAPSULE" -> 1.5 + r.nextInt(165) / 10.0;
                case "SYRUP" -> 45 + r.nextInt(115);
                case "DROPS" -> 40 + r.nextInt(80);
                case "INHALER" -> 250 + r.nextInt(200);
                case "INJECTION" -> 25 + r.nextInt(95);
                case "SPRAY" -> 150 + r.nextInt(150);
                case "POWDER" -> 21;
                default -> 60 + r.nextInt(120);
            }).setScale(2, RoundingMode.HALF_UP);
            int reorder = unit ? 100 : 10;
            jdbc.update("UPDATE medicines SET reorder_level = ? WHERE id = ?", reorder, m.get("id"));
            UUID medicineId = (UUID) m.get("id");
            String code = ((String) m.get("name")).replaceAll("[^A-Za-z]", "").toUpperCase();
            code = code.substring(0, Math.min(3, code.length()));
            String supplier = SUPPLIERS.get(r.nextInt(SUPPLIERS.size()));
            BigDecimal cost = mrp.multiply(new BigDecimal("0.72")).setScale(2, RoundingMode.HALF_UP);
            Instant received = Instant.now().minus(Duration.ofDays(30 + r.nextInt(60)));
            // Every 9th item runs low, every 13th has a batch close to expiry.
            int mainQty = index % 9 == 4 ? reorder / 3 + r.nextInt(reorder / 4 + 1) : (unit ? 300 + r.nextInt(500) : 20 + r.nextInt(40));
            pharmacy.receiveBatch(h, medicineId, code + (24000 + r.nextInt(9000)), today.plusMonths(6 + r.nextInt(18)),
                    mainQty, mrp, cost, supplier, pharmacistId, received);
            if (index % 13 == 6) {
                pharmacy.receiveBatch(h, medicineId, code + (21000 + r.nextInt(2000)), today.plusDays(12 + r.nextInt(35)),
                        unit ? 40 + r.nextInt(80) : 3 + r.nextInt(8), mrp, cost, supplier, pharmacistId,
                        received.minus(Duration.ofDays(200)));
            }
            index++;
        }
    }

    // ------------------------------------------------------------------ lab history

    /** Completed reports for past OPD consultations that had tests written in them. */
    private void pastLabReports(UUID h, Random r, UUID labTechId) {
        List<Map<String, Object>> pending = jdbc.queryForList("""
                SELECT c.id, c.patient_id, c.doctor_id, c.lab_tests, c.finalized_at FROM consultations c
                WHERE c.hospital_id = ? AND c.status = 'FINALIZED' AND c.lab_tests IS NOT NULL
                  AND c.finalized_at < ? AND NOT EXISTS (SELECT 1 FROM lab_orders o WHERE o.consultation_id = c.id)
                ORDER BY c.finalized_at
                """, h, Db.ts(IndiaTime.startOf(IndiaTime.today())));
        if (pending.isEmpty()) {
            return;
        }
        Map<String, Map<String, Object>> tests = testsByKey(h);
        Map<UUID, List<ParameterView>> params = lab.parametersByTest(h);
        for (Map<String, Object> c : pending) {
            List<Object[]> items = new ArrayList<>();
            for (String name : ((String) c.get("lab_tests")).split("\n")) {
                Map<String, Object> t = tests.get(key(name));
                items.add(t == null ? new Object[]{null, name, BigDecimal.ZERO} : new Object[]{t.get("id"), t.get("name"), t.get("price")});
            }
            Instant ordered = toInstant(c.get("finalized_at"));
            UUID orderId = lab.insertOrder(h, (UUID) c.get("patient_id"), (UUID) c.get("doctor_id"), (UUID) c.get("id"),
                    null, "ROUTINE", labTechId, ordered, items);
            completeOrder(h, orderId, params, r, labTechId, ordered.plus(Duration.ofMinutes(20)),
                    ordered.plus(Duration.ofMinutes(150 + r.nextInt(120))));
        }
        log.info("Demo lab: {} past reports", pending.size());
    }

    private void completeOrder(UUID h, UUID orderId, Map<UUID, List<ParameterView>> params, Random r, UUID labTechId,
                               Instant collected, Instant completed) {
        for (Map<String, Object> item : jdbc.queryForList("SELECT id, test_id, test_name FROM lab_order_items WHERE order_id = ?", orderId)) {
            UUID testId = (UUID) item.get("test_id");
            List<ParameterView> list = testId == null ? List.of() : params.getOrDefault(testId, List.of());
            if (list.isEmpty()) {
                lab.insertResult(h, (UUID) item.get("id"), null, "Result", "Within normal limits", 0);
                continue;
            }
            int i = 0;
            for (ParameterView p : list) {
                lab.insertResult(h, (UUID) item.get("id"), p, p.name(), value(p, r), i++);
            }
        }
        jdbc.update("""
                UPDATE lab_orders SET status = 'COMPLETED', collected_at = ?, collected_by = ?, completed_at = ?, completed_by = ?
                WHERE id = ?
                """, Db.ts(collected), labTechId, Db.ts(completed), labTechId, orderId);
    }

    /** A plausible value: usually inside the reference range, sometimes a little outside it. */
    static String value(ParameterView p, Random r) {
        if (p.refText() != null) {
            if (r.nextInt(100) < 85) return p.refText();
            return switch (p.refText()) {
                case "Negative" -> "Positive";
                case "Nil" -> "Trace";
                case "Below 1:80" -> "1:160";
                default -> "Dark yellow";
            };
        }
        double low = p.refLow() == null ? (p.refHigh() == null ? 0 : p.refHigh().doubleValue() * 0.55) : p.refLow().doubleValue();
        double high = p.refHigh() == null ? low * 1.6 : p.refHigh().doubleValue();
        double span = high - low;
        int roll = r.nextInt(100);
        double v;
        if (roll < 10 && p.refLow() != null) {
            v = low - span * (0.05 + r.nextDouble() * 0.25);
        } else if (roll < 22 && p.refHigh() != null) {
            v = high + span * (0.05 + r.nextDouble() * 0.35);
        } else {
            v = low + span * (0.1 + r.nextDouble() * 0.8);
        }
        v = Math.max(v, 0);
        if (high >= 1000) return String.valueOf(Math.round(v / 1000.0) * 1000);
        if (high >= 50) return String.valueOf(Math.round(v));
        if (high >= 5) return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).toPlainString();
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    // ------------------------------------------------------------------ inpatients

    private void inpatients(UUID h, Random r, UUID nurseId, UUID labTechId, UUID pharmacistId, UUID cashierId) {
        boolean fresh = count("SELECT count(*) FROM admissions WHERE hospital_id = ?", h) == 0;
        Integer olderStays = jdbc.queryForObject(
                "SELECT count(*) FROM admissions WHERE hospital_id = ? AND admitted_at < now() - interval '50 days'", Integer.class, h);
        boolean needOlder = olderStays == null || olderStays == 0;
        if (!fresh && !needOlder) {
            return;
        }
        Map<String, Map<String, Object>> doctorByDept = new LinkedHashMap<>();
        for (Map<String, Object> d : jdbc.queryForList("""
                SELECT d.id, d.user_id, d.full_name, d.fee_follow_up, dep.name AS department FROM doctors d
                JOIN departments dep ON dep.id = d.department_id WHERE d.hospital_id = ? AND d.active ORDER BY d.full_name
                """, h)) {
            doctorByDept.putIfAbsent((String) d.get("department"), d);
        }
        Map<String, List<Map<String, Object>>> bedsByType = new LinkedHashMap<>();
        for (Map<String, Object> b : jdbc.queryForList("""
                SELECT b.id, b.code, w.ward_type, w.name AS ward_name, w.daily_rate FROM beds b JOIN wards w ON w.id = b.ward_id
                WHERE b.hospital_id = ? ORDER BY w.sort_order, b.sort_order
                """, h)) {
            bedsByType.computeIfAbsent(bedKey(b), k -> new ArrayList<>()).add(b);
        }
        List<Map<String, Object>> patients = jdbc.queryForList("""
                SELECT id, gender, date_of_birth FROM patients WHERE hospital_id = ? ORDER BY created_at
                """, h);
        // Never give a demo stay to someone who is in a bed right now.
        Set<UUID> used = new HashSet<>(jdbc.queryForList(
                "SELECT patient_id FROM admissions WHERE hospital_id = ? AND status = 'ADMITTED'", UUID.class, h));
        Map<UUID, List<ParameterView>> params = lab.parametersByTest(h);
        Map<String, Map<String, Object>> tests = testsByKey(h);
        List<Map<String, Object>> services = jdbc.queryForList(
                "SELECT id, name, price FROM service_items WHERE hospital_id = ? AND name IN ('Injection charge', 'Dressing', 'Nebulization', 'ECG')", h);
        List<Map<String, Object>> wardMedicines = jdbc.queryForList("""
                SELECT m.id FROM medicines m WHERE m.hospital_id = ? AND m.form IN ('TABLET', 'CAPSULE', 'INJECTION', 'SYRUP')
                  AND EXISTS (SELECT 1 FROM medicine_batches b WHERE b.medicine_id = m.id AND b.quantity > 200)
                ORDER BY m.name
                """, h);
        Instant now = Instant.now();

        // Stays from two to three months ago, so the 30 and 90 day comparisons have an earlier period to compare with.
        if (needOlder) {
            int older = 0;
            for (int i = 0; i < 30; i++) {
                Case c = CASES.get(r.nextInt(CASES.size()));
                int length = 2 + r.nextInt(5);
                Instant admitted = now.minus(Duration.ofDays(52 + r.nextInt(42))).minus(Duration.ofMinutes(r.nextInt(600)));
                Instant discharged = admitted.plus(Duration.ofDays(length)).plus(Duration.ofMinutes(r.nextInt(300)));
                Map<String, Object> bed = pickBed(bedsByType, c, null, r, false);
                Map<String, Object> patient = pickPatient(patients, used, c, r, true);
                if (bed == null || patient == null) continue;
                admit(h, r, c, patient, bed, doctorByDept.get(c.department()), admitted, discharged, nurseId, labTechId,
                        pharmacistId, cashierId, services, wardMedicines, params, tests);
                older++;
            }
            log.info("Demo IPD: {} older stays", older);
        }
        if (!fresh) {
            return;
        }

        // Past stays, already discharged and settled.
        int past = 0;
        for (int i = 0; i < 34; i++) {
            Case c = CASES.get(r.nextInt(CASES.size()));
            int length = 2 + r.nextInt(5);
            Instant admitted = now.minus(Duration.ofDays(length + 1 + r.nextInt(40))).minus(Duration.ofMinutes(r.nextInt(600)));
            Instant discharged = admitted.plus(Duration.ofDays(length)).plus(Duration.ofMinutes(r.nextInt(300)));
            if (i < 2) {
                // Two patients went home this morning.
                discharged = IndiaTime.startOf(IndiaTime.today()).plus(Duration.ofHours(10)).plus(Duration.ofMinutes(40L * i));
                admitted = discharged.minus(Duration.ofDays(3 + i)).minus(Duration.ofHours(3));
            }
            Map<String, Object> bed = pickBed(bedsByType, c, null, r, false);
            Map<String, Object> patient = pickPatient(patients, used, c, r, true);
            if (bed == null || patient == null) continue;
            admit(h, r, c, patient, bed, doctorByDept.get(c.department()), admitted, discharged, nurseId, labTechId,
                    pharmacistId, cashierId, services, wardMedicines, params, tests);
            past++;
        }

        // Current inpatients: about 70% of the beds.
        int current = 0;
        List<String> order = List.of("ICU", "PICU", "PRIVATE", "SEMI_PRIVATE", "MATERNITY", "GENERAL:MALE", "GENERAL:FEMALE");
        int[] fill = {3, 1, 4, 5, 5, 11, 9};
        for (int k = 0; k < order.size(); k++) {
            List<Map<String, Object>> beds = bedsByType.getOrDefault(order.get(k), List.of());
            for (int i = 0; i < Math.min(fill[k], beds.size()); i++) {
                Map<String, Object> bed = beds.get(i);
                String type = order.get(k);
                Case c = pickCaseFor(type, bed, r);
                Map<String, Object> patient = pickPatient(patients, used, c, r, !type.endsWith("FEMALE") && !type.endsWith("MALE") ? false : true,
                        type.endsWith(":FEMALE") ? "FEMALE" : type.endsWith(":MALE") ? "MALE" : null);
                if (patient == null) continue;
                Instant admitted = current < 2
                        ? IndiaTime.startOf(IndiaTime.today()).plus(Duration.ofHours(9 + current)).plus(Duration.ofMinutes(r.nextInt(50)))
                        : now.minus(Duration.ofHours(10 + r.nextInt(24 * 6)));
                if (admitted.isAfter(now)) admitted = now.minus(Duration.ofMinutes(30));
                admit(h, r, c, patient, bed, doctorByDept.get(c.department()), admitted, null, nurseId, labTechId,
                        pharmacistId, cashierId, services, wardMedicines, params, tests);
                current++;
            }
        }
        // A couple of beds being cleaned and one kept aside.
        List<UUID> freeBeds = jdbc.queryForList("SELECT id FROM beds WHERE hospital_id = ? AND status = 'FREE' ORDER BY code", UUID.class, h);
        for (int i = 0; i < Math.min(3, freeBeds.size()); i++) {
            jdbc.update("UPDATE beds SET status = ? WHERE id = ?", i < 2 ? "CLEANING" : "BLOCKED", freeBeds.get(i * 3 % freeBeds.size()));
        }
        log.info("Demo IPD: {} current inpatients, {} past stays", current, past);
    }

    private void admit(UUID h, Random r, Case c, Map<String, Object> patient, Map<String, Object> bed,
                       Map<String, Object> doctor, Instant admitted, Instant discharged, UUID nurseId, UUID labTechId,
                       UUID pharmacistId, UUID cashierId, List<Map<String, Object>> services,
                       List<Map<String, Object>> wardMedicines, Map<UUID, List<ParameterView>> params,
                       Map<String, Map<String, Object>> tests) {
        if (doctor == null) return;
        UUID id = UUID.randomUUID();
        UUID doctorUser = (UUID) doctor.get("user_id");
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(admitted));
        String number = "ADM/" + fy + "/" + String.format("%06d", counters.next(h, "ADM:" + fy));
        jdbc.update("""
                INSERT INTO admissions (id, hospital_id, admission_number, patient_id, doctor_id, bed_id, status, admitted_at,
                    reason, provisional_diagnosis, attendant_name, attendant_phone, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, patient.get("id"), doctor.get("id"), bed.get("id"),
                discharged == null ? "ADMITTED" : "DISCHARGED", Db.ts(admitted), c.reason(),
                c.diagnosis(), ATTENDANTS.get(r.nextInt(ATTENDANTS.size())), "9" + (100000000 + r.nextInt(899999999)), cashierId);
        Instant end = discharged == null ? Instant.now() : discharged;
        jdbc.update("INSERT INTO bed_stays (id, hospital_id, admission_id, bed_id, daily_rate, from_at, to_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), h, id, bed.get("id"), bed.get("daily_rate"), Db.ts(admitted), Db.ts(discharged));
        if (discharged == null) {
            jdbc.update("UPDATE beds SET status = 'OCCUPIED', current_admission_id = ? WHERE id = ?", id, bed.get("id"));
        }

        // Deposit at admission, bigger for costlier wards.
        int deposit = switch ((String) bed.get("ward_type")) {
            case "ICU" -> 25000;
            case "PRIVATE" -> 15000;
            case "SEMI_PRIVATE" -> 10000;
            default -> 5000;
        };
        payment(h, id, "DEPOSIT", BigDecimal.valueOf(deposit), r, cashierId, admitted.plus(Duration.ofMinutes(15)));

        // Rounds, vitals and the doctor's daily visit charge.
        long days = Math.max(1, Duration.between(admitted, end).toHours() / 24 + 1);
        BigDecimal visitFee = (BigDecimal) doctor.get("fee_follow_up");
        for (int d = 0; d < days; d++) {
            Instant round = admitted.plus(Duration.ofDays(d)).plus(Duration.ofHours(d == 0 ? 1 : 0));
            if (d > 0) {
                LocalDate day = IndiaTime.dateOf(admitted).plusDays(d);
                round = day.atTime(LocalTime.of(10, 0).plusMinutes(r.nextInt(90))).atZone(IndiaTime.ZONE).toInstant();
            }
            if (round.isAfter(end)) break;
            boolean improving = d > 0;
            note(h, id, "DOCTOR_ROUND", doctorUser, d == 0
                            ? "Admitted with " + c.reason().toLowerCase() + ". Provisional diagnosis: " + c.diagnosis() + ". Plan explained to relatives."
                            : improving ? ROUND_NOTES.get(r.nextInt(ROUND_NOTES.size())) : null,
                    r, round, d == 0);
            ipd.insertCharge(h, id, "DOCTOR_VISIT", "Doctor visit, " + doctor.get("full_name"), 1, visitFee,
                    (UUID) doctor.get("id"), doctorUser, round);
            for (int v = 0; v < 2; v++) {
                Instant vitalsAt = round.plus(Duration.ofHours(4 + v * 8));
                if (vitalsAt.isAfter(end)) break;
                note(h, id, "NURSING", nurseId, v == 1 ? NURSING_NOTES.get(r.nextInt(NURSING_NOTES.size())) : null, r, vitalsAt, d == 0);
            }
            if (!services.isEmpty() && r.nextInt(100) < 45) {
                Map<String, Object> s = services.get(r.nextInt(services.size()));
                ipd.insertCharge(h, id, "SERVICE", (String) s.get("name"), 1 + r.nextInt(2), (BigDecimal) s.get("price"),
                        (UUID) s.get("id"), nurseId, round.plus(Duration.ofHours(2)));
            }
        }

        // Admission tests, done the same day.
        List<Object[]> items = new ArrayList<>();
        for (String code : c.tests()) {
            Map<String, Object> t = tests.get(key(code));
            if (t != null) items.add(new Object[]{t.get("id"), t.get("name"), t.get("price")});
        }
        if (!items.isEmpty()) {
            Instant ordered = admitted.plus(Duration.ofMinutes(40));
            UUID orderId = lab.insertOrder(h, (UUID) patient.get("id"), (UUID) doctor.get("id"), null, id, "URGENT",
                    doctorUser, ordered, items);
            for (Object[] item : items) {
                ipd.insertCharge(h, id, "LAB", "Lab: " + item[1], 1, (BigDecimal) item[2], orderId, doctorUser, ordered);
            }
            Instant completed = ordered.plus(Duration.ofMinutes(90 + r.nextInt(120)));
            if (completed.isBefore(Instant.now())) {
                completeOrder(h, orderId, params, r, labTechId, ordered.plus(Duration.ofMinutes(15)), completed);
            } else {
                jdbc.update("UPDATE lab_orders SET status = 'COLLECTED', collected_at = ?, collected_by = ? WHERE id = ?",
                        Db.ts(ordered.plus(Duration.ofMinutes(15))), labTechId, orderId);
            }
        }

        // Ward medicines issued by the pharmacy and charged to the stay.
        if (wardMedicines.size() >= 4) {
            List<SaleLineRequest> lines = new ArrayList<>();
            Set<UUID> picked = new HashSet<>();
            int n = 2 + r.nextInt(3);
            while (lines.size() < n) {
                UUID m = (UUID) wardMedicines.get(r.nextInt(wardMedicines.size())).get("id");
                if (picked.add(m)) lines.add(new SaleLineRequest(m, 2 + r.nextInt(10)));
            }
            Instant issued = admitted.plus(Duration.ofHours(1));
            UUID saleId = pharmacy.createSale(h, (UUID) patient.get("id"), null, null, id, lines, null, null,
                    "demo-ipd-" + id, pharmacistId, issued);
            Map<String, Object> s = jdbc.queryForMap("SELECT sale_number, total FROM pharmacy_sales WHERE id = ?", saleId);
            ipd.insertCharge(h, id, "PHARMACY", "Pharmacy issue " + s.get("sale_number"), 1, (BigDecimal) s.get("total"),
                    saleId, pharmacistId, issued);
        }

        if (discharged != null) {
            jdbc.update("""
                    UPDATE admissions SET status = 'DISCHARGED', discharged_at = ?, final_diagnosis = ?, course_in_hospital = ?,
                        discharge_advice = ?, condition_at_discharge = ?, follow_up_date = ?, discharged_by = ?
                    WHERE id = ?
                    """, Db.ts(discharged), c.diagnosis(), c.course(), c.advice(), "Stable, walking, taking orals",
                    IndiaTime.dateOf(discharged).plusDays(7), doctorUser, id);
            // Settle the bill at discharge.
            BigDecimal due = billTotal(h, id).subtract(paid(id));
            if (due.signum() > 0) {
                payment(h, id, "PAYMENT", due, r, cashierId, discharged.minus(Duration.ofMinutes(30)));
            }
        }
    }

    private void note(UUID h, UUID admissionId, String kind, UUID author, String text, Random r, Instant at, boolean firstDay) {
        boolean fever = firstDay && r.nextBoolean();
        jdbc.update("""
                INSERT INTO ipd_notes (id, hospital_id, admission_id, kind, author_id, note, temperature_c, pulse,
                    bp_systolic, bp_diastolic, spo2, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, kind, author, text,
                BigDecimal.valueOf(fever ? 380 + r.nextInt(15) : 365 + r.nextInt(9), 1), (fever ? 96 : 72) + r.nextInt(18),
                110 + r.nextInt(30), 70 + r.nextInt(15), (fever ? 93 : 96) + r.nextInt(4), Db.ts(at));
    }

    private void payment(UUID h, UUID admissionId, String kind, BigDecimal amount, Random r, UUID cashierId, Instant at) {
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(at));
        String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(h, "RCP:" + fy));
        int roll = r.nextInt(100);
        String mode = roll < 55 ? "UPI" : roll < 80 ? "CARD" : "CASH";
        jdbc.update("""
                INSERT INTO ipd_payments (id, hospital_id, admission_id, receipt_number, kind, amount, mode, reference,
                    idempotency_key, received_by, received_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, receipt, kind, amount.setScale(2, RoundingMode.HALF_UP), mode,
                mode.equals("CASH") ? null : (mode.equals("UPI") ? "UTR" : "APP") + (100000 + r.nextInt(899999)),
                "demo-" + UUID.randomUUID(), cashierId, Db.ts(at));
    }

    private BigDecimal billTotal(UUID h, UUID admissionId) {
        BigDecimal charges = jdbc.queryForObject("SELECT COALESCE(sum(amount), 0) FROM ipd_charges WHERE admission_id = ?",
                BigDecimal.class, admissionId);
        BigDecimal beds = jdbc.queryForObject("""
                SELECT COALESCE(sum(daily_rate * GREATEST(1, CEIL(EXTRACT(EPOCH FROM (COALESCE(to_at, now()) - from_at)) / 86400.0))), 0)
                FROM bed_stays WHERE admission_id = ?
                """, BigDecimal.class, admissionId);
        return (charges == null ? BigDecimal.ZERO : charges).add(beds == null ? BigDecimal.ZERO : beds).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal paid(UUID admissionId) {
        BigDecimal paid = jdbc.queryForObject("SELECT COALESCE(sum(amount), 0) FROM ipd_payments WHERE admission_id = ?",
                BigDecimal.class, admissionId);
        return paid == null ? BigDecimal.ZERO : paid;
    }

    private static String bedKey(Map<String, Object> bed) {
        String type = (String) bed.get("ward_type");
        String ward = ((String) bed.get("ward_name")).toLowerCase();
        if (ward.contains("paediatric")) return "PICU";
        if (!"GENERAL".equals(type)) return type;
        if (ward.contains("maternity")) return "MATERNITY";
        return ward.contains("female") ? "GENERAL:FEMALE" : "GENERAL:MALE";
    }

    private Map<String, Object> pickBed(Map<String, List<Map<String, Object>>> bedsByType, Case c, String gender,
                                        Random r, boolean unused) {
        String type = switch (c.wardHint()) {
            case "ICU" -> "ICU";
            case "PICU" -> "PICU";
            case "PRIVATE" -> "PRIVATE";
            case "SEMI_PRIVATE" -> "SEMI_PRIVATE";
            default -> c.department().equals("Obstetrics & Gynaecology") ? "MATERNITY"
                    : (r.nextBoolean() ? "GENERAL:MALE" : "GENERAL:FEMALE");
        };
        List<Map<String, Object>> beds = bedsByType.getOrDefault(type, List.of());
        return beds.isEmpty() ? null : beds.get(r.nextInt(beds.size()));
    }

    private static Case pickCaseFor(String bedType, Map<String, Object> bed, Random r) {
        List<Case> fits = new ArrayList<>();
        for (Case c : CASES) {
            boolean obgyn = c.department().equals("Obstetrics & Gynaecology");
            boolean child = c.department().equals("Paediatrics");
            boolean critical = c.wardHint().equals("ICU") || c.wardHint().equals("PICU");
            boolean ok = switch (bedType) {
                case "ICU" -> !child && (c.wardHint().equals("ICU") || c.diagnosis().startsWith("Dengue") || c.diagnosis().startsWith("Hypertensive"));
                case "PICU" -> child;
                case "MATERNITY" -> obgyn;
                case "GENERAL:MALE" -> !obgyn && !critical;
                default -> !critical;
            };
            if (ok) fits.add(c);
        }
        return fits.get(r.nextInt(fits.size()));
    }

    private Map<String, Object> pickPatient(List<Map<String, Object>> patients, Set<UUID> used, Case c, Random r, boolean any) {
        return pickPatient(patients, used, c, r, any, null);
    }

    private Map<String, Object> pickPatient(List<Map<String, Object>> patients, Set<UUID> used, Case c, Random r,
                                            boolean any, String gender) {
        LocalDate today = IndiaTime.today();
        String wanted = c.department().equals("Obstetrics & Gynaecology") ? "FEMALE" : gender;
        for (int attempt = 0; attempt < 400; attempt++) {
            Map<String, Object> p = patients.get(r.nextInt(patients.size()));
            UUID id = (UUID) p.get("id");
            if (used.contains(id)) continue;
            int age = Db.ageOn(toDate(p.get("date_of_birth")), today);
            boolean child = age < 14;
            if (c.department().equals("Paediatrics") != child) continue;
            if (c.department().equals("Obstetrics & Gynaecology") && (age < 18 || age > 45)) continue;
            if (wanted != null && !wanted.equals(p.get("gender"))) continue;
            used.add(id);
            return p;
        }
        return null;
    }

    // ------------------------------------------------------------------ today's lab

    private void todayLab(UUID h, Random r, UUID labTechId) {
        Instant dayStart = IndiaTime.startOf(IndiaTime.today());
        if (count("SELECT count(*) FROM lab_orders WHERE hospital_id = ? AND admission_id IS NULL AND consultation_id IS NULL", h) > 0) {
            return;
        }
        Map<String, Map<String, Object>> tests = testsByKey(h);
        Map<UUID, List<ParameterView>> params = lab.parametersByTest(h);
        List<Map<String, Object>> doctors = jdbc.queryForList("SELECT id FROM doctors WHERE hospital_id = ? AND active", h);
        List<UUID> patients = jdbc.queryForList("""
                SELECT id FROM patients p WHERE hospital_id = ?
                  AND NOT EXISTS (SELECT 1 FROM admissions a WHERE a.patient_id = p.id AND a.status = 'ADMITTED')
                ORDER BY created_at DESC LIMIT 60
                """, UUID.class, h);
        if (patients.isEmpty() || doctors.isEmpty()) return;
        String[][] panels = {{"CBC"}, {"FBS", "LIPID"}, {"TFT"}, {"KFT", "ELEC"}, {"HBA1C"}, {"URINE"}, {"CBC", "CRP"}, {"LFT"}};
        Instant now = Instant.now();
        for (int i = 0; i < 8; i++) {
            List<Object[]> items = new ArrayList<>();
            for (String code : panels[i]) {
                Map<String, Object> t = tests.get(key(code));
                if (t != null) items.add(new Object[]{t.get("id"), t.get("name"), t.get("price")});
            }
            Instant ordered = dayStart.plus(Duration.ofHours(9)).plus(Duration.ofMinutes(25L * i));
            if (ordered.isAfter(now)) ordered = now.minus(Duration.ofMinutes(5L * (8 - i)));
            UUID orderId = lab.insertOrder(h, patients.get(i * 7 % patients.size()), (UUID) doctors.get(i % doctors.size()).get("id"),
                    null, null, i == 1 ? "URGENT" : "ROUTINE", labTechId, ordered, items);
            if (i < 3) {
                Instant completed = ordered.plus(Duration.ofMinutes(70));
                if (completed.isAfter(now)) completed = now;
                completeOrder(h, orderId, params, r, labTechId, ordered.plus(Duration.ofMinutes(10)), completed);
            } else if (i < 5) {
                jdbc.update("UPDATE lab_orders SET status = 'COLLECTED', collected_at = ?, collected_by = ? WHERE id = ?",
                        Db.ts(ordered.plus(Duration.ofMinutes(10)).isAfter(now) ? now : ordered.plus(Duration.ofMinutes(10))),
                        labTechId, orderId);
            }
        }
    }

    // ------------------------------------------------------------------ pharmacy history

    /** About two thirds of the last week's prescriptions were filled at the hospital pharmacy. */
    private void pastPharmacySales(UUID h, Random r, UUID pharmacistId) {
        if (count("SELECT count(*) FROM pharmacy_sales WHERE hospital_id = ? AND consultation_id IS NOT NULL", h) > 0) {
            return;
        }
        Map<String, Map<String, Object>> medicineByName = new LinkedHashMap<>();
        for (Map<String, Object> m : jdbc.queryForList("SELECT id, name, strength, form FROM medicines WHERE hospital_id = ?", h)) {
            medicineByName.put(PharmacyService.display((String) m.get("name"), (String) m.get("strength"), (String) m.get("form"))
                    .toLowerCase(), m);
        }
        List<Map<String, Object>> consultations = jdbc.queryForList("""
                SELECT id, patient_id, finalized_at FROM consultations
                WHERE hospital_id = ? AND status = 'FINALIZED' AND finalized_at >= ? AND finalized_at < ?
                ORDER BY finalized_at
                """, h, Db.ts(IndiaTime.startOf(IndiaTime.today().minusDays(7))), Db.ts(IndiaTime.startOf(IndiaTime.today())));
        int sold = 0;
        for (Map<String, Object> c : consultations) {
            if (r.nextInt(100) >= 65) continue;
            List<SaleLineRequest> lines = new ArrayList<>();
            for (Map<String, Object> item : jdbc.queryForList(
                    "SELECT medicine_name, frequency, duration FROM prescription_items WHERE consultation_id = ?", c.get("id"))) {
                Map<String, Object> m = medicineByName.get(((String) item.get("medicine_name")).toLowerCase().trim());
                if (m == null) continue;
                Integer qty = PharmacyService.suggestQuantity((String) m.get("form"), (String) item.get("frequency"),
                        (String) item.get("duration"));
                if (qty != null) lines.add(new SaleLineRequest((UUID) m.get("id"), Math.min(qty, 60)));
            }
            if (lines.isEmpty()) continue;
            Instant at = toInstant(c.get("finalized_at")).plus(Duration.ofMinutes(8 + r.nextInt(20)));
            int roll = r.nextInt(100);
            String mode = roll < 55 ? "UPI" : roll < 90 ? "CASH" : "CARD";
            try {
                pharmacy.createSale(h, (UUID) c.get("patient_id"), null, (UUID) c.get("id"), null, lines, mode, null,
                        "demo-rx-" + c.get("id"), pharmacistId, at);
                sold++;
            } catch (RuntimeException e) {
                // Not enough stock for this one: the patient bought it outside. Nothing to record.
            }
        }
        log.info("Demo pharmacy: {} past prescription sales", sold);
    }

    // ------------------------------------------------------------------ helpers

    private static final List<String> ATTENDANTS = List.of("Sunil (son)", "Meena (wife)", "Rajesh (husband)",
            "Kavita (daughter)", "Ganesh (brother)", "Asha (mother)", "Prakash (father)");

    private static final List<String> ROUND_NOTES = List.of(
            "Feels better today. Afebrile overnight. Continue present treatment.",
            "Vitals stable. Eating well. Plan to shift to oral medicines tomorrow.",
            "Mild pain at the site, otherwise comfortable. Continue antibiotics and pain relief.",
            "Reports reviewed. Improving steadily. Mobilise as tolerated.",
            "No fresh complaints. Fluids reduced. Watch urine output.",
            "Slept well. Appetite better. Likely discharge in 1-2 days if stable.");

    private static final List<String> NURSING_NOTES = List.of(
            "Medicines given on time. Patient comfortable.", "IV line patent, site clean.",
            "Took full diet. Ambulated with support.", "Slept well, no complaints overnight.",
            "Intake and output charted. Relatives updated.");

    private int count(String sql, UUID h) {
        Integer n = jdbc.queryForObject(sql, Integer.class, h);
        return n == null ? 0 : n;
    }

    private Map<String, Map<String, Object>> testsByKey(UUID h) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Map<String, Object> t : jdbc.queryForList("SELECT id, code, name, price FROM lab_tests WHERE hospital_id = ?", h)) {
            out.put(key((String) t.get("code")), t);
            out.put(key((String) t.get("name")), t);
        }
        return out;
    }

    private static String key(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9]", "");
    }

    /** The JDBC driver hands back timestamptz values as java.sql.Timestamp in plain row maps. */
    private static Instant toInstant(Object value) {
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        if (value instanceof java.time.OffsetDateTime o) return o.toInstant();
        if (value instanceof Instant i) return i;
        throw new IllegalStateException("Unexpected time value " + value);
    }

    private static LocalDate toDate(Object value) {
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        if (value instanceof LocalDate d) return d;
        return LocalDate.parse(value.toString());
    }
}
