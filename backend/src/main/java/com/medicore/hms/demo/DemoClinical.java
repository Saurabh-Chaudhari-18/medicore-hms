package com.medicore.hms.demo;

import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.ipd.IpdService;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Demo data for the clinical modules: theatres and the procedure list with sample charges, booked and finished
 * surgeries, pregnant women with antenatal visits, deliveries with their babies, ICU charts for the patients in
 * ICU beds, and medicine charts on the wards. All synthetic. Each part is added only if that part is still empty.
 */
@Component
@Profile("demo")
public class DemoClinical {

    private static final Logger log = LoggerFactory.getLogger(DemoClinical.class);

    /** name | speciality | minutes | charge (₹, theatre and surgeon's fee; implants billed separately). */
    static final List<String> PROCEDURES = List.of(
            "Lower segment caesarean section (LSCS)|Obstetrics & Gynaecology|60|25000",
            "Dilatation and curettage (D&C)|Obstetrics & Gynaecology|30|6000",
            "Total abdominal hysterectomy|Obstetrics & Gynaecology|120|35000",
            "Laparoscopic tubal ligation|Obstetrics & Gynaecology|30|5000",
            "Cervical encerclage|Obstetrics & Gynaecology|30|8000",
            "Inguinal hernia repair (mesh hernioplasty)|General Surgery|75|22000",
            "Laparoscopic cholecystectomy|General Surgery|90|35000",
            "Appendicectomy|General Surgery|60|20000",
            "Haemorrhoidectomy|General Surgery|45|15000",
            "Excision of lipoma or cyst|General Surgery|30|5000",
            "Incision and drainage of abscess|General Surgery|20|3000",
            "Circumcision|General Surgery|30|6000",
            "Open reduction and internal fixation (ORIF)|Orthopaedics|120|40000",
            "Knee arthroscopy|Orthopaedics|90|35000",
            "Hemiarthroplasty of hip|Orthopaedics|120|55000",
            "Total knee replacement|Orthopaedics|150|120000",
            "Closed reduction and plaster|Orthopaedics|30|5000",
            "Implant removal|Orthopaedics|45|12000");

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final IpdService ipd;

    public DemoClinical(JdbcTemplate jdbc, CounterService counters, IpdService ipd) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.ipd = ipd;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        Random r = new Random(hospital.getCode().hashCode() * 17L + 3);
        theatres(h);
        surgeries(h, r);
        maternity(h, hospital.getCode(), r);
        icu(h, r);
        medicationCharts(h, r);
    }

    // ------------------------------------------------------------------ theatres and procedures

    private void theatres(UUID h) {
        if (count("SELECT count(*) FROM ot_rooms WHERE hospital_id = ?", h) == 0) {
            jdbc.update("INSERT INTO ot_rooms (id, hospital_id, name, description, sort_order) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), h, "OT-1 Major", "Major theatre: caesareans, laparoscopy, joint and fracture surgery", 1);
            jdbc.update("INSERT INTO ot_rooms (id, hospital_id, name, description, sort_order) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), h, "OT-2 Minor", "Minor theatre: D&C, abscess drainage, excisions, plasters", 2);
        }
        if (count("SELECT count(*) FROM ot_procedures WHERE hospital_id = ?", h) == 0) {
            for (String row : PROCEDURES) {
                String[] p = row.split("\\|");
                jdbc.update("""
                        INSERT INTO ot_procedures (id, hospital_id, name, speciality, typical_minutes, default_charge)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, p[0], p[1], Integer.parseInt(p[2]), new BigDecimal(p[3]));
            }
            log.info("Demo OT: theatres and {} procedures", PROCEDURES.size());
        }
    }

    // ------------------------------------------------------------------ surgeries

    /** procedure name prefix | incision | findings | procedure done | implants | blood loss | drains | specimens | post-op advice */
    private static final Map<String, String[]> NOTES = Map.of(
            "Appendicectomy", new String[]{"Right iliac fossa gridiron incision", "Inflamed, oedematous appendix with a faecolith at the base. No perforation. Minimal free fluid.",
                    "Open appendicectomy", "", "40", "None", "Appendix for histopathology",
                    "Nil by mouth for 6 hours, then sips of water. IV antibiotics for 48 hours. Walk the same evening."},
            "Inguinal hernia", new String[]{"Right inguinal skin-crease incision", "Indirect inguinal hernia with a wide neck. Sac contained omentum, reduced. Cord structures healthy.",
                    "Right Lichtenstein tension-free mesh hernioplasty", "Polypropylene mesh 15 x 7.5 cm", "30", "None", "None",
                    "Liquids after 4 hours, normal diet from tomorrow. No lifting weights for 6 weeks. Scrotal support."},
            "Hemiarthroplasty", new String[]{"Right posterior (Moore's) approach", "Displaced subcapital fracture neck of femur. Good bone quality of the shaft.",
                    "Right cemented bipolar hemiarthroplasty", "Bipolar head 45 mm, cemented stem size 3 (lot shown on the implant sticker)", "350", "Suction drain, right hip", "Femoral head discarded",
                    "Keep an abduction pillow between the legs. Drain removal after 48 hours. Walker-assisted walking from day 2. DVT prophylaxis."},
            "Closed reduction", new String[]{"Not applicable", "Displaced fracture of both bones of the left leg, middle third. Acceptable alignment after reduction under image intensifier.",
                    "Closed reduction and above-knee plaster cast, left leg", "", "0", "None", "None",
                    "Keep the leg raised. Check toes for colour and movement every hour tonight. X-ray in 3 weeks."},
            "Lower segment caesarean", new String[]{"Pfannenstiel incision", "Term live baby delivered by the vertex. Clear liquor. Placenta and membranes complete. Uterus and ovaries normal.",
                    "Lower segment caesarean section", "", "500", "None", "None",
                    "Liquids after 6 hours. Breastfeeding as soon as possible. Catheter out next morning. Uterotonics as charted. Watch for bleeding."},
            "Laparoscopic cholecystectomy", new String[]{"Four-port laparoscopy", "Distended gall bladder with multiple stones, thickened wall. Calot's triangle clearly seen.",
                    "Laparoscopic cholecystectomy", "", "50", "None", "Gall bladder for histopathology",
                    "Liquids after 6 hours. Shoulder-tip pain is common for a day. Discharge in 48 hours if eating well."});

    private record Planned(UUID admissionId, UUID patientId, String procedurePrefix, String room, String surgeonName,
                           LocalDateTime at, String status, String priority, String anaesthesia) {
    }

    private void surgeries(UUID h, Random r) {
        if (count("SELECT count(*) FROM surgeries WHERE hospital_id = ?", h) > 0
                || count("SELECT count(*) FROM ot_rooms WHERE hospital_id = ?", h) == 0) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(IndiaTime.ZONE);
        LocalDate today = now.toLocalDate();
        // The planned list: later today if the demo is loaded before the morning list starts, otherwise tomorrow.
        LocalDate listDay = now.getHour() < 8 ? today : today.plusDays(1);
        List<Planned> plan = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        boolean inTheatre = false;
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.provisional_diagnosis, a.admitted_at, d.full_name
                FROM admissions a JOIN doctors d ON d.id = a.doctor_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY a.admitted_at
                """, h)) {
            String dx = String.valueOf(a.get("provisional_diagnosis")).toLowerCase();
            LocalDateTime admitted = LocalDateTime.ofInstant(((java.sql.Timestamp) a.get("admitted_at")).toInstant(), IndiaTime.ZONE);
            UUID adm = (UUID) a.get("id");
            UUID pat = (UUID) a.get("patient_id");
            String key = dx.contains("appendicitis") ? "Appendicectomy" : dx.contains("inguinal hernia") ? "Inguinal hernia"
                    : dx.contains("neck of femur") ? "Hemiarthroplasty" : dx.contains("both bones") ? "Closed reduction"
                    : dx.contains("caesarean") ? "Lower segment caesarean" : null;
            if (key == null) continue;
            int nth = seen.merge(key, 1, Integer::sum);
            if (nth > 3) continue;
            switch (key) {
                case "Appendicectomy" -> {
                    LocalDateTime at = admitted.plusHours(3);
                    plan.add(at.isBefore(now.minusHours(2))
                            ? new Planned(adm, pat, key, "OT-1", "Dr. Bhushan Somani", at, "COMPLETED", "EMERGENCY", "SPINAL")
                            : new Planned(adm, pat, key, "OT-1", "Dr. Bhushan Somani", now.plusHours(1), "SCHEDULED", "EMERGENCY", "SPINAL"));
                }
                case "Inguinal hernia" -> {
                    if (nth == 1 && admitted.plusHours(20).isBefore(now.minusHours(2))) {
                        plan.add(new Planned(adm, pat, key, "OT-1", "Dr. Bhushan Somani", admitted.plusHours(20), "COMPLETED", "ELECTIVE", "SPINAL"));
                    } else if (!inTheatre) {
                        inTheatre = true;
                        LocalDateTime at = now.minusMinutes(25).isBefore(today.atStartOfDay()) ? today.atStartOfDay() : now.minusMinutes(25);
                        plan.add(new Planned(adm, pat, key, "OT-1", "Dr. Bhushan Somani", at, "IN_THEATRE", "ELECTIVE", "SPINAL"));
                    } else {
                        plan.add(new Planned(adm, pat, key, "OT-1", "Dr. Bhushan Somani", listDay.atTime(9, 30), "SCHEDULED", "ELECTIVE", "SPINAL"));
                    }
                }
                case "Hemiarthroplasty" -> {
                    LocalDateTime at = admitted.toLocalDate().plusDays(1).atTime(11, 0);
                    if (nth > 2) continue;
                    plan.add(at.isBefore(now.minusHours(3))
                            ? new Planned(adm, pat, key, "OT-1", "Dr. Bharat Patil", at, "COMPLETED", "ELECTIVE", "SPINAL")
                            : new Planned(adm, pat, key, "OT-1", "Dr. Bharat Patil", listDay.atTime(12, 0), "SCHEDULED", "ELECTIVE", "SPINAL"));
                }
                case "Closed reduction" -> {
                    LocalDateTime at = admitted.plusHours(2);
                    if (at.isBefore(now.minusHours(1))) {
                        plan.add(new Planned(adm, pat, key, "OT-2", "Dr. Bharat Patil", at, "COMPLETED", "EMERGENCY", "SEDATION"));
                    }
                }
                default -> {
                    LocalDateTime at = admitted.plusHours(2);
                    if (at.isBefore(now.minusHours(1))) {
                        plan.add(new Planned(adm, pat, key, "OT-1", "Dr. Pratibha Patil", at, "COMPLETED", "ELECTIVE", "SPINAL"));
                    } else {
                        plan.add(new Planned(adm, pat, key, "OT-1", "Dr. Pratibha Patil", now.plusHours(2), "SCHEDULED", "ELECTIVE", "SPINAL"));
                    }
                }
            }
        }
        // Day-care cases from the OPD for tomorrow, and a gall bladder this afternoon.
        Set<UUID> busy = new HashSet<>(jdbc.queryForList(
                "SELECT patient_id FROM admissions WHERE hospital_id = ? AND status = 'ADMITTED'", UUID.class, h));
        List<Map<String, Object>> outpatients = jdbc.queryForList("""
                SELECT id, gender, date_of_birth FROM patients WHERE hospital_id = ?
                  AND date_of_birth BETWEEN ? AND ? ORDER BY uhid LIMIT 300
                """, h, today.minusYears(60), today.minusYears(22));
        UUID woman = pick(outpatients, busy, "FEMALE", r);
        UUID man = pick(outpatients, busy, "MALE", r);
        UUID other = pick(outpatients, busy, null, r);
        if (woman != null) plan.add(new Planned(null, woman, "Dilatation and curettage", "OT-2", "Dr. Pratibha Patil", listDay.atTime(9, 0), "SCHEDULED", "ELECTIVE", "SEDATION"));
        if (man != null) plan.add(new Planned(null, man, "Knee arthroscopy", "OT-1", "Dr. Rajesh Rajule", listDay.atTime(14, 0), "SCHEDULED", "ELECTIVE", "SPINAL"));
        if (other != null) plan.add(new Planned(null, other, "Excision of lipoma", "OT-2", "Dr. Bhushan Somani", listDay.atTime(11, 0), "SCHEDULED", "ELECTIVE", "LOCAL"));
        UUID chole = pick(outpatients, busy, "FEMALE", r);
        if (chole != null) plan.add(new Planned(null, chole, "Laparoscopic cholecystectomy", "OT-1", "Dr. Bhushan Somani",
                today.minusDays(1).atTime(10, 0), "CANCELLED", "ELECTIVE", "GENERAL"));

        Map<String, UUID> rooms = new HashMap<>();
        for (Map<String, Object> room : jdbc.queryForList("SELECT id, name FROM ot_rooms WHERE hospital_id = ?", h)) {
            rooms.put(((String) room.get("name")).substring(0, 4), (UUID) room.get("id"));
        }
        Map<String, Map<String, Object>> procs = new HashMap<>();
        for (Map<String, Object> p : jdbc.queryForList("SELECT id, name, typical_minutes, default_charge FROM ot_procedures WHERE hospital_id = ?", h)) {
            procs.put((String) p.get("name"), p);
        }
        Map<String, Map<String, Object>> surgeons = new HashMap<>();
        for (Map<String, Object> d : jdbc.queryForList("SELECT id, user_id, full_name FROM doctors WHERE hospital_id = ?", h)) {
            surgeons.put((String) d.get("full_name"), d);
        }
        UUID nurse = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'NURSE' ORDER BY created_at",
                UUID.class, h).stream().findFirst().orElse(null);
        if (nurse == null) return;
        Map<String, List<int[]>> taken = new HashMap<>();
        int made = 0;
        for (Planned p : plan) {
            Map<String, Object> proc = procs.entrySet().stream().filter(e -> e.getKey().startsWith(p.procedurePrefix())
                    || e.getKey().contains(p.procedurePrefix())).map(Map.Entry::getValue).findFirst().orElse(null);
            Map<String, Object> surgeon = surgeons.get(p.surgeonName());
            UUID room = rooms.get(p.room());
            if (proc == null || surgeon == null || room == null) continue;
            int minutes = (Integer) proc.get("typical_minutes");
            LocalDateTime wanted = p.at().withSecond(0).withNano(0);
            // Planned operations are done on the day list: a finished elective case moves to the next morning's list.
            if (p.status().equals("COMPLETED") && p.priority().equals("ELECTIVE") && (wanted.getHour() < 8 || wanted.getHour() >= 18)) {
                LocalDateTime morning = (wanted.getHour() < 8 ? wanted.toLocalDate() : wanted.toLocalDate().plusDays(1)).atTime(9, 0);
                if (morning.plusMinutes(minutes + 60).isBefore(now)) wanted = morning;
            }
            LocalDateTime at = fit(taken, p.room(), wanted, minutes);
            // Anything done at night was an emergency.
            Planned q = at.getHour() < 8 || at.getHour() >= 20 ? new Planned(p.admissionId(), p.patientId(), p.procedurePrefix(),
                    p.room(), p.surgeonName(), at, p.status(), "EMERGENCY", p.anaesthesia()) : p;
            insertSurgery(h, r, q, at, minutes, proc, surgeon, room, nurse);
            made++;
        }
        log.info("Demo OT: {} surgeries", made);
    }

    /** Moves a start time later until the theatre is free (and keeps it within the day). */
    private static LocalDateTime fit(Map<String, List<int[]>> taken, String room, LocalDateTime at, int minutes) {
        List<int[]> slots = taken.computeIfAbsent(room + at.toLocalDate(), k -> new ArrayList<>());
        int start = at.getHour() * 60 + at.getMinute();
        start = Math.min(start, 24 * 60 - minutes - 1);
        boolean moved = true;
        while (moved) {
            moved = false;
            for (int[] s : slots) {
                if (start < s[1] && s[0] < start + minutes) {
                    start = s[1] + 15;
                    moved = true;
                }
            }
        }
        if (start + minutes >= 24 * 60) start = Math.max(0, 24 * 60 - minutes - 1);
        slots.add(new int[]{start, start + minutes});
        return at.toLocalDate().atTime(LocalTime.of(start / 60, start % 60));
    }

    private void insertSurgery(UUID h, Random r, Planned p, LocalDateTime at, int minutes, Map<String, Object> proc,
                               Map<String, Object> surgeon, UUID room, UUID nurse) {
        UUID id = UUID.randomUUID();
        Instant start = at.atZone(IndiaTime.ZONE).toInstant();
        String fy = IndiaTime.financialYear(at.toLocalDate());
        String number = "OT/" + fy + "/" + String.format("%05d", counters.next(h, "OT:" + fy));
        String name = (String) proc.get("name");
        String planned = switch (p.procedurePrefix()) {
            case "Inguinal hernia" -> "Right inguinal hernia repair with mesh";
            case "Hemiarthroplasty" -> "Right hip bipolar hemiarthroplasty";
            case "Closed reduction" -> "Closed reduction and plaster, left leg";
            default -> name;
        };
        boolean started = p.status().equals("IN_THEATRE") || p.status().equals("COMPLETED");
        boolean consent = started || r.nextInt(3) > 0;
        Instant consentAt = start.minus(Duration.ofHours(started ? 2 : 1));
        if (consentAt.isAfter(Instant.now())) consentAt = Instant.now().minus(Duration.ofMinutes(20));
        Map<String, Object> pt = jdbc.queryForMap("SELECT first_name, last_name, gender, date_of_birth FROM patients WHERE id = ?", p.patientId());
        int age = Db.ageOn(((java.sql.Date) pt.get("date_of_birth")).toLocalDate(), at.toLocalDate());
        boolean female = "FEMALE".equals(pt.get("gender"));
        String relation = age < 18 ? "Father" : p.procedurePrefix().startsWith("Lower") ? "Husband"
                : r.nextInt(3) == 0 ? (female ? "Husband" : "Wife") : r.nextBoolean() ? "Son" : "Self";
        String patientName = pt.get("first_name") + " " + pt.get("last_name");
        String[] names = relation.equals("Wife") ? WOMEN : MEN;
        String givenBy = relation.equals("Self") ? patientName : names[r.nextInt(names.length)] + " " + pt.get("last_name");
        Instant completed = p.status().equals("COMPLETED") ? start.plus(Duration.ofMinutes(minutes + 10 + r.nextInt(20))) : null;
        UUID surgeonUser = (UUID) surgeon.get("user_id");
        jdbc.update("""
                INSERT INTO surgeries (id, hospital_id, surgery_number, patient_id, admission_id, ot_room_id, procedure_id,
                    planned_procedure, scheduled_date, start_time, expected_minutes, surgeon_id, assistant_name, anaesthetist_name,
                    anaesthesia_type, priority, status, pre_op_diagnosis, charge_amount, consent_given_by, consent_relationship,
                    consent_at, consent_witness, consent_recorded_by, started_at, completed_at, completed_by, charge_posted_at,
                    cancelled_at, cancelled_by, cancel_reason, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, p.patientId(), p.admissionId(), room, proc.get("id"), planned, at.toLocalDate(),
                at.toLocalTime(), minutes, surgeon.get("id"), ASSISTANTS[r.nextInt(ASSISTANTS.length)],
                p.anaesthesia().equals("LOCAL") ? null : ANAESTHETISTS[r.nextInt(ANAESTHETISTS.length)], p.anaesthesia(),
                p.priority(), p.status(), null, proc.get("default_charge"),
                consent ? givenBy : null, consent ? relation : null, consent ? Db.ts(consentAt) : null,
                consent ? "Rekha Patil (staff nurse)" : null, consent ? nurse : null,
                started ? Db.ts(start) : null, Db.ts(completed), completed == null ? null : nurse,
                Db.ts(completed), p.status().equals("CANCELLED") ? Db.ts(start.minus(Duration.ofHours(2))) : null,
                p.status().equals("CANCELLED") ? surgeonUser : null,
                p.status().equals("CANCELLED") ? "BP 168/104 on the morning of surgery. Physician review first, will rebook." : null,
                nurse, Db.ts(start.minus(Duration.ofDays(1))));
        if (!started) return;
        String[] phases = p.status().equals("COMPLETED") ? new String[]{"SIGN_IN", "TIME_OUT", "SIGN_OUT"} : new String[]{"SIGN_IN", "TIME_OUT"};
        int offset = 0;
        for (String phase : phases) {
            StringBuilder answers = new StringBuilder("{");
            for (var spec : com.medicore.hms.ot.OtService.CHECKLIST) {
                if (!spec.phase().equals(phase)) continue;
                for (var item : spec.items()) {
                    if (answers.length() > 1) answers.append(',');
                    answers.append('"').append(item.key()).append("\":\"").append(item.options().get(0)).append('"');
                }
            }
            answers.append('}');
            Instant when = phase.equals("SIGN_OUT") ? completed.minus(Duration.ofMinutes(5)) : start.plus(Duration.ofMinutes(offset));
            offset += 12;
            jdbc.update("""
                    INSERT INTO surgery_checklists (id, hospital_id, surgery_id, phase, answers, completed_by, completed_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, phase, answers.toString(), nurse, Db.ts(when));
        }
        String[] n = NOTES.entrySet().stream().filter(e -> p.procedurePrefix().startsWith(e.getKey()) || e.getKey().startsWith(p.procedurePrefix()))
                .map(Map.Entry::getValue).findFirst().orElse(null);
        if (n != null && completed != null) {
            jdbc.update("""
                    INSERT INTO operation_notes (id, hospital_id, surgery_id, status, procedure_done, incision, findings, implants,
                        blood_loss_ml, drains, specimens, complications, post_op_instructions, written_by, signed_by, signed_at, updated_at)
                    VALUES (?, ?, ?, 'SIGNED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, n[2], n[0], n[1], n[3].isEmpty() ? null : n[3], Integer.parseInt(n[4]),
                    n[5], n[6], "None", n[7], surgeonUser, surgeonUser, Db.ts(completed.plus(Duration.ofMinutes(20))),
                    Db.ts(completed.plus(Duration.ofMinutes(20))));
        }
        if (completed != null && p.admissionId() != null) {
            ipd.insertCharge(h, p.admissionId(), "OT", "OT: " + planned + " (" + p.room() + (p.room().equals("OT-1") ? " Major" : " Minor") + ")",
                    1, (BigDecimal) proc.get("default_charge"), id, nurse, completed);
        }
    }

    // ------------------------------------------------------------------ maternity

    private static final String[] FATHERS = {"Mahesh", "Santosh", "Yogesh", "Nilesh", "Vinod", "Sachin", "Ganesh", "Amol", "Pravin", "Dinesh"};
    private static final String[] OCCUPATIONS = {"Farmer", "Shopkeeper", "Driver", "Teacher", "Factory worker", "Clerk", "Banana trader"};
    private static final String[] VISIT_NOTES = {"No complaints. Iron and calcium continued.", "Mild pedal oedema in the evenings. Advised rest with legs raised.",
            "Foetal movements well felt. TT second dose given.", "Heartburn after meals. Small frequent meals advised.",
            "Anomaly scan normal. Continue supplements.", "Counselled about danger signs and the birth plan."};

    private void maternity(UUID h, String code, Random r) {
        if (count("SELECT count(*) FROM pregnancies WHERE hospital_id = ?", h) > 0) return;
        LocalDate today = IndiaTime.today();
        UUID nurse = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'NURSE' ORDER BY created_at", UUID.class, h)
                .stream().findFirst().orElse(null);
        List<Map<String, Object>> obg = jdbc.queryForList("""
                SELECT d.id, d.user_id, d.full_name FROM doctors d JOIN departments dep ON dep.id = d.department_id
                WHERE d.hospital_id = ? AND dep.name LIKE 'Obstetrics%' ORDER BY d.full_name
                """, h);
        if (nurse == null || obg.isEmpty()) return;
        UUID doctorId = (UUID) obg.get(0).get("id");
        String doctorName = (String) obg.get(0).get("full_name");
        Set<UUID> used = new HashSet<>();
        int pregnancies = 0, births = 0;

        // Mothers in hospital now: early pregnancy (hyperemesis) and those who have delivered.
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.provisional_diagnosis, a.admitted_at, a.status, a.discharged_at, p.date_of_birth
                FROM admissions a JOIN patients p ON p.id = a.patient_id JOIN doctors d ON d.id = a.doctor_id
                JOIN departments dep ON dep.id = d.department_id
                WHERE a.hospital_id = ? AND dep.name LIKE 'Obstetrics%' AND p.gender = 'FEMALE'
                  AND (a.status = 'ADMITTED' OR a.discharged_at > now() - interval '40 days')
                ORDER BY a.admitted_at
                """, h)) {
            UUID patient = (UUID) a.get("patient_id");
            if (!used.add(patient)) continue;
            String dx = String.valueOf(a.get("provisional_diagnosis")).toLowerCase();
            Instant admitted = ((java.sql.Timestamp) a.get("admitted_at")).toInstant();
            LocalDate admittedDay = IndiaTime.dateOf(admitted);
            if (dx.contains("hyperemesis")) {
                if (!"ADMITTED".equals(a.get("status"))) continue;
                pregnancy(h, r, patient, doctorId, nurse, admittedDay.minusDays(60 + r.nextInt(15)), today, false, null);
                pregnancies++;
                continue;
            }
            boolean lscs = dx.contains("caesarean");
            if (!lscs && !dx.contains("delivery")) continue;
            List<Map<String, Object>> surgery = jdbc.queryForList(
                    "SELECT id, completed_at, started_at FROM surgeries WHERE admission_id = ? AND status = 'COMPLETED'", a.get("id"));
            Instant born = surgery.isEmpty()
                    ? admitted.plus(Duration.ofMinutes(lscs ? 120 : 240 + r.nextInt(300)))
                    : ((java.sql.Timestamp) surgery.get(0).get("started_at")).toInstant().plus(Duration.ofMinutes(12));
            if (born.isAfter(Instant.now())) continue;
            LocalDate lmp = IndiaTime.dateOf(born).minusDays(266 + r.nextInt(14));
            UUID pregnancyId = pregnancy(h, r, patient, doctorId, nurse, lmp, IndiaTime.dateOf(born).minusDays(3), true, lscs ? "Previous LSCS" : null);
            pregnancies++;
            births += delivery(h, code, r, (UUID) a.get("id"), patient, pregnancyId, surgery.isEmpty() ? null : (UUID) surgery.get(0).get("id"),
                    lscs, born, lmp, doctorId, doctorName, nurse, "ADMITTED".equals(a.get("status")) && r.nextBoolean());
        }

        // Enough births for a believable register: mothers delivered here this month, two still on the ward.
        List<Map<String, Object>> mothers = jdbc.queryForList("""
                SELECT id FROM patients p WHERE hospital_id = ? AND gender = 'FEMALE' AND date_of_birth BETWEEN ? AND ?
                  AND NOT EXISTS (SELECT 1 FROM admissions a WHERE a.patient_id = p.id AND a.status = 'ADMITTED')
                ORDER BY uhid
                """, h, today.minusYears(34), today.minusYears(20));
        List<Map<String, Object>> maternityBeds = jdbc.queryForList("""
                SELECT b.id, b.code, b.status, w.daily_rate FROM beds b JOIN wards w ON w.id = b.ward_id
                WHERE b.hospital_id = ? AND w.name LIKE 'Maternity%' ORDER BY b.sort_order
                """, h);
        if (!mothers.isEmpty() && !maternityBeds.isEmpty()) {
            int extra = Math.max(0, 7 - births);
            for (int i = 0; i < extra + 2; i++) {
                boolean current = i >= extra;
                Map<String, Object> bed = null;
                if (current) {
                    bed = maternityBeds.stream().filter(b -> "FREE".equals(b.get("status")) && !"TAKEN".equals(b.get("taken"))).findFirst().orElse(null);
                    if (bed == null) break;
                    bed.put("taken", "TAKEN");
                } else {
                    bed = maternityBeds.get(i % maternityBeds.size());
                }
                UUID mum = null;
                for (int k = 0; k < 50 && mum == null; k++) {
                    UUID c = (UUID) mothers.get(r.nextInt(mothers.size())).get("id");
                    if (used.add(c)) mum = c;
                }
                if (mum == null) break;
                boolean lscs = i % 3 == 1;
                Instant admitted = current
                        ? Instant.now().minus(Duration.ofHours(lscs ? 50 : 22 + r.nextInt(6)))
                        : IndiaTime.startOf(today.withDayOfMonth(1)).plus(Duration.ofHours(9 + 24L * Math.min(today.getDayOfMonth() - 4, i * 3 + r.nextInt(3))));
                if (!current && admitted.isAfter(Instant.now().minus(Duration.ofDays(4)))) admitted = Instant.now().minus(Duration.ofDays(5 + i));
                Instant born = admitted.plus(Duration.ofHours(lscs ? 3 : 5 + r.nextInt(5)));
                Instant discharged = current ? null : born.plus(Duration.ofDays(lscs ? 4 : 2)).plus(Duration.ofHours(2));
                UUID adm = mumAdmission(h, mum, bed, doctorId, nurse, admitted, discharged, lscs);
                UUID surgeryId = lscs ? lscsSurgery(h, r, adm, mum, born.minus(Duration.ofMinutes(15)), nurse) : null;
                LocalDate lmp = IndiaTime.dateOf(born).minusDays(268 + r.nextInt(12));
                UUID pregnancyId = pregnancy(h, r, mum, doctorId, nurse, lmp, IndiaTime.dateOf(born).minusDays(4), true, lscs ? "Previous LSCS" : null);
                pregnancies++;
                births += delivery(h, code, r, adm, mum, pregnancyId, surgeryId, lscs, born, lmp, doctorId, doctorName, nurse, !current || r.nextBoolean());
                if (discharged != null) settle(h, adm, nurse, discharged);
            }
        }

        // Women coming to the antenatal clinic.
        List<Map<String, Object>> women = jdbc.queryForList("""
                SELECT id FROM patients p WHERE hospital_id = ? AND gender = 'FEMALE' AND date_of_birth BETWEEN ? AND ?
                  AND NOT EXISTS (SELECT 1 FROM admissions a WHERE a.patient_id = p.id AND a.status = 'ADMITTED')
                ORDER BY uhid
                """, h, today.minusYears(37), today.minusYears(19));
        int[] weeks = {9, 14, 18, 22, 26, 29, 32, 34, 36, 38, 39};
        for (int i = 0, k = 0; i < weeks.length && k < women.size() * 3; k++) {
            UUID w = (UUID) women.get(r.nextInt(women.size())).get("id");
            if (!used.add(w)) continue;
            String risk = i == 6 ? "Hypertension in last pregnancy" : i == 3 ? "Previous LSCS" : i == 8 ? "Twins on scan" : null;
            pregnancy(h, r, w, doctorId, nurse, today.minusDays(weeks[i] * 7L + r.nextInt(6)), today.minusDays(r.nextInt(12)), false, risk);
            pregnancies++;
            i++;
        }
        log.info("Demo maternity: {} pregnancies, {} births", pregnancies, births);
    }

    /** A maternity admission straight in the tables (demo only), current or already discharged. */
    private UUID mumAdmission(UUID h, UUID patient, Map<String, Object> bed, UUID doctorId, UUID by, Instant admitted,
                              Instant discharged, boolean lscs) {
        UUID id = UUID.randomUUID();
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(admitted));
        String number = "ADM/" + fy + "/" + String.format("%06d", counters.next(h, "ADM:" + fy));
        String reason = lscs ? "Previous caesarean, booked for repeat LSCS at term" : "Labour pains at term";
        String dx = lscs ? "Elective lower segment caesarean section" : "Full-term normal vaginal delivery";
        jdbc.update("""
                INSERT INTO admissions (id, hospital_id, admission_number, patient_id, doctor_id, bed_id, status, admitted_at, reason,
                    provisional_diagnosis, attendant_name, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, patient, doctorId, bed.get("id"), discharged == null ? "ADMITTED" : "DISCHARGED",
                Db.ts(admitted), reason, dx, "Husband", by);
        jdbc.update("INSERT INTO bed_stays (id, hospital_id, admission_id, bed_id, daily_rate, from_at, to_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), h, id, bed.get("id"), bed.get("daily_rate"), Db.ts(admitted), Db.ts(discharged));
        if (discharged == null) {
            jdbc.update("UPDATE beds SET status = 'OCCUPIED', current_admission_id = ? WHERE id = ?", id, bed.get("id"));
        } else {
            jdbc.update("""
                    UPDATE admissions SET discharged_at = ?, final_diagnosis = ?, course_in_hospital = ?, discharge_advice = ?,
                        condition_at_discharge = ?, follow_up_date = ?, discharged_by = ? WHERE id = ?
                    """, Db.ts(discharged), dx, lscs ? "Repeat LSCS under spinal anaesthesia. Wound healthy. Mother and baby stable, breastfeeding well."
                            : "Normal delivery. Mother and baby stable, breastfeeding established.",
                    "Iron and calcium for 3 months. Breastfeed on demand. Baby's vaccination as per the card.", "Stable",
                    IndiaTime.dateOf(discharged).plusDays(lscs ? 7 : 42), by, id);
        }
        payment(h, id, "DEPOSIT", BigDecimal.valueOf(lscs ? 15000 : 5000), by, admitted.plus(Duration.ofMinutes(20)));
        return id;
    }

    private UUID lscsSurgery(UUID h, Random r, UUID admissionId, UUID patient, Instant start, UUID nurse) {
        Map<String, Object> proc = jdbc.queryForList("SELECT id, name, typical_minutes, default_charge FROM ot_procedures WHERE hospital_id = ? AND name LIKE 'Lower segment%'", h)
                .stream().findFirst().orElse(null);
        Map<String, Object> surgeon = jdbc.queryForList("SELECT id, user_id, full_name FROM doctors WHERE hospital_id = ? AND full_name = 'Dr. Pratibha Patil'", h)
                .stream().findFirst().orElse(null);
        UUID room = jdbc.queryForList("SELECT id FROM ot_rooms WHERE hospital_id = ? AND name LIKE 'OT-1%'", UUID.class, h).stream().findFirst().orElse(null);
        if (proc == null || surgeon == null || room == null) return null;
        LocalDateTime at = LocalDateTime.ofInstant(start, IndiaTime.ZONE).withSecond(0).withNano(0);
        Planned p = new Planned(admissionId, patient, "Lower segment caesarean", "OT-1", "Dr. Pratibha Patil", at, "COMPLETED",
                at.getHour() < 8 || at.getHour() >= 20 ? "EMERGENCY" : "ELECTIVE", "SPINAL");
        insertSurgery(h, r, p, at, (Integer) proc.get("typical_minutes"), proc, surgeon, room, nurse);
        return jdbc.queryForObject("SELECT id FROM surgeries WHERE admission_id = ? ORDER BY created_at DESC LIMIT 1", UUID.class, admissionId);
    }

    private void payment(UUID h, UUID admissionId, String kind, BigDecimal amount, UUID by, Instant at) {
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(at));
        String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(h, "RCP:" + fy));
        jdbc.update("""
                INSERT INTO ipd_payments (id, hospital_id, admission_id, receipt_number, kind, amount, mode, reference, idempotency_key,
                    received_by, received_at)
                VALUES (?, ?, ?, ?, ?, ?, 'UPI', ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, receipt, kind, amount.setScale(2, java.math.RoundingMode.HALF_UP),
                "UTR" + (100000 + Math.abs(admissionId.hashCode() % 899999)), "demo-" + UUID.randomUUID(), by, Db.ts(at));
    }

    /** The discharged mother's bill is paid in full at discharge. */
    private void settle(UUID h, UUID admissionId, UUID by, Instant discharged) {
        BigDecimal charges = jdbc.queryForObject("SELECT COALESCE(sum(amount), 0) FROM ipd_charges WHERE admission_id = ?", BigDecimal.class, admissionId);
        BigDecimal beds = jdbc.queryForObject("""
                SELECT COALESCE(sum(daily_rate * GREATEST(1, CEIL(EXTRACT(EPOCH FROM (COALESCE(to_at, now()) - from_at)) / 86400.0))), 0)
                FROM bed_stays WHERE admission_id = ?
                """, BigDecimal.class, admissionId);
        BigDecimal paid = jdbc.queryForObject("SELECT COALESCE(sum(amount), 0) FROM ipd_payments WHERE admission_id = ?", BigDecimal.class, admissionId);
        BigDecimal due = charges.add(beds).subtract(paid);
        if (due.signum() > 0) payment(h, admissionId, "PAYMENT", due, by, discharged.minus(Duration.ofMinutes(30)));
    }

    /** One pregnancy with a visit about every four weeks from 8 weeks up to lastVisit. */
    private UUID pregnancy(UUID h, Random r, UUID patient, UUID doctorId, UUID nurse, LocalDate lmp, LocalDate lastVisit,
                           boolean delivered, String risk) {
        UUID id = UUID.randomUUID();
        int gravida = 1 + r.nextInt(3);
        int para = gravida - 1;
        boolean scan = r.nextInt(3) > 0;
        LocalDate eddLmp = lmp.plusYears(1).minusMonths(3).plusDays(7);
        LocalDate usgDate = lmp.plusWeeks(12);
        boolean scanDone = scan && usgDate.isBefore(lastVisit);
        LocalDate eddUsg = scanDone ? eddLmp.plusDays(r.nextInt(9) - 4) : null;
        String blood = new String[]{"B+", "O+", "A+", "AB+", "O+", "B+", "A-"}[r.nextInt(7)];
        jdbc.update("""
                INSERT INTO pregnancies (id, hospital_id, patient_id, doctor_id, lmp, edd_by_lmp, edd_by_usg, usg_date, gravida, para,
                    abortions, living, blood_group, risk_factors, status, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?)
                """, id, h, patient, doctorId, lmp, eddLmp, eddUsg, scanDone ? usgDate : null, gravida, para, para, blood,
                risk, delivered ? "DELIVERED" : "ONGOING", nurse, Db.ts(lmp.plusWeeks(8).atStartOfDay(IndiaTime.ZONE).toInstant()));
        boolean hypertensive = risk != null && risk.startsWith("Hypertension");
        boolean anaemic = r.nextInt(5) == 0;
        double weight = 48 + r.nextInt(14);
        LocalDate visit = lmp.plusWeeks(8).plusDays(r.nextInt(7));
        while (!visit.isAfter(lastVisit)) {
            int ga = (int) java.time.temporal.ChronoUnit.DAYS.between(lmp, visit);
            if (eddUsg != null) ga = 280 - (int) java.time.temporal.ChronoUnit.DAYS.between(visit, eddUsg);
            int wk = ga / 7;
            LocalDate next = visit.plusWeeks(wk >= 36 ? 1 : wk >= 28 ? 2 : 4);
            int sys = hypertensive && wk >= 24 ? 132 + wk / 2 + r.nextInt(8) : 106 + r.nextInt(18);
            int dia = hypertensive && wk >= 24 ? 86 + r.nextInt(8) : 68 + r.nextInt(12);
            double hb = anaemic ? 8.6 + r.nextInt(12) / 10.0 : 10.4 + r.nextInt(18) / 10.0;
            Integer fh = wk >= 20 ? wk - 1 + r.nextInt(3) : null;
            Integer fhr = wk >= 12 ? 132 + r.nextInt(22) : null;
            String albumin = hypertensive && wk >= 30 ? "1+" : "NIL";
            jdbc.update("""
                    INSERT INTO antenatal_visits (id, hospital_id, pregnancy_id, visit_date, ga_days, weight_kg, bp_systolic, bp_diastolic,
                        fundal_height_cm, fetal_heart_rate, haemoglobin, urine_albumin, urine_sugar, oedema, presentation, notes,
                        next_visit_date, recorded_by, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'NIL', ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, visit, ga, BigDecimal.valueOf(weight + wk * 0.35).setScale(1, java.math.RoundingMode.HALF_UP),
                    sys, dia, fh, fhr, BigDecimal.valueOf(hb).setScale(1, java.math.RoundingMode.HALF_UP), albumin,
                    hypertensive && wk >= 30, wk >= 32 ? "Cephalic" : null,
                    hypertensive && wk >= 28 ? "BP raised. Labetalol started, review in a week, watch for headache or blurred vision."
                            : anaemic ? "Hb low. Iron sucrose infusion planned; diet advice given." : VISIT_NOTES[r.nextInt(VISIT_NOTES.length)],
                    next, nurse, Db.ts(visit.atTime(11, 0).atZone(IndiaTime.ZONE).toInstant()));
            weight += 0;
            visit = next;
        }
        return id;
    }

    private int delivery(UUID h, String code, Random r, UUID admissionId, UUID mother, UUID pregnancyId, UUID surgeryId, boolean lscs,
                         Instant born, LocalDate lmp, UUID doctorId, String doctorName, UUID nurse, boolean registerBaby) {
        UUID id = UUID.randomUUID();
        Map<String, Object> m = jdbc.queryForMap("SELECT first_name, last_name, phone, address, city FROM patients WHERE id = ?", mother);
        String father = FATHERS[r.nextInt(FATHERS.length)] + " " + m.get("last_name");
        int ga = (int) java.time.temporal.ChronoUnit.DAYS.between(lmp, IndiaTime.dateOf(born)) / 7;
        boolean twins = r.nextInt(12) == 0;
        jdbc.update("""
                INSERT INTO deliveries (id, hospital_id, patient_id, admission_id, pregnancy_id, surgery_id, labour_onset, labour_onset_at,
                    delivered_at, mode, lscs_indication, ga_weeks, perineum, placenta, blood_loss_ml, complications, mother_condition,
                    attendant_doctor_id, attendant_name, attendant_type, father_name, religion, father_education, mother_education,
                    father_occupation, mother_occupation, mother_age_at_marriage, informant_name, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, mother, admissionId, pregnancyId, surgeryId, lscs ? "NO_LABOUR" : "SPONTANEOUS",
                lscs ? null : Db.ts(born.minus(Duration.ofHours(6 + r.nextInt(6)))), Db.ts(born), lscs ? "LSCS" : "NORMAL",
                lscs ? "Previous LSCS, mother's request for repeat caesarean" : null, ga, lscs ? "NOT_APPLICABLE" : r.nextBoolean() ? "EPISIOTOMY" : "INTACT",
                "Complete", lscs ? 450 + r.nextInt(250) : 200 + r.nextInt(200), null, "Stable, uterus well contracted",
                doctorId, doctorName, "DOCTOR", father, r.nextInt(5) == 0 ? "Muslim" : r.nextInt(6) == 0 ? "Buddhist" : "Hindu",
                new String[]{"Secondary", "Higher secondary", "Graduate"}[r.nextInt(3)], new String[]{"Secondary", "Higher secondary", "Graduate"}[r.nextInt(3)],
                OCCUPATIONS[r.nextInt(OCCUPATIONS.length)], "Housewife", 19 + r.nextInt(6), father + " (father)", nurse, Db.ts(born.plus(Duration.ofMinutes(40))));
        int babies = twins ? 2 : 1;
        int year = IndiaTime.dateOf(born).getYear();
        for (int i = 1; i <= babies; i++) {
            UUID baby = UUID.randomUUID();
            String sex = r.nextBoolean() ? "MALE" : "FEMALE";
            int weight = twins ? 2100 + r.nextInt(400) : 2600 + r.nextInt(900);
            UUID patientId = null;
            if (registerBaby) {
                patientId = UUID.randomUUID();
                String uhid = code + "-" + String.format("%06d", counters.next(h, "UHID"));
                jdbc.update("""
                        INSERT INTO patients (id, hospital_id, uhid, first_name, last_name, gender, date_of_birth, phone, address, city,
                            emergency_contact_name, emergency_contact_phone, created_by, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, patientId, h, uhid, "Baby of " + m.get("first_name") + (twins ? " (" + (char) ('A' + i - 1) + ")" : ""),
                        m.get("last_name"), sex, IndiaTime.dateOf(born), m.get("phone"), m.get("address"), m.get("city"),
                        m.get("first_name") + " " + m.get("last_name") + " (mother)", m.get("phone"), nurse, Db.ts(born.plus(Duration.ofHours(2))));
            }
            jdbc.update("""
                    INSERT INTO newborns (id, hospital_id, delivery_id, birth_order, register_number, sex, weight_grams, apgar_1, apgar_5,
                        birth_status, resuscitation, baby_patient_id, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'LIVE', ?, ?, ?)
                    """, baby, h, id, i, "BR/" + year + "/" + String.format("%04d", counters.next(h, "BIRTH:" + year)), sex, weight,
                    7 + r.nextInt(2), 9, r.nextInt(6) == 0 ? "SUCTION" : "NONE", patientId, Db.ts(born.plus(Duration.ofMinutes(40))));
        }
        return babies;
    }

    // ------------------------------------------------------------------ ICU chart

    private void icu(UUID h, Random r) {
        if (count("SELECT count(*) FROM icu_hourly WHERE hospital_id = ?", h) > 0) return;
        UUID nurse = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'NURSE' ORDER BY created_at", UUID.class, h)
                .stream().findFirst().orElse(null);
        if (nurse == null) return;
        Instant now = Instant.now();
        Instant currentHour = com.medicore.hms.icu.IcuService.hourOf(now);
        int patients = 0, n = 0;
        List<Map<String, Object>> icuPatients = jdbc.queryForList("""
                SELECT a.id, a.admitted_at, a.provisional_diagnosis, p.date_of_birth FROM admissions a
                JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id JOIN patients p ON p.id = a.patient_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' AND w.ward_type = 'ICU' ORDER BY b.code
                """, h);
        // One adult on the ventilator: a pneumonia if there is one charted long enough, otherwise the longest-stay adult.
        UUID ventId = null;
        long best = -1;
        for (Map<String, Object> a : icuPatients) {
            int age = Db.ageOn(((java.sql.Date) a.get("date_of_birth")).toLocalDate(), IndiaTime.today());
            long hrs = Duration.between(((java.sql.Timestamp) a.get("admitted_at")).toInstant(), now).toHours();
            String dx = String.valueOf(a.get("provisional_diagnosis")).toLowerCase();
            if (age < 13 || hrs < 1 || dx.contains("hypertensive")) continue;
            long score = hrs + (dx.contains("pneumonia") ? 10000 : 0);
            if (score > best) { best = score; ventId = (UUID) a.get("id"); }
        }
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.admitted_at, a.provisional_diagnosis, p.date_of_birth FROM admissions a
                JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id JOIN patients p ON p.id = a.patient_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' AND w.ward_type = 'ICU' ORDER BY b.code
                """, h)) {
            UUID adm = (UUID) a.get("id");
            Instant admitted = ((java.sql.Timestamp) a.get("admitted_at")).toInstant();
            int age = Db.ageOn(((java.sql.Date) a.get("date_of_birth")).toLocalDate(), IndiaTime.today());
            boolean child = age < 13;
            String dx = String.valueOf(a.get("provisional_diagnosis")).toLowerCase();
            boolean hypertensive = dx.contains("hypertensive");
            Instant from = com.medicore.hms.icu.IcuService.hourOf(admitted);
            if (from.isBefore(currentHour.minus(Duration.ofHours(36)))) from = currentHour.minus(Duration.ofHours(36));
            int hours = (int) Duration.between(from, currentHour).toHours();
            boolean ventilated = adm.equals(ventId);
            for (int k = 0; k <= hours; k++) {
                Instant hour = from.plus(Duration.ofHours(k));
                double better = Math.min(1.0, k / (double) Math.max(12, hours));
                int hr = child ? 150 - (int) (25 * better) + r.nextInt(10) : (ventilated ? 112 : 96) - (int) (16 * better) + r.nextInt(8);
                int sys = hypertensive ? 186 - (int) (40 * better) + r.nextInt(8) : child ? 92 + r.nextInt(10) : 112 + r.nextInt(16);
                int dia = hypertensive ? 112 - (int) (24 * better) + r.nextInt(6) : child ? 56 + r.nextInt(8) : 68 + r.nextInt(10);
                int spo2 = ventilated ? 91 + (int) (5 * better) + r.nextInt(2) : child ? 92 + (int) (5 * better) + r.nextInt(2) : 95 + r.nextInt(4);
                int rr = child ? 46 - (int) (12 * better) + r.nextInt(4) : ventilated ? 14 + r.nextInt(3) : 18 + r.nextInt(6);
                double temp = (k < 8 && (ventilated || child) ? 38.4 : 37.0) + r.nextInt(6) / 10.0 - (k < 8 ? 0 : 0.2);
                Integer gcs = ventilated ? null : child ? null : 15;
                Integer pain = ventilated || child ? null : r.nextInt(4);
                String event = null;
                if (hypertensive && k == hours - 4) { sys = 188; dia = 114; hr = 104; event = "Headache again. BP 188/114, Dr. Patil informed, labetalol increased."; }
                if (child && k == hours - 7) { spo2 = 89; rr = 52; event = "Desaturated to 89% while feeding. Suctioned, flow increased."; }
                if (ventilated && k == 2) { sys = 86; dia = 52; event = "BP low after sedation. Noradrenaline started as advised."; }
                boolean ventRow = ventilated;
                jdbc.update("""
                        INSERT INTO icu_hourly (id, hospital_id, admission_id, chart_hour, heart_rate, bp_systolic, bp_diastolic, spo2, resp_rate,
                            temperature_c, gcs, pain_score, vent_mode, fio2, peep, tidal_volume, set_rate, note, recorded_by, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, adm, Db.ts(hour), hr, sys, dia, spo2, rr,
                        BigDecimal.valueOf(temp).setScale(1, java.math.RoundingMode.HALF_UP), gcs, pain,
                        ventRow ? (k < hours - 6 ? "SIMV" : "PSV") : child ? "HFNC" : null,
                        ventRow ? Integer.valueOf(k < 10 ? 60 : k < 20 ? 50 : 40) : child ? Integer.valueOf(40) : null,
                        ventRow ? BigDecimal.valueOf(k < 10 ? 10 : 8) : null, ventRow ? 450 : null,
                        ventRow ? (k < hours - 6 ? 14 : null) : null,
                        event != null ? event : k == 0 ? "Received in ICU. Monitors attached." : k % 6 == 0 ? (ventilated ? "ET suction done, secretions thick. Position changed." : "Position changed. Back care given.") : null,
                        nurse, Db.ts(hour.plus(Duration.ofMinutes(5))));
                // Intake and output every hour.
                int iv = child ? 30 : 80;
                fluid(h, adm, hour.plus(Duration.ofMinutes(10)), "IN", "IV", iv, nurse);
                if (ventilated && k % 3 == 0) fluid(h, adm, hour.plus(Duration.ofMinutes(15)), "IN", "FEED", 150, nurse);
                if (!ventilated && !child && k % 3 == 1) fluid(h, adm, hour.plus(Duration.ofMinutes(20)), "IN", "ORAL", 100 + r.nextInt(3) * 50, nurse);
                if (child && k % 3 == 0) fluid(h, adm, hour.plus(Duration.ofMinutes(20)), "IN", "FEED", 60, nurse);
                int urine = child ? 20 + r.nextInt(25) : (k < 4 && ventilated ? 25 : 45 + r.nextInt(50));
                fluid(h, adm, hour.plus(Duration.ofMinutes(50)), "OUT", "URINE", urine, nurse);
                if (ventilated && k % 8 == 4) fluid(h, adm, hour.plus(Duration.ofMinutes(30)), "OUT", "NG_ASPIRATE", 40, nurse);
            }
            // Infusions running now.
            if (ventilated) {
                infusion(h, adm, "Midazolam", "50 mg in 50 ml NS", "mg/hr", from, nurse, new double[]{3, 2}, hours);
                infusion(h, adm, "Fentanyl", "500 mcg in 50 ml NS", "mcg/min", from, nurse, new double[]{1.5}, hours);
                infusion(h, adm, "Noradrenaline", "4 mg in 50 ml D5", "mcg/kg/min", from.plus(Duration.ofHours(1)), nurse, new double[]{0.1, 0.06, 0.04}, hours);
            } else if (hypertensive) {
                infusion(h, adm, "Labetalol", "200 mg in 200 ml NS", "mg/hr", from, nurse, new double[]{60, 40, 20}, hours);
            } else if (child) {
                infusion(h, adm, "Maintenance IV fluid (N/2 + 5% dextrose)", null, "ml/hr", from, nurse, new double[]{30}, hours);
            } else {
                infusion(h, adm, "Pantoprazole", "80 mg in 100 ml NS", "mg/hr", from, nurse, new double[]{8}, hours);
            }
            patients++;
        }
        if (patients > 0) log.info("Demo ICU: charts for {} patients", patients);
    }

    private void fluid(UUID h, UUID adm, Instant at, String direction, String kind, int ml, UUID nurse) {
        if (at.isAfter(Instant.now())) return;
        jdbc.update("""
                INSERT INTO icu_fluids (id, hospital_id, admission_id, recorded_at, direction, kind, volume_ml, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, adm, Db.ts(at), direction, kind, ml, nurse, Db.ts(at));
    }

    /** An infusion started at "from", with its rate stepped down evenly over the hours since. */
    private void infusion(UUID h, UUID adm, String drug, String concentration, String unit, Instant from, UUID nurse, double[] rates, int hours) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO icu_infusions (id, hospital_id, admission_id, drug, concentration, unit, started_at, started_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, adm, drug, concentration, unit, Db.ts(from.plus(Duration.ofMinutes(20))), nurse);
        for (int i = 0; i < rates.length; i++) {
            Instant at = from.plus(Duration.ofMinutes(20)).plus(Duration.ofHours((long) hours * i / rates.length));
            jdbc.update("INSERT INTO icu_infusion_rates (id, hospital_id, infusion_id, rate, from_at, recorded_by) VALUES (?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), h, id, BigDecimal.valueOf(rates[i]), Db.ts(at), nurse);
        }
    }

    // ------------------------------------------------------------------ medication chart

    /** medicine name prefix | strength | dose | route | frequency, by the kind of case. */
    private static final Map<String, List<String[]>> REGIMENS = Map.of(
            "fever", List.of(new String[]{"Paracetamol", "650 mg", "650 mg", "PO", "TDS"}, new String[]{"Amoxicillin + Clavulanic acid", "625 mg", "625 mg", "PO", "BD"},
                    new String[]{"Pantoprazole", "40 mg", "40 mg", "PO", "OD"}, new String[]{"Ondansetron", "4 mg", "4 mg", "PO", "SOS"}),
            "surgery", List.of(new String[]{"Amoxicillin + Clavulanic acid", "625 mg", "625 mg", "PO", "BD"}, new String[]{"Diclofenac", "50 mg", "50 mg", "PO", "TDS"},
                    new String[]{"Pantoprazole", "40 mg", "40 mg", "PO", "OD"}, new String[]{"Paracetamol", "650 mg", "650 mg", "PO", "SOS"}),
            "child", List.of(new String[]{"Paracetamol", "120 mg/5 ml", "5 ml", "PO", "Q6H"}, new String[]{"Amoxicillin", "250 mg/5 ml", "5 ml", "PO", "TDS"},
                    new String[]{"Salbutamol", "2 mg/5 ml", "2.5 ml", "PO", "TDS"}),
            "mother", List.of(new String[]{"Iron + Folic acid", "100 mg/0.5 mg", "1 tablet", "PO", "OD"}, new String[]{"Calcium + Vitamin D3", "500 mg/250 IU", "1 tablet", "PO", "BD"},
                    new String[]{"Paracetamol", "500 mg", "500 mg", "PO", "TDS"}),
            "medical", List.of(new String[]{"Metformin", "500 mg", "500 mg", "PO", "BD"}, new String[]{"Amlodipine", "5 mg", "5 mg", "PO", "OD"},
                    new String[]{"Pantoprazole", "40 mg", "40 mg", "PO", "OD"}, new String[]{"Atorvastatin", "10 mg", "10 mg", "PO", "HS"}));

    private void medicationCharts(UUID h, Random r) {
        if (count("SELECT count(*) FROM medication_orders WHERE hospital_id = ?", h) > 0) return;
        UUID nurse = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'NURSE' ORDER BY created_at", UUID.class, h)
                .stream().findFirst().orElse(null);
        if (nurse == null) return;
        List<Map<String, Object>> meds = jdbc.queryForList("SELECT id, name, strength FROM medicines WHERE hospital_id = ? AND active ORDER BY name", h);
        Instant now = Instant.now();
        int orders = 0;
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.admitted_at, a.provisional_diagnosis, d.user_id AS doctor_user, dep.name AS department, p.date_of_birth
                FROM admissions a JOIN doctors d ON d.id = a.doctor_id JOIN departments dep ON dep.id = d.department_id
                JOIN patients p ON p.id = a.patient_id WHERE a.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY a.admitted_at
                """, h)) {
            String dept = (String) a.get("department");
            String dx = String.valueOf(a.get("provisional_diagnosis")).toLowerCase();
            int age = Db.ageOn(((java.sql.Date) a.get("date_of_birth")).toLocalDate(), IndiaTime.today());
            String kind = age < 13 ? "child" : dept.startsWith("Obstetrics") ? "mother"
                    : dept.equals("General Surgery") || dept.equals("Orthopaedics") ? "surgery"
                    : dx.contains("fever") || dx.contains("pneumonia") || dx.contains("dengue") || dx.contains("gastro") ? "fever" : "medical";
            Instant start = ((java.sql.Timestamp) a.get("admitted_at")).toInstant().plus(Duration.ofMinutes(45));
            if (start.isAfter(now)) start = now.minus(Duration.ofMinutes(10));
            for (String[] reg : REGIMENS.get(kind)) {
                Map<String, Object> med = meds.stream().filter(m -> reg[0].equals(m.get("name")) && reg[1].equals(m.get("strength"))).findFirst().orElse(null);
                if (med == null) continue;
                UUID id = UUID.randomUUID();
                String name = med.get("name") + (med.get("strength") == null ? "" : " " + med.get("strength"));
                jdbc.update("""
                        INSERT INTO medication_orders (id, hospital_id, admission_id, medicine_id, medicine_name, dose, route, frequency,
                            instructions, start_at, stop_at, ordered_by, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, id, h, a.get("id"), med.get("id"), name, reg[2], reg[3], reg[4],
                        reg[4].equals("SOS") ? "If temperature above 100 °F or vomiting" : reg[3].equals("PO") ? "After food" : null,
                        Db.ts(start), Db.ts(start.plus(Duration.ofDays(5))), a.get("doctor_user"), Db.ts(start));
                orders++;
                // Past doses charted by the nurses, except the last one or two on some wards: those show as overdue.
                boolean leaveGap = r.nextInt(4) == 0;
                for (Instant dose : com.medicore.hms.medication.MedicationSchedule.doses(reg[4], start, null, start, now.minus(Duration.ofMinutes(45)))) {
                    if (leaveGap && dose.isAfter(now.minus(Duration.ofHours(5)))) continue;
                    boolean held = r.nextInt(40) == 0;
                    jdbc.update("""
                            INSERT INTO medication_administrations (id, hospital_id, order_id, scheduled_at, status, given_at, note, recorded_by, created_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """, UUID.randomUUID(), h, id, Db.ts(dose), held ? "HELD" : "GIVEN",
                            Db.ts(dose.plus(Duration.ofMinutes(r.nextInt(35)))), held ? "Patient nil by mouth for a scan" : null, nurse,
                            Db.ts(dose.plus(Duration.ofMinutes(40))));
                }
                if (reg[4].equals("SOS") && r.nextBoolean()) {
                    Instant given = now.minus(Duration.ofHours(2 + r.nextInt(8)));
                    if (given.isAfter(start)) {
                        jdbc.update("""
                                INSERT INTO medication_administrations (id, hospital_id, order_id, status, given_at, note, recorded_by, created_at)
                                VALUES (?, ?, ?, 'GIVEN', ?, ?, ?, ?)
                                """, UUID.randomUUID(), h, id, Db.ts(given), "Temperature 101 °F", nurse, Db.ts(given));
                    }
                }
            }
        }
        log.info("Demo medication chart: {} orders", orders);
    }

    private static UUID pick(List<Map<String, Object>> patients, Set<UUID> busy, String gender, Random r) {
        for (int i = 0; i < 200 && !patients.isEmpty(); i++) {
            Map<String, Object> p = patients.get(r.nextInt(patients.size()));
            UUID id = (UUID) p.get("id");
            if (busy.contains(id) || (gender != null && !gender.equals(p.get("gender")))) continue;
            busy.add(id);
            return id;
        }
        return null;
    }

    private static final String[] ASSISTANTS = {"Dr. Chandrakant Barela", "Dr. Sharvari Patil", "Dr. Chandrakant Barela"};
    private static final String[] ANAESTHETISTS = {"Dr. Kiran Joshi", "Dr. Manisha Deshmukh"};
    private static final String[] MEN = {"Prakash", "Sunil", "Ganesh", "Rajesh", "Dilip", "Santosh"};
    private static final String[] WOMEN = {"Meena", "Sunita", "Kavita", "Asha", "Vandana"};

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
