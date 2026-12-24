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
