package com.medicore.hms.demo;

import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.ipd.IpdService;
import com.medicore.hms.radiology.RadiologyBilling;
import com.medicore.hms.radiology.RadiologyService;
import com.medicore.hms.tenant.Hospital;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Demo data for radiology: the imaging catalogue with Chopda prices and normal-report templates, about four months
 * of X-rays and ultrasounds (walk-ins referred by outside doctors or the hospital's antenatal clinic, and inpatients), and a
 * Form F for every obstetric ultrasound, so the monthly PC&PNDT report has something in it. Every person is
 * synthetic, and so are the outside doctors' names. Each part is added only if it is still missing.
 */
@Component
@Profile("demo")
public class DemoRadiology {

    private static final Logger log = LoggerFactory.getLogger(DemoRadiology.class);

    /** name | modality | price | obstetric | normal findings | normal impression. */
    static final List<String[]> STUDIES = List.of(
            new String[]{"X-ray chest PA", "XRAY", "350", "N",
                    "Both lung fields are clear. No consolidation, collapse, mass or nodule.\nBoth hila are normal.\n"
                            + "Cardiac size and shape are normal (CTR less than 0.5).\nBoth costophrenic angles and domes of the "
                            + "diaphragm are clear.\nTrachea is central. Bony thorax and soft tissues are normal.",
                    "Normal chest radiograph."},
            new String[]{"X-ray knee AP and lateral", "XRAY", "500", "N",
                    "Normal alignment of the knee joint.\nJoint spaces are maintained in all compartments.\n"
                            + "No fracture, dislocation or bony lesion. No osteophytes.\nPatella is normal in position.\nSoft tissues are normal.",
                    "No bony abnormality of the knee."},
            new String[]{"X-ray LS spine AP and lateral", "XRAY", "600", "N",
                    "Normal lumbar lordosis.\nVertebral bodies are normal in height, alignment and bone density.\n"
                            + "Intervertebral disc spaces are maintained.\nPedicles and posterior elements are normal. No spondylolisthesis.\n"
                            + "Sacroiliac joints are normal.",
                    "Normal lumbosacral spine."},
            new String[]{"X-ray hand and wrist AP and oblique", "XRAY", "400", "N",
                    "Bones of the hand and wrist are normal in alignment and density.\nNo fracture or dislocation.\n"
                            + "Carpal bones and joint spaces are normal.\nSoft tissues are normal.",
                    "No bony injury of the hand and wrist."},
            new String[]{"USG abdomen and pelvis", "USG", "1000", "N",
                    "Liver: normal in size, uniform echotexture, no focal lesion. Intrahepatic biliary radicles not dilated.\n"
                            + "Gall bladder: well distended, normal wall, no calculus. CBD normal in calibre.\n"
                            + "Pancreas and spleen: normal in size and echotexture.\n"
                            + "Kidneys: both normal in size and position, normal corticomedullary differentiation, no calculus or hydronephrosis.\n"
                            + "Urinary bladder: well distended, normal wall, no calculus.\n"
                            + "Pelvic organs: normal for age. No mass.\nNo free fluid. No significant lymph nodes.",
                    "No abnormality detected on ultrasound of the abdomen and pelvis."},
            new String[]{"USG KUB (kidneys, ureters, bladder)", "USG", "800", "N",
                    "Right kidney: normal in size and position, normal corticomedullary differentiation. No calculus, no hydronephrosis.\n"
                            + "Left kidney: normal in size and position, normal corticomedullary differentiation. No calculus, no hydronephrosis.\n"
                            + "Ureters: not dilated.\nUrinary bladder: well distended, normal wall, no calculus. Post-void residue insignificant.",
                    "Normal ultrasound of the kidneys, ureters and bladder."},
            new String[]{"USG obstetric: early pregnancy (dating and viability)", "USG", "800", "Y",
                    "Single gestational sac in the uterine cavity. Yolk sac seen.\nFoetal pole with cardiac activity. FHR ___ bpm.\n"
                            + "CRL ___ mm, corresponding to ___ weeks ___ days.\nNo subchorionic collection.\n"
                            + "Both ovaries normal. No adnexal mass. No free fluid in the pouch of Douglas.",
                    "Single live intrauterine pregnancy of ___ weeks ___ days."},
            new String[]{"USG obstetric: NT scan (11 to 13+6 weeks)", "USG", "1500", "Y",
                    "Single live intrauterine foetus. FHR ___ bpm.\nCRL ___ mm, corresponding to ___ weeks ___ days.\n"
                            + "Nuchal translucency ___ mm. Nasal bone seen.\nPlacenta: ___, not low lying. Liquor adequate.\n"
                            + "No gross structural abnormality seen at this gestation.",
                    "Single live intrauterine foetus of ___ weeks ___ days. Nuchal translucency within normal limits."},
            new String[]{"USG obstetric: anomaly scan (18 to 22 weeks)", "USG", "2000", "Y",
                    "Single live intrauterine foetus. FHR ___ bpm.\nBiometry: BPD ___ mm, HC ___ mm, AC ___ mm, FL ___ mm, "
                            + "corresponding to ___ weeks ___ days. EFW ___ g.\nHead and brain, face and lips, spine, heart "
                            + "(four-chamber view and outflow tracts), abdominal wall, stomach, kidneys, bladder and limbs: seen, appear normal.\n"
                            + "Placenta: ___, not low lying. Liquor adequate. Cervical length ___ mm.",
                    "Single live intrauterine foetus of ___ weeks ___ days. No structural anomaly seen on this scan."},
            new String[]{"USG obstetric: growth scan", "USG", "1200", "Y",
                    "Single live intrauterine foetus, ___ presentation. FHR ___ bpm.\nBiometry: BPD ___ mm, HC ___ mm, AC ___ mm, "
                            + "FL ___ mm, corresponding to ___ weeks ___ days. EFW ___ g.\nPlacenta: ___, grade ___, not low lying.\n"
                            + "Liquor adequate, AFI ___ cm. Umbilical cord: three vessels.",
                    "Single live intrauterine foetus of ___ weeks ___ days, growth appropriate for gestation."},
            new String[]{"Venous Doppler, lower limb", "USG", "1800", "N",
                    "Common femoral, superficial femoral, popliteal and calf veins: fully compressible, normal phasic flow and augmentation.\n"
                            + "No intraluminal thrombus.\nSaphenofemoral and saphenopopliteal junctions competent. No varicosities.",
                    "No deep vein thrombosis in the limb examined."},
            new String[]{"Arterial Doppler, lower limb", "USG", "2000", "N",
                    "Common femoral, superficial femoral, popliteal, anterior and posterior tibial and dorsalis pedis arteries: "
                            + "normal calibre, triphasic waveforms, normal velocities.\nNo plaque or stenosis.",
                    "Normal arterial Doppler of the lower limb."});

    /** Abnormal reports seen often enough in a small-town hospital: study prefix | findings | impression. */
    private static final List<String[]> ABNORMAL = List.of(
            new String[]{"X-ray chest", "Homogeneous opacity in the right lower zone with air bronchogram.\nRight costophrenic angle is clear.\n"
                    + "Cardiac size is normal. Left lung is clear.", "Right lower lobe consolidation, likely pneumonia. Repeat film after treatment."},
            new String[]{"X-ray knee", "Reduced medial tibiofemoral joint space.\nMarginal osteophytes at the tibial spines and femoral condyles.\n"
                    + "Subchondral sclerosis of the medial tibial plateau.\nNo fracture. Soft tissues normal.",
                    "Osteoarthritis of the knee, mainly the medial compartment."},
            new String[]{"X-ray LS spine", "Straightening of the lumbar lordosis.\nAnterior marginal osteophytes at L3, L4 and L5.\n"
                    + "Reduced L4-L5 and L5-S1 disc spaces.\nNo listhesis or collapse.",
                    "Lumbar spondylosis with degenerative disc disease at L4-L5 and L5-S1."},
            new String[]{"X-ray hand", "Transverse fracture of the distal radius about 2 cm above the articular surface, with dorsal "
                    + "angulation of the distal fragment.\nUlnar styloid intact. Carpal alignment maintained.",
                    "Fracture of the distal radius (Colles' type)."},
            new String[]{"USG abdomen", "Liver: mildly enlarged (16.0 cm), diffusely increased echogenicity, no focal lesion.\n"
                    + "Gall bladder: multiple mobile calculi, largest about 9 mm, with acoustic shadowing. Wall 2 mm. No pericholecystic fluid.\n"
                    + "CBD 4 mm. Pancreas, spleen and both kidneys normal.\nUrinary bladder normal. No free fluid.",
                    "Cholelithiasis without cholecystitis. Grade I fatty liver."},
            new String[]{"USG KUB", "Right kidney: normal, no calculus, no hydronephrosis.\nLeft kidney: 7 mm calculus in the lower "
                    + "pole calyx. No hydronephrosis.\nUreters not dilated. Urinary bladder normal.",
                    "Left renal calculus, 7 mm, lower pole, without hydronephrosis."},
            new String[]{"Venous Doppler", "Left popliteal and posterior tibial veins: non-compressible, distended, with echogenic "
                    + "intraluminal thrombus and absent flow.\nCommon femoral and superficial femoral veins compressible with normal flow.",
                    "Acute deep vein thrombosis of the left popliteal and posterior tibial veins."});

    // Synthetic people. The outside doctors are fictional names with fictional clinics.
    private static final String[] WOMEN = {"Pooja", "Kavita", "Sonali", "Ashwini", "Jyoti", "Manisha", "Pallavi", "Rupali", "Sapna",
            "Yogita", "Dipali", "Varsha", "Swati", "Komal", "Priyanka", "Bhagyashri", "Rohini", "Sheetal", "Mayuri", "Kalyani",
            "Archana", "Snehal", "Rekha", "Vaishali", "Monali", "Shubhangi", "Nikita", "Pranali", "Harshada", "Madhuri"};
    private static final String[] MEN = {"Sachin", "Rahul", "Ganesh", "Prakash", "Yogesh", "Sandip", "Nilesh", "Mahesh", "Dinesh",
            "Vinod", "Kailas", "Bhushan", "Sunil", "Rajendra", "Ravindra", "Pankaj", "Hemant", "Manoj", "Tushar", "Kiran"};
    private static final String[] SURNAMES = {"Patil", "Mahajan", "Chaudhari", "Sonawane", "Borse", "Pawar", "Bari", "Koli",
            "Wagh", "Mali", "Jadhav", "Badgujar", "Sapkale", "Deshmukh", "Teli", "Shimpi", "Dhangar", "Sutar", "Bhoi", "Marathe"};
    private static final String[] VILLAGES = {"Chopda", "Adavad", "Dhanora", "Lasur", "Chahardi", "Godri", "Velode", "Ganpur",
            "Hated", "Vardi", "Kurvel", "Adgaon", "Mamalde", "Gorgaon", "Akulkheda", "Ghodgaon"};
    private static final String[] STREETS = {"Ward no. 3", "Near Maruti Mandir", "Gandhi Chowk", "Mali Galli", "Shivaji Nagar",
            "Station Road", "Near Gram Panchayat", "Bhoi Wada", "Patil Wada", "Near ZP School"};
    private static final String[][] OUTSIDE_DOCTORS = {
            {"Dr. Meena Wani (MBBS, DGO)", "Wani Maternity Clinic, Main Road, Chopda"},
            {"Dr. Anil Sonar (BAMS)", "Sonar Clinic, Bus Stand Road, Adavad"},
            {"Dr. Kishor Bhavsar (MBBS)", "Bhavsar Hospital, Yawal Road, Chopda"},
            {"Dr. Sunita Thakare (BHMS)", "Shree Clinic, Gandhi Chowk, Dhanora"},
            {"Dr. Prashant Kolhe (MBBS, D.Ortho)", "Kolhe Bone Clinic, Station Road, Chopda"}};

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final IpdService ipd;
    private final RadiologyService radiology;

    public DemoRadiology(JdbcTemplate jdbc, CounterService counters, IpdService ipd, RadiologyService radiology) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.ipd = ipd;
        this.radiology = radiology;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        catalogue(h);
        if (count("SELECT count(*) FROM imaging_orders WHERE hospital_id = ?", h) > 0) {
            return;
        }
        Ctx c = context(hospital);
        if (c == null) {
            return;
        }
        Random r = new Random(hospital.getCode().hashCode() * 41L + 11);
        pastStudies(c, r);
        inpatients(c, r);
        today(c, r);
        monthlyReportsSent(c);
        log.info("Demo radiology: {} studies, {} Form F",
                count("SELECT count(*) FROM imaging_orders WHERE hospital_id = ?", h),
                count("SELECT count(*) FROM form_f WHERE hospital_id = ?", h));
    }

    private void catalogue(UUID h) {
        if (count("SELECT count(*) FROM imaging_studies WHERE hospital_id = ?", h) > 0) {
            return;
        }
        int order = 0;
        for (String[] s : STUDIES) {
            jdbc.update("""
                    INSERT INTO imaging_studies (id, hospital_id, name, modality, price, obstetric, template_findings,
                        template_impression, sort_order)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, s[0], s[1], new BigDecimal(s[2]), "Y".equals(s[3]), s[4], s[5], order++);
        }
    }

    // ------------------------------------------------------------------ context

    private record Ctx(UUID h, String code, Map<String, Map<String, Object>> studies, UUID labTech, UUID nurse,
                       UUID cashier, UUID reception, UUID drSharad, UUID drSharadUser, UUID drPratibha,
                       UUID drPratibhaUser, UUID drBharat, UUID drBharatUser, LocalDate paymentsStop) {
    }

    private Ctx context(Hospital hospital) {
        UUID h = hospital.getId();
        Map<String, Map<String, Object>> studies = new HashMap<>();
        for (Map<String, Object> s : jdbc.queryForList(
                "SELECT id, name, modality, price, obstetric, template_findings, template_impression FROM imaging_studies WHERE hospital_id = ?", h)) {
            studies.put((String) s.get("name"), s);
        }
        UUID labTech = user(h, "lab@patilhospital.demo");
        UUID nurse = user(h, "nurse@patilhospital.demo");
        UUID cashier = user(h, "cashier@patilhospital.demo");
        UUID reception = user(h, "reception@patilhospital.demo");
        UUID[] sharad = doctor(h, "doctor@patilhospital.demo");
        UUID[] pratibha = doctor(h, "dr.pratibha@patilhospital.demo");
        UUID[] bharat = doctor(h, "dr.bharat@patilhospital.demo");
        if (labTech == null || nurse == null || cashier == null || reception == null || sharad == null || pratibha == null
                || bharat == null) {
            return null;
        }
        // Days already closed at the cash desk get no new payments, so their totals still match.
        LocalDate firstClosed = jdbc.queryForObject("SELECT min(business_date) FROM cash_day_closes WHERE hospital_id = ?",
                LocalDate.class, h);
        return new Ctx(h, hospital.getCode(), studies, labTech, nurse, cashier, reception, sharad[0], sharad[1],
                pratibha[0], pratibha[1], bharat[0], bharat[1], firstClosed);
    }

    // ------------------------------------------------------------------ the past months

    private void pastStudies(Ctx c, Random r) {
        LocalDate today = IndiaTime.today();
        LocalDate start = today.minusDays(118);
        List<UUID[]> pool = patientPool(c, r);
        // Pregnant women followed through their scans: dating, NT, anomaly and growth, at the usual weeks.
        List<Scan> scans = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            LocalDate lmp = start.minusWeeks(36).plusDays(r.nextInt(7 * 36 + 110));
            UUID[] woman = null;
            // Week of pregnancy the scan starts at, and how many days later it may be done.
            int[][] plan = {{6, 21}, {11, 18}, {18, 25}, {28, 63}};
            String[] kinds = {"USG obstetric: early pregnancy (dating and viability)", "USG obstetric: NT scan (11 to 13+6 weeks)",
                    "USG obstetric: anomaly scan (18 to 22 weeks)", "USG obstetric: growth scan"};
            for (int k = 0; k < plan.length; k++) {
                LocalDate day = lmp.plusWeeks(plan[k][0]).plusDays(r.nextInt(plan[k][1] + 1));
                if (day.isBefore(start) || !day.isBefore(today) || r.nextInt(10) < 4 || !paymentsAllowed(c, day)) continue;
                if (woman == null) woman = newWoman(c, r, lmp, day.minusDays(10));
                scans.add(new Scan(day, kinds[k], woman, lmp));
            }
        }
        scans.sort((a, b) -> a.day().compareTo(b.day()));
        int scanIndex = 0;
        for (LocalDate day = start; day.isBefore(today); day = day.plusDays(1)) {
            if (!paymentsAllowed(c, day)) continue;
            boolean sunday = day.getDayOfWeek() == java.time.DayOfWeek.SUNDAY;
            int xrays = sunday ? r.nextInt(2) : 2 + r.nextInt(3);
            for (int i = 0; i < xrays; i++) {
                String study = pick(r, "X-ray chest PA", "X-ray chest PA", "X-ray knee AP and lateral", "X-ray LS spine AP and lateral",
                        "X-ray hand and wrist AP and oblique");
                outpatient(c, r, day, study, pool.get(r.nextInt(pool.size())), null);
            }
            int usg = sunday ? 0 : r.nextInt(3);
            for (int i = 0; i < usg; i++) {
                String study = pick(r, "USG abdomen and pelvis", "USG abdomen and pelvis", "USG KUB (kidneys, ureters, bladder)",
                        "Venous Doppler, lower limb", "Arterial Doppler, lower limb");
                outpatient(c, r, day, study, pool.get(r.nextInt(pool.size())), null);
            }
            while (scanIndex < scans.size() && scans.get(scanIndex).day().equals(day)) {
                Scan s = scans.get(scanIndex++);
                outpatient(c, r, day, s.study(), s.woman(), s);
            }
        }
    }

    private record Scan(LocalDate day, String study, UUID[] woman, LocalDate lmp) {
    }

    /** One outpatient study on a past day: walk-in with its own paid bill, performed, reported and signed. */
    private void outpatient(Ctx c, Random r, LocalDate day, String studyName, UUID[] patient, Scan scan) {
        Map<String, Object> study = c.studies().get(studyName);
        if (study == null) return;
        boolean usg = "USG".equals(study.get("modality"));
        Instant ordered = at(day, 9 + r.nextInt(9), r.nextInt(60));
        boolean self = r.nextInt(10) < 3;
        String[] outside = OUTSIDE_DOCTORS[r.nextInt(OUTSIDE_DOCTORS.length)];
        String[] referral = scan != null && r.nextInt(2) == 0
                ? new String[]{"Dr. Pratibha Patil (MBBS, DGO)", "Patil Hospital antenatal clinic, Chopda"} : outside;
        UUID id = radiology.insertOrder(c.h(), patient[0], study, "WALK_IN", null, null, null, self ? null : referral[0],
                self ? null : referral[1], self, note(studyName, r), false, c.reception(), ordered);
        billWalkIn(c, r, id, patient[0], RadiologyBilling.lineText(studyName), (BigDecimal) study.get("price"), ordered, true);
        Instant performed = ordered.plus(Duration.ofMinutes(20 + r.nextInt(70)));
        UUID[] doctor = reportingDoctor(c, studyName);
        if (scan != null) {
            formF(c, r, id, patient, scan, referral, self, ordered, performed);
        }
        String[] text = report(study, studyName, r, scan, performed);
        perform(c, id, usg ? doctor[1] : (r.nextInt(4) == 0 ? c.nurse() : c.labTech()), usg ? doctor[0] : null, performed);
        sign(c, id, text, doctor, performed.plus(Duration.ofMinutes(15 + r.nextInt(90))));
    }

    private void inpatients(Ctx c, Random r) {
        List<Map<String, Object>> open = jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.doctor_id, a.admitted_at, w.name AS ward FROM admissions a
                JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY a.admitted_at LIMIT 6
                """, c.h());
        Instant now = Instant.now();
        for (Map<String, Object> a : open) {
            String ward = String.valueOf(a.get("ward"));
            String studyName = ward.contains("Matern") ? "USG abdomen and pelvis"
                    : r.nextInt(3) == 0 ? "X-ray knee AP and lateral" : "X-ray chest PA";
            Map<String, Object> study = c.studies().get(studyName);
            Instant admitted = ((java.sql.Timestamp) a.get("admitted_at")).toInstant();
            Instant ordered = admitted.plus(Duration.ofHours(2));
            if (ordered.isAfter(now.minus(Duration.ofHours(2)))) continue;
            UUID id = radiology.insertOrder(c.h(), (UUID) a.get("patient_id"), study, "IPD", null, (UUID) a.get("id"),
                    (UUID) a.get("doctor_id"), null, null, false, "Inpatient: " + ward, false, userOfDoctor((UUID) a.get("doctor_id")), ordered);
            ipd.insertCharge(c.h(), (UUID) a.get("id"), "RADIOLOGY", RadiologyBilling.lineText(studyName), 1,
                    (BigDecimal) study.get("price"), id, c.reception(), ordered);
            jdbc.update("UPDATE imaging_orders SET ipd_charged = TRUE WHERE id = ?", id);
            Instant performed = ordered.plus(Duration.ofMinutes(40));
            boolean usg = "USG".equals(study.get("modality"));
            UUID[] doctor = reportingDoctor(c, studyName);
            perform(c, id, usg ? doctor[1] : c.labTech(), usg ? doctor[0] : null, performed);
            sign(c, id, report(study, studyName, r, null, performed), doctor, performed.plus(Duration.ofMinutes(50)));
        }
    }

    /** Today's worklist: studies waiting, one done and waiting for its report, Form Fs at each step. */
    private void today(Ctx c, Random r) {
        LocalDate day = IndiaTime.today();
        Instant now = Instant.now();
        Instant morning = at(day, 9, 30);
        if (morning.isAfter(now.minus(Duration.ofMinutes(30)))) {
            morning = now.minus(Duration.ofHours(3));
        }
        List<UUID[]> pool = patientPool(c, r);
        // An X-ray done and waiting for the doctor's report.
        UUID done = order(c, r, pool.get(0), "X-ray chest PA", morning, false);
        perform(c, done, c.labTech(), null, morning.plus(Duration.ofMinutes(25)));
        // One reported already this morning.
        UUID signed = order(c, r, pool.get(3), "X-ray hand and wrist AP and oblique", morning.minus(Duration.ofMinutes(40)), true);
        perform(c, signed, c.nurse(), null, morning.minus(Duration.ofMinutes(25)));
        Map<String, Object> hand = c.studies().get("X-ray hand and wrist AP and oblique");
        sign(c, signed, new String[]{(String) hand.get("template_findings"), (String) hand.get("template_impression")},
                reportingDoctor(c, "X-ray hand"), morning.minus(Duration.ofMinutes(5)));
        // X-rays and an ultrasound waiting.
        order(c, r, pool.get(1), "X-ray knee AP and lateral", morning.plus(Duration.ofMinutes(50)), false);
        order(c, r, pool.get(2), "USG abdomen and pelvis", morning.plus(Duration.ofMinutes(70)), true);
        // A pregnant woman just booked: Section A still to complete.
        UUID[] w1 = newWoman(c, r, day.minusWeeks(12).minusDays(3), day.minusDays(1));
        UUID o1 = order(c, r, w1, "USG obstetric: NT scan (11 to 13+6 weeks)", morning.plus(Duration.ofMinutes(80)), false);
        jdbc.update("UPDATE form_f SET relative_relation = NULL, relative_name = NULL WHERE order_id = ?", o1);
        // Another with Section A and her declaration done: ready for the scan.
        UUID[] w2 = newWoman(c, r, day.minusWeeks(20).minusDays(2), day.minusDays(1));
        UUID o2 = order(c, r, w2, "USG obstetric: anomaly scan (18 to 22 weeks)", morning.plus(Duration.ofMinutes(40)), false);
        jdbc.update("UPDATE form_f SET declaration_signed = TRUE, declaration_at = ?, declaration_witness = 'Rekha Patil (staff nurse)', "
                        + "declaration_language = 'mr', declaration_recorded_by = ?, serial_number = ? WHERE order_id = ?",
                Db.ts(morning.plus(Duration.ofMinutes(55))), c.nurse(), serial(c, day), o2);
    }

    /** The monthly reports of the past months, sent to the Appropriate Authority in the first days of the next month. */
    private void monthlyReportsSent(Ctx c) {
        java.time.YearMonth current = java.time.YearMonth.from(IndiaTime.today());
        for (int back = 3; back >= 1; back--) {
            java.time.YearMonth m = current.minusMonths(back);
            Integer n = jdbc.queryForObject("""
                    SELECT count(*) FROM form_f WHERE hospital_id = ? AND declaration_at >= ? AND declaration_at < ?
                    """, Integer.class, c.h(), Db.ts(IndiaTime.startOf(m.atDay(1))), Db.ts(IndiaTime.startOf(m.plusMonths(1).atDay(1))));
            if (n == null || n == 0) continue;
            LocalDate sent = m.plusMonths(1).atDay(2 + back % 3);
            jdbc.update("""
                    INSERT INTO form_f_monthly_reports (id, hospital_id, report_month, form_count, sent_on, reference, recorded_by, recorded_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), c.h(), m.atDay(1), n, sent, "Handed over at the office, inward no. " + (400 + back * 37),
                    user(c.h(), "admin@patilhospital.demo"), Db.ts(at(sent, 16, 10)));
        }
    }

    private UUID order(Ctx c, Random r, UUID[] patient, String studyName, Instant at, boolean urgent) {
        Map<String, Object> study = c.studies().get(studyName);
        String[] outside = OUTSIDE_DOCTORS[r.nextInt(OUTSIDE_DOCTORS.length)];
        UUID id = radiology.insertOrder(c.h(), patient[0], study, "WALK_IN", null, null, null, outside[0], outside[1], false,
                note(studyName, r), urgent, c.reception(), at);
        billWalkIn(c, r, id, patient[0], RadiologyBilling.lineText(studyName), (BigDecimal) study.get("price"), at, false);
        if (Boolean.TRUE.equals(study.get("obstetric"))) {
            formF(c, r, id, patient, new Scan(IndiaTime.today(), studyName, patient, lmpOf(patient)), outside, false, at, null);
        }
        return id;
    }

    // ------------------------------------------------------------------ pieces

    private void perform(Ctx c, UUID id, UUID userId, UUID doctorId, Instant at) {
        jdbc.update("UPDATE imaging_orders SET status = 'PERFORMED', performed_at = ?, performed_by = ?, performing_doctor_id = ? "
                + "WHERE id = ?", Db.ts(at), userId, doctorId, id);
    }

    private void sign(Ctx c, UUID id, String[] text, UUID[] doctor, Instant at) {
        jdbc.update("""
                UPDATE imaging_orders SET status = 'REPORTED', findings = ?, impression = ?, report_saved_at = ?, signed_at = ?,
                    reported_by = ?, reporting_doctor_id = ?
                WHERE id = ?
                """, text[0], text[1], Db.ts(at), Db.ts(at), doctor[1], doctor[0], id);
    }

    /** A walk-in bill, paid at the counter on a past day (UPI or cash), or left for the cashier today. */
    private void billWalkIn(Ctx c, Random r, UUID orderId, UUID patientId, String line, BigDecimal price, Instant at, boolean paid) {
        LocalDate day = IndiaTime.dateOf(at);
        String fy = IndiaTime.financialYear(day);
        String number = "INV/" + fy + "/" + String.format("%06d", counters.next(c.h(), "INV:" + fy));
        UUID invoiceId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO invoices (id, hospital_id, invoice_number, appointment_id, patient_id, subtotal, discount_status,
                    total_amount, paid_amount, status, created_by, created_at)
                VALUES (?, ?, ?, NULL, ?, ?, 'NONE', ?, ?, ?, ?, ?)
                """, invoiceId, c.h(), number, patientId, price, price, paid ? price : BigDecimal.ZERO, paid ? "PAID" : "UNPAID",
                c.reception(), Db.ts(at));
        jdbc.update("""
                INSERT INTO invoice_lines (id, hospital_id, invoice_id, line_type, description, quantity, unit_price, amount, created_at)
                VALUES (?, ?, ?, 'RADIOLOGY', ?, 1, ?, ?, ?)
                """, UUID.randomUUID(), c.h(), invoiceId, line, price, price, Db.ts(at));
        jdbc.update("UPDATE imaging_orders SET invoice_id = ? WHERE id = ?", invoiceId, orderId);
        if (paid) {
            String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(c.h(), "RCP:" + fy));
            String mode = r.nextInt(10) < 4 ? "UPI" : "CASH";
            jdbc.update("""
                    INSERT INTO payments (id, hospital_id, invoice_id, receipt_number, amount, mode, reference, idempotency_key,
                        received_by, received_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), c.h(), invoiceId, receipt, price, mode,
                    mode.equals("UPI") ? "UTR" + (100000000 + r.nextInt(899999999)) : null, "demo-rad-" + UUID.randomUUID(),
                    c.cashier(), Db.ts(at.plus(Duration.ofMinutes(5))));
        }
    }

    /** The Form F of a past scan, finished; or of today's, still a draft (performed is null). */
    private void formF(Ctx c, Random r, UUID orderId, UUID[] woman, Scan scan, String[] referral, boolean self,
                       Instant ordered, Instant performed) {
        Map<String, Object> p = jdbc.queryForMap("""
                SELECT first_name, last_name, date_of_birth, phone, address, city, emergency_contact_name FROM patients WHERE id = ?
                """, woman[0]);
        Map<String, Object> hospital = jdbc.queryForMap("""
                SELECT h.name, h.address, s.pcpndt_registration_number FROM hospitals h
                LEFT JOIN radiology_settings s ON s.hospital_id = h.id WHERE h.id = ?
                """, c.h());
        LocalDate day = scan.day();
        int ga = (int) ChronoUnit.DAYS.between(scan.lmp(), day);
        int age = Db.ageOn(toDate(p.get("date_of_birth")), day);
        // Children: from the woman's own random seed, so all her scans agree.
        Random kids = new Random(woman[0].getMostSignificantBits());
        int n = Math.min(age > 24 ? kids.nextInt(3) : kids.nextInt(2), 2);
        StringBuilder children = new StringBuilder("[");
        int sons = 0;
        for (int i = 0; i < n; i++) {
            boolean son = kids.nextBoolean();
            if (son) sons++;
            children.append(i > 0 ? "," : "").append("{\"sex\":\"").append(son ? "SON" : "DAUGHTER")
                    .append("\",\"ageYears\":").append(2 + i * 3 + kids.nextInt(2)).append(",\"ageMonths\":null}");
        }
        children.append("]");
        String husband = String.valueOf(p.get("emergency_contact_name")).replace(" (husband)", "");
        UUID id = UUID.randomUUID();
        boolean past = performed != null;
        Instant declared = past ? performed.minus(Duration.ofMinutes(10 + r.nextInt(15))) : null;
        String address = p.get("address") + ", " + p.get("city") + ", Tal. Chopda, Dist. Jalgaon";
        jdbc.update("""
                INSERT INTO form_f (id, hospital_id, order_id, patient_id, serial_number, status, hospital_name, hospital_address,
                    pcpndt_registration_number, patient_name, patient_age, relative_relation, relative_name, address, phone,
                    living_sons, living_daughters, children, self_referred, referring_doctor_name, referring_doctor_address,
                    lmp, weeks_of_pregnancy, days_of_pregnancy, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?, ?, ?, 'HUSBAND', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, c.h(), orderId, woman[0], past ? serial(c, day) : null, hospital.get("name"), hospital.get("address"),
                hospital.get("pcpndt_registration_number"), p.get("first_name") + " " + p.get("last_name"), age, husband,
                address, p.get("phone"), sons, n - sons, children.toString(), self, self ? null : referral[0],
                self ? null : referral[1], scan.lmp(), ga / 7, ga % 7, c.reception(), Db.ts(ordered));
        if (!past) {
            return;
        }
        Map<String, Object> d = jdbc.queryForMap("SELECT full_name, registration_number FROM doctors WHERE id = ?", c.drPratibha());
        String[] b = sectionB(scan.study(), ga, r);
        Instant finished = performed.plus(Duration.ofMinutes(12));
        jdbc.update("""
                UPDATE form_f SET declaration_signed = TRUE, declaration_at = ?, declaration_witness = ?, declaration_language = ?,
                    declaration_recorded_by = ?, performing_doctor_id = ?, performing_doctor_name = ?,
                    performing_doctor_registration = ?, indications = ?, procedure_done = ?, performed_on = ?, result = ?,
                    mtp_advised = ?, doctor_declaration = TRUE, doctor_declaration_at = ?, status = 'FINISHED', finished_by = ?,
                    finished_at = ?
                WHERE id = ?
                """, Db.ts(declared), r.nextBoolean() ? "Rekha Patil (staff nurse)" : "Rohan Mahajan (reception)",
                r.nextInt(10) < 7 ? "mr" : "en", r.nextBoolean() ? c.nurse() : c.reception(), c.drPratibha(),
                d.get("full_name"), d.get("registration_number"), b[0], "Ultrasonography, transabdominal", day, b[1],
                "Y".equals(b[2]), Db.ts(finished), c.drPratibhaUser(), Db.ts(finished), id);
    }

    /** Indications (Form F numbers), result and whether MTP is advised, for each kind of obstetric scan. */
    private static String[] sectionB(String study, int ga, Random r) {
        String weeks = (ga / 7) + " weeks " + (ga % 7) + " days";
        if (study.contains("early")) {
            if (r.nextInt(14) == 0) {
                return new String[]{"1,5", "Intrauterine gestational sac with foetal pole, no cardiac activity: missed abortion.", "Y"};
            }
            return new String[]{r.nextInt(5) == 0 ? "1,2,5" : "1,2", "Single live intrauterine pregnancy of " + weeks + ".", "N"};
        }
        if (study.contains("NT")) {
            return new String[]{"2,3,10", "Single live intrauterine foetus of " + weeks + ". Nuchal translucency within normal limits.", "N"};
        }
        if (study.contains("anomaly")) {
            return new String[]{"10,14,17", "Single live intrauterine foetus of " + weeks + ". No structural anomaly seen.", "N"};
        }
        return new String[]{r.nextInt(4) == 0 ? "11,12,14,16,17" : "11,12,14,17",
                "Single live intrauterine foetus of " + weeks + ", cephalic, adequate liquor, growth appropriate.", "N"};
    }

    /** The signed report text: the template filled in, or one of the common abnormal reports. */
    private static String[] report(Map<String, Object> study, String name, Random r, Scan scan, Instant performed) {
        String findings = (String) study.get("template_findings");
        String impression = (String) study.get("template_impression");
        if (scan != null) {
            int ga = (int) ChronoUnit.DAYS.between(scan.lmp(), scan.day());
            String w = String.valueOf(ga / 7);
            String d = String.valueOf(ga % 7);
            String placenta = r.nextBoolean() ? "anterior, upper segment" : "posterior, fundal";
            List<String> fills = new ArrayList<>(List.of(String.valueOf(140 + r.nextInt(20))));
            if (name.contains("early")) {
                fills.addAll(List.of(String.valueOf(Math.max(4, (ga - 42) * 1 + 6)), w, d));
            } else if (name.contains("NT")) {
                fills.addAll(List.of(String.valueOf(45 + (ga - 77)), w, d, "1." + (1 + r.nextInt(8)), placenta));
            } else if (name.contains("anomaly")) {
                fills.addAll(List.of(String.valueOf(ga / 3 + 2), String.valueOf(ga + 34), String.valueOf(ga + 15),
                        String.valueOf(ga / 4 + 1), w, d, String.valueOf(300 + (ga - 133) * 20), placenta,
                        String.valueOf(34 + r.nextInt(8))));
            } else {
                fills.set(0, "cephalic");
                fills.add(String.valueOf(135 + r.nextInt(20)));
                fills.addAll(List.of(String.valueOf(ga / 3 + 5), String.valueOf(ga + 70), String.valueOf(ga + 60),
                        String.valueOf(ga / 4 + 8), w, d, String.valueOf(1500 + (ga - 224) * 30), placenta,
                        String.valueOf(1 + r.nextInt(2)), String.valueOf(11 + r.nextInt(5))));
            }
            findings = fill(findings, fills);
            impression = fill(impression, List.of(w, d));
            return new String[]{findings, impression};
        }
        if (r.nextInt(10) < 3) {
            for (String[] a : ABNORMAL) {
                if (name.startsWith(a[0])) {
                    return new String[]{a[1], a[2]};
                }
            }
        }
        return new String[]{findings, impression};
    }

    private static String fill(String template, List<String> values) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        int i = 0;
        int at;
        while ((at = template.indexOf("___", from)) >= 0) {
            out.append(template, from, at).append(i < values.size() ? values.get(i) : "___");
            i++;
            from = at + 3;
        }
        return out.append(template.substring(from)).toString();
    }

    private static String note(String study, Random r) {
        if (study.contains("obstetric")) return null;
        if (study.startsWith("X-ray chest")) return pick(r, "Cough and fever for 5 days", "Breathlessness on exertion", "Pre-operative", null);
        if (study.startsWith("X-ray knee")) return pick(r, "Knee pain on walking for 6 months", "Fall from bicycle, swelling", null);
        if (study.startsWith("X-ray LS")) return pick(r, "Low back pain radiating to the left leg", "Back pain after lifting", null);
        if (study.startsWith("X-ray hand")) return pick(r, "Fall on outstretched hand", "Pain and swelling of the wrist", null);
        if (study.contains("KUB")) return pick(r, "Left flank pain", "Burning micturition, recurrent", null);
        if (study.contains("Doppler")) return pick(r, "Swelling of the left leg", "Claudication, diabetic", null);
        return pick(r, "Pain in the right upper abdomen after meals", "Dyspepsia", "Lower abdominal pain", null);
    }

    private UUID[] reportingDoctor(Ctx c, String study) {
        if (study.contains("obstetric")) return new UUID[]{c.drPratibha(), c.drPratibhaUser()};
        if (study.startsWith("X-ray knee") || study.startsWith("X-ray hand") || study.startsWith("X-ray LS")) {
            return new UUID[]{c.drBharat(), c.drBharatUser()};
        }
        return new UUID[]{c.drSharad(), c.drSharadUser()};
    }

    // ------------------------------------------------------------------ people

    /** Existing outpatients of the hospital, adults, for X-rays and general ultrasound. */
    private List<UUID[]> patientPool(Ctx c, Random r) {
        List<UUID> ids = jdbc.queryForList("""
                SELECT id FROM patients WHERE hospital_id = ? AND date_of_birth < ? AND first_name NOT LIKE 'Baby%'
                ORDER BY uhid LIMIT 300
                """, UUID.class, c.h(), IndiaTime.today().minusYears(16));
        List<UUID[]> out = new ArrayList<>();
        for (UUID id : ids) out.add(new UUID[]{id});
        java.util.Collections.shuffle(out, r);
        if (out.size() < 4) {
            for (int i = out.size(); i < 4; i++) out.add(newWoman(c, r, IndiaTime.today().minusWeeks(10), IndiaTime.today().minusDays(30)));
        }
        return out;
    }

    /** A synthetic pregnant woman from a village of Chopda taluka; her husband is her emergency contact. */
    private UUID[] newWoman(Ctx c, Random r, LocalDate lmp, LocalDate registered) {
        String first = WOMEN[r.nextInt(WOMEN.length)];
        String last = SURNAMES[r.nextInt(SURNAMES.length)];
        String husband = MEN[r.nextInt(MEN.length)] + " " + last;
        String village = VILLAGES[r.nextInt(VILLAGES.length)];
        LocalDate dob = lmp.minusYears(19 + r.nextInt(16)).minusDays(r.nextInt(365));
        UUID id = UUID.randomUUID();
        String uhid = c.code() + "-" + String.format("%06d", counters.next(c.h(), "UHID"));
        Instant created = at(registered.isAfter(IndiaTime.today()) ? IndiaTime.today() : registered, 10, r.nextInt(50));
        if (created.isAfter(Instant.now())) created = Instant.now().minus(Duration.ofHours(1));
        jdbc.update("""
                INSERT INTO patients (id, hospital_id, uhid, first_name, last_name, gender, date_of_birth, phone, address, city,
                    emergency_contact_name, emergency_contact_phone, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, 'FEMALE', ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, c.h(), uhid, first, last, dob, "9" + (700000000 + r.nextInt(299999999)),
                STREETS[r.nextInt(STREETS.length)], village, husband + " (husband)", "9" + (600000000 + r.nextInt(299999999)),
                c.reception(), Db.ts(created));
        lmps.put(id, lmp);
        return new UUID[]{id};
    }

    private final Map<UUID, LocalDate> lmps = new HashMap<>();

    private LocalDate lmpOf(UUID[] woman) {
        return lmps.getOrDefault(woman[0], IndiaTime.today().minusWeeks(12));
    }

    private String serial(Ctx c, LocalDate day) {
        String fy = IndiaTime.financialYear(day);
        return "FF/" + fy + "/" + String.format("%04d", counters.next(c.h(), "FORMF:" + fy));
    }

    private boolean paymentsAllowed(Ctx c, LocalDate day) {
        return c.paymentsStop() == null || day.isBefore(c.paymentsStop());
    }

    // ------------------------------------------------------------------ helpers

    private UUID user(UUID h, String email) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND lower(email) = ?", UUID.class, h, email);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private UUID[] doctor(UUID h, String email) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT d.id, d.user_id FROM doctors d JOIN user_accounts u ON u.id = d.user_id
                WHERE d.hospital_id = ? AND lower(u.email) = ?
                """, h, email);
        return rows.isEmpty() ? null : new UUID[]{(UUID) rows.get(0).get("id"), (UUID) rows.get(0).get("user_id")};
    }

    private UUID userOfDoctor(UUID doctorId) {
        return jdbc.queryForObject("SELECT user_id FROM doctors WHERE id = ?", UUID.class, doctorId);
    }

    private static Instant at(LocalDate day, int hour, int minute) {
        return day.atTime(LocalTime.of(Math.min(hour, 20), minute)).atZone(IndiaTime.ZONE).toInstant();
    }

    @SafeVarargs
    private static <T> T pick(Random r, T... options) {
        return options[r.nextInt(options.length)];
    }

    private int count(String sql, UUID h) {
        Integer n = jdbc.queryForObject(sql, Integer.class, h);
        return n == null ? 0 : n;
    }

    private static LocalDate toDate(Object value) {
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        if (value instanceof LocalDate d) return d;
        return LocalDate.parse(String.valueOf(value));
    }
}
