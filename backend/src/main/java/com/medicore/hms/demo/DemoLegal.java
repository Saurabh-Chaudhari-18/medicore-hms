package com.medicore.hms.demo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.legal.ConsentService;
import com.medicore.hms.legal.ConsentTexts;
import com.medicore.hms.legal.MlcService.Injury;
import com.medicore.hms.patient.Gender;
import com.medicore.hms.patient.Patient;
import com.medicore.hms.patient.PatientRepository;
import com.medicore.hms.tenant.Hospital;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Demo data for the legal records: about four months of medico-legal cases from casualty (road accidents on the
 * Chopda roads, farm poisoning, snake and dog bites, assaults, burns, falls, an unknown patient, a brought-dead case),
 * consent forms for the theatre list and the wards (with one template already revised to version 2), and ABHA numbers
 * on some patients. Every person, number and event is invented. Each part is added only if it is still empty.
 */
@Component
@Profile("demo")
public class DemoLegal {

    private static final Logger log = LoggerFactory.getLogger(DemoLegal.class);
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private static final List<String> MALE = List.of("Ravindra", "Sunil", "Dnyaneshwar", "Bhushan", "Kailas", "Yogesh",
            "Sanjay", "Gopal", "Raju", "Vitthal", "Pankaj", "Dinesh", "Samadhan", "Nilesh", "Bhagwan", "Eknath");
    private static final List<String> FEMALE = List.of("Sangita", "Vandana", "Lata", "Mangala", "Jyoti", "Rekha", "Usha",
            "Sarita", "Kalpana", "Bharati", "Sushila", "Nirmala");
    private static final List<String> SURNAMES = List.of("Patil", "Mahajan", "Koli", "Bhil", "Chaudhari", "Sonawane",
            "Baviskar", "Badgujar", "Marathe", "Pardeshi", "Wani", "Dhangar", "Bari", "Sapkale", "Nikam");
    private static final List<String> VILLAGES = List.of("Adavad", "Lasur", "Dhanora", "Chahardi", "Velode", "Ghodgaon",
            "Akulkhede", "Hated", "Chopda");
    private static final List<String> OFFICERS = List.of("HC Sanjay Baviskar|1187", "PC Ravindra Sonawane|2264",
            "ASI Prakash Koli|904", "PSI Meena Chaudhari|—", "HC Dilip Mahajan|1342", "PC Kiran Sapkale|2519");

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final PatientRepository patients;
    private final ConsentService consents;
    private final ObjectMapper json;

    public DemoLegal(JdbcTemplate jdbc, CounterService counters, PatientRepository patients, ConsentService consents,
                     ObjectMapper json) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.patients = patients;
        this.consents = consents;
        this.json = json;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        Random r = new Random(hospital.getCode().hashCode() * 31L + 11);
        abha(h, r);
        templates(h);
        mlcs(hospital, r);
        consentForms(h, r);
    }

    // ------------------------------------------------------------------ ABHA

    private void abha(UUID h, Random r) {
        if (count("SELECT count(*) FROM patients WHERE hospital_id = ? AND abha_number IS NOT NULL", h) > 0) return;
        List<Map<String, Object>> list = jdbc.queryForList("""
                SELECT id, first_name, last_name FROM patients WHERE hospital_id = ? AND phone <> '0000000000'
                ORDER BY uhid LIMIT 400
                """, h);
        int made = 0;
        for (int i = 0; i < list.size() && made < 24; i += 7) {
            Map<String, Object> p = list.get(i);
            String number = "91" + String.format("%012d", Math.abs(r.nextLong()) % 1_000_000_000_000L);
            String address = null;
            if (made % 3 != 2) {
                String name = (p.get("first_name") + "" + p.get("last_name")).toLowerCase().replaceAll("[^a-z]", "");
                if (name.length() > 14) name = name.substring(0, 14);
                address = (name.length() < 8 ? name + (1000 + r.nextInt(9000)) : name + (10 + r.nextInt(89))) + "@abdm";
            }
            if (count("SELECT count(*) FROM patients WHERE hospital_id = ? AND (abha_number = ? OR abha_address = ?)",
                    h, number, address == null ? "-" : address) > 0) continue;
            jdbc.update("UPDATE patients SET abha_number = ?, abha_address = ? WHERE id = ?", number, address, p.get("id"));
            made++;
        }
        log.info("Demo ABHA: {} patients", made);
    }

    // ------------------------------------------------------------------ consent templates

    /** The built-in wording from August, and the general consent revised in November (version 2). */
    private void templates(UUID h) {
        if (count("SELECT count(*) FROM consent_templates WHERE hospital_id = ?", h) > 0) return;
        Instant august = IndiaTime.startOf(IndiaTime.today().minusMonths(4).withDayOfMonth(10));
        for (String kind : ConsentTexts.KINDS) {
            ConsentTexts.Text t = ConsentTexts.defaults(kind);
            jdbc.update("""
                    INSERT INTO consent_templates (id, hospital_id, kind, version, title_en, title_mr, body_en, body_mr, change_note, created_at)
                    VALUES (?, ?, ?, 1, ?, ?, ?, ?, 'Built-in wording', ?)
                    """, UUID.randomUUID(), h, kind, t.titleEn(), t.titleMr(), t.bodyEn(), t.bodyMr(), Db.ts(august));
        }
        UUID admin = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'ADMIN' ORDER BY created_at",
                UUID.class, h).stream().findFirst().orElse(null);
        ConsentTexts.Text g = ConsentTexts.defaults("GENERAL");
        String en = g.bodyEn().replace("I agree to follow the hospital's rules.",
                "I agree to follow the hospital's rules, including one attendant with the patient and visiting hours of 11 am to 1 pm and 5 pm to 7 pm.");
        String mr = g.bodyMr().replace("मी रुग्णालयाचे नियम पाळीन.",
                "मी रुग्णालयाचे नियम पाळीन, यात रुग्णासोबत एकच नातेवाईक आणि भेटीची वेळ सकाळी ११ ते १ व सायंकाळी ५ ते ७ यांचा समावेश आहे.");
        jdbc.update("""
                INSERT INTO consent_templates (id, hospital_id, kind, version, title_en, title_mr, body_en, body_mr, change_note,
                    created_by, created_at)
                VALUES (?, ?, 'GENERAL', 2, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, g.titleEn(), g.titleMr(), en, mr,
                "Added the one-attendant rule and visiting hours", admin,
                Db.ts(IndiaTime.startOf(IndiaTime.today().minusDays(12)).plus(Duration.ofHours(11))));
    }

    // ------------------------------------------------------------------ MLC register

    private record Case(LocalDateTime arrived, String type, String broughtBy, String broughtByName, String broughtByPhone,
                        Gender gender, int age, String village, String history, String findings, List<Injury> injuries,
                        String policeStation, String outcome, String outcomeNote, boolean unknown, UUID patientId,
                        UUID admissionId, boolean draft, boolean policePending, String amendment) {
    }

    private void mlcs(Hospital hospital, Random r) {
        UUID h = hospital.getId();
        if (count("SELECT count(*) FROM medico_legal_cases WHERE hospital_id = ?", h) > 0) return;
        Map<String, UUID> doctorUser = new HashMap<>();
        Map<String, UUID> doctorId = new HashMap<>();
        for (Map<String, Object> d : jdbc.queryForList("SELECT id, user_id, full_name FROM doctors WHERE hospital_id = ?", h)) {
            doctorUser.put((String) d.get("full_name"), (UUID) d.get("user_id"));
            doctorId.put((String) d.get("full_name"), (UUID) d.get("id"));
        }
        List<String> casualty = List.of("Dr. Chandrakant Barela", "Dr. Sharvari Patil");
        if (!doctorId.keySet().containsAll(casualty)) return;
        UUID reception = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'RECEPTIONIST' ORDER BY created_at",
                UUID.class, h).stream().findFirst().orElse(null);
        if (reception == null) return;

        LocalDateTime now = LocalDateTime.now(IndiaTime.ZONE);
        LocalDate start = now.toLocalDate().minusMonths(4).withDayOfMonth(1);
        List<Case> cases = new ArrayList<>();
        // Road accidents admitted on the wards now: their MLC came first, in casualty.
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.admitted_at, p.gender, p.date_of_birth, p.city FROM admissions a
                JOIN patients p ON p.id = a.patient_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' AND a.reason ILIKE 'Road accident%'
                """, h)) {
            LocalDateTime admitted = LocalDateTime.ofInstant(((java.sql.Timestamp) a.get("admitted_at")).toInstant(), IndiaTime.ZONE);
            String village = a.get("city") == null ? "Chopda" : (String) a.get("city");
            cases.add(new Case(admitted.minusMinutes(50), "ROAD_ACCIDENT", "AMBULANCE_108", "108 ambulance (pilot Sandip Koli)", null,
                    Gender.valueOf((String) a.get("gender")), 30, village,
                    "Motorcycle skidded on the Chopda–Yawal road near " + village + " and the patient fell on the left side. Brought by 108. No helmet, as told by the patient.",
                    "Conscious and oriented, GCS 15/15. Pulse 102/min, BP 124/80 mmHg, SpO2 98%. No smell of alcohol. Deformity and swelling of the left leg, distal pulses felt.",
                    List.of(new Injury("Left leg, middle third", null, "FRACTURE", "Deformity with abnormal mobility; X-ray shows fracture of both bones"),
                            new Injury("Left elbow, outer side", "5 x 3 cm", "ABRASION", "Reddish, with mud"),
                            new Injury("Left knee, front", "3 x 2 cm", "ABRASION", null)),
                    "Chopda Rural Police Station", "ADMITTED", "Admitted to the orthopaedic ward under Dr. Bharat Patil",
                    false, (UUID) a.get("patient_id"), (UUID) a.get("id"), false, false, null));
        }
        // The rest of the four months.
        int days = (int) Duration.between(start.atStartOfDay(), now).toDays();
        String[] plan = {"ROAD_ACCIDENT", "POISONING", "ROAD_ACCIDENT", "SNAKE_BITE", "DOG_BITE", "ASSAULT", "ROAD_ACCIDENT",
                "FALL", "POISONING", "SNAKE_BITE", "ROAD_ACCIDENT", "BURNS", "DOG_BITE", "ASSAULT", "ROAD_ACCIDENT",
                "UNKNOWN_UNCONSCIOUS", "FALL", "POISONING", "ROAD_ACCIDENT", "SNAKE_BITE", "ELECTRIC_SHOCK", "DOG_BITE",
                "ROAD_ACCIDENT", "ASSAULT", "BROUGHT_DEAD", "POISONING", "ROAD_ACCIDENT", "FALL", "SEXUAL_ASSAULT",
                "DOG_BITE", "ROAD_ACCIDENT", "SNAKE_BITE", "ASSAULT", "ROAD_ACCIDENT"};
        for (int i = 0; i < plan.length; i++) {
            LocalDate day = start.plusDays((long) i * days / plan.length + r.nextInt(3));
            if (!day.isBefore(now.toLocalDate())) day = now.toLocalDate().minusDays(1);
            int hour = switch (plan[i]) {
                case "SNAKE_BITE" -> 19 + r.nextInt(4);
                case "BROUGHT_DEAD" -> 6;
                case "ROAD_ACCIDENT" -> r.nextBoolean() ? 9 + r.nextInt(4) : 17 + r.nextInt(5);
                default -> 8 + r.nextInt(14);
            };
            cases.add(story(plan[i], day.atTime(hour, r.nextInt(60)), r));
        }
        // Today and yesterday: still being written up.
        cases.add(withState(story("ROAD_ACCIDENT", now.minusHours(3), r), true, false));
        cases.add(withState(story("DOG_BITE", now.minusMinutes(70), r), true, true));
        cases.sort(Comparator.comparing(Case::arrived));

        int made = 0;
        int amended = 0;
        for (Case c : cases) {
            if (!c.arrived().isBefore(now)) continue;
            Instant arrived = c.arrived().withSecond(0).withNano(0).atZone(IndiaTime.ZONE).toInstant();
            String fy = IndiaTime.financialYear(c.arrived().toLocalDate());
            String number = "MLC/" + fy + "/" + String.format("%04d", counters.next(h, "MLC:" + fy));
            UUID patientId = c.patientId() != null ? c.patientId() : patient(hospital, c, number, arrived, r);
            String doctor = casualty.get(made % 2);
            String[] officer = OFFICERS.get(r.nextInt(OFFICERS.size())).split("\\|");
            Instant intimated = c.policePending() ? null : arrived.plus(Duration.ofMinutes(15 + r.nextInt(40)));
            Instant signed = c.draft() ? null : arrived.plus(Duration.ofMinutes(60 + r.nextInt(120)));
            Instant outcomeAt = c.outcome() == null ? null
                    : arrived.plus(Duration.ofMinutes(c.admissionId() != null ? 50 : 90 + r.nextInt(240)));
            if (outcomeAt != null && outcomeAt.isAfter(Instant.now())) outcomeAt = Instant.now().minusSeconds(600);
            if (signed != null && signed.isAfter(Instant.now())) signed = Instant.now().minusSeconds(300);
            boolean amend = c.amendment() != null && signed != null;
            UUID id = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO medico_legal_cases (id, hospital_id, mlc_number, patient_id, admission_id, unknown_patient,
                        arrived_at, brought_by, brought_by_name, brought_by_phone, case_type, incident_at, incident_place,
                        history, findings, injuries, examining_doctor_id, police_station, intimation_mode, intimated_at,
                        police_officer_name, police_buckle_number, outcome, outcome_at, outcome_note, status, signed_by,
                        signed_at, amendment_count, created_by, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, h, number, patientId, c.admissionId(), c.unknown(), Db.ts(arrived), c.broughtBy(),
                    c.broughtByName(), c.broughtByPhone(), c.type(), Db.ts(arrived.minus(Duration.ofMinutes(30 + r.nextInt(60)))),
                    c.village(),
                    c.history(), c.findings(), toJson(c.injuries()), doctorId.get(doctor), c.policeStation(),
                    intimated == null ? null : (r.nextInt(5) == 0 ? "WRITTEN" : "PHONE"), Db.ts(intimated),
                    intimated == null ? null : officer[0], intimated == null || officer[1].equals("—") ? null : officer[1],
                    c.draft() ? null : c.outcome(), c.draft() ? null : Db.ts(outcomeAt), c.draft() ? null : c.outcomeNote(),
                    c.draft() ? "DRAFT" : "SIGNED", c.draft() ? null : doctorUser.get(doctor), Db.ts(signed), amend ? 1 : 0,
                    reception, Db.ts(arrived.plusSeconds(240)), Db.ts(amend ? signed.plus(Duration.ofHours(20)) : signed));
            if (amend) {
                Map<String, Object> previous = new LinkedHashMap<>();
                previous.put("policeOfficerName", intimated == null ? null : officer[0]);
                boolean history = c.amendment().startsWith("History");
                previous.put("policeBuckleNumber", history || intimated == null || officer[1].equals("—") ? officer[1] : officer[1] + "7");
                previous.put("outcome", c.outcome());
                previous.put("history", history ? c.history().replace("in the cotton field", "at home") : c.history());
                jdbc.update("""
                        INSERT INTO clinical_amendments (id, hospital_id, entity_type, entity_id, amended_by, amended_by_name,
                            reason, previous_version, created_at)
                        VALUES (?, ?, 'MLC', ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, id, reception, "Rohan Mahajan", c.amendment(), toJson(previous),
                        Db.ts(signed.plus(Duration.ofHours(20))));
                amended++;
            }
            made++;
        }
        log.info("Demo MLC register: {} cases ({} amended)", made, amended);
    }

    private static Case withState(Case c, boolean draft, boolean policePending) {
        return new Case(c.arrived(), c.type(), c.broughtBy(), c.broughtByName(), c.broughtByPhone(), c.gender(), c.age(),
                c.village(), c.history(), c.findings(), draft ? List.of() : c.injuries(), c.policeStation(), c.outcome(),
                c.outcomeNote(), c.unknown(), c.patientId(), c.admissionId(), draft, policePending, null);
    }

    private Case story(String type, LocalDateTime at, Random r) {
        String v = VILLAGES.get(r.nextInt(VILLAGES.size()));
        String sur = SURNAMES.get(r.nextInt(SURNAMES.size()));
        String phone = "9" + String.format("%09d", r.nextInt(1_000_000_000));
        String station = v.equals("Chopda") ? "Chopda City Police Station" : v.equals("Adavad") ? "Adavad Police Station" : "Chopda Rural Police Station";
        String relative = MALE.get(r.nextInt(MALE.size())) + " " + sur;
        int roll = r.nextInt(10);
        return switch (type) {
            case "ROAD_ACCIDENT" -> roll < 4
                    ? new Case(at, type, "AMBULANCE_108", "108 ambulance", null, Gender.MALE, 19 + r.nextInt(30), v,
                    "Two-wheeler hit by a tractor-trolley on the " + v + " road. Brought by 108. Says he lost consciousness for a few minutes.",
                    "Conscious, GCS 14/15, vomited once. Pulse 88/min, BP 130/84 mmHg. Smell of alcohol not present. Pupils equal and reacting.",
                    List.of(new Injury("Right side of forehead", "4 x 1 cm", "LACERATION", "Bone deep, sutured"),
                            new Injury("Right shoulder and arm", "8 x 4 cm", "ABRASION", null)),
                    station, "REFERRED", "Government Medical College, Jalgaon, for a CT scan of the head", false, null, null, false, false,
                    roll == 0 ? "Buckle number of the police constable corrected as read from his identity card" : null)
                    : new Case(at, type, "RELATIVE", relative + " (brother)", phone, r.nextBoolean() ? Gender.MALE : Gender.FEMALE, 16 + r.nextInt(45), v,
                    "Fell from a motorcycle while riding pillion near " + v + " bus stand when the bike braked suddenly.",
                    "Conscious and oriented. Pulse 90/min, BP 118/76 mmHg. Walking with a limp.",
                    List.of(new Injury("Left knee, front", "4 x 3 cm", "ABRASION", null),
                            new Injury("Left forearm, back", "5 x 4 cm", "CONTUSION", "Bluish, tender; X-ray: no fracture"),
                            new Injury("Chin", "2 x 0.5 cm", "LACERATION", "Skin deep, two sutures")),
                    station, "DISCHARGED", "Dressing and sutures done, tetanus toxoid given; review in 5 days", false, null, null, false, false, null);
            case "POISONING" -> new Case(at, type, "RELATIVE", relative + " (husband)", phone, roll < 6 ? Gender.MALE : Gender.FEMALE, 18 + r.nextInt(40), v,
                    roll == 5 ? "Said to have drunk an insecticide kept for the cotton crop, in the cotton field about an hour ago, after a quarrel. The bottle was brought."
                            : "Said to have drunk an insecticide kept for the cotton crop, at home about an hour ago, after a quarrel. The bottle was brought.",
                    "Drowsy but rousable. Smell of insecticide in the breath. Pinpoint pupils, excessive salivation, pulse 56/min, BP 100/60 mmHg, SpO2 93%. Stomach wash given, atropine started. Sample of stomach wash and the bottle sealed and handed to the police.",
                    List.of(), station, roll < 3 ? "REFERRED" : "DISCHARGED",
                    roll < 3 ? "Government Medical College, Jalgaon, for ventilator support" : "Treated in ICU for 4 days; discharged with advice for counselling",
                    false, null, null, false, false,
                    roll == 5 ? "History corrected: the husband says she drank it in the field, not at home" : null);
            case "SNAKE_BITE" -> new Case(at, type, "RELATIVE", relative + " (son)", phone, r.nextBoolean() ? Gender.MALE : Gender.FEMALE, 25 + r.nextInt(40), v,
                    "Bitten by a snake on the right foot while working in the field at " + v + " in the evening. Snake not seen clearly.",
                    "Conscious. Two fang marks on the right foot with swelling up to the ankle. 20-minute whole blood clotting test: not clotted. Anti-snake venom started.",
                    List.of(new Injury("Back of the right foot", "1 cm apart", "BITE", "Two fang marks, oozing, swelling to the ankle")),
                    station, "DISCHARGED", "Anti-snake venom given; clotting normal on day 2; discharged on day 3", false, null, null, false, false, null);
            case "DOG_BITE" -> new Case(at, type, roll < 5 ? "SELF" : "RELATIVE", roll < 5 ? null : relative + " (father)", roll < 5 ? null : phone,
                    roll < 5 ? Gender.MALE : Gender.FEMALE, roll < 5 ? 20 + r.nextInt(40) : 7 + r.nextInt(6), v,
                    "Bitten by a stray dog near the " + v + " weekly market.",
                    "Conscious, comfortable. Category III bite. Wound washed for 15 minutes with soap and water.",
                    List.of(new Injury("Left calf, back", "2 x 1 cm", "BITE", "Lacerated, with tooth marks; not sutured")),
                    station, "DISCHARGED", "Anti-rabies vaccine and immunoglobulin given; vaccine schedule card given", false, null, null, false, false, null);
            case "ASSAULT" -> new Case(at, type, "POLICE", "PC Ravindra Sonawane, " + station, null, Gender.MALE, 25 + r.nextInt(35), v,
                    "Says he was beaten with a stick by two known persons during a quarrel over the field boundary at " + v + ".",
                    "Conscious and oriented. Pulse 92/min, BP 128/82 mmHg. No smell of alcohol.",
                    List.of(new Injury("Back of the head", "4 x 1 cm", "LACERATION", "Contused lacerated wound, scalp deep, sutured"),
                            new Injury("Left forearm, outer side", "6 x 3 cm", "CONTUSION", "Reddish blue, tender; X-ray: no fracture"),
                            new Injury("Back, left side", "10 x 2 cm", "CONTUSION", "Tramline bruise")),
                    station, "DISCHARGED", "Wound sutured, X-rays normal; injury certificate to be given on police requisition", false, null, null, false, false, null);
            case "FALL" -> new Case(at, type, "RELATIVE", relative + " (son)", phone, Gender.MALE, 30 + r.nextInt(30), v,
                    roll < 5 ? "Fell from a mango tree about 12 feet high while plucking fruit at " + v + "."
                            : "Fell from the first-floor slab at a house under construction at " + v + ".",
                    "Conscious, oriented. Pulse 98/min, BP 112/70 mmHg. Tenderness over the right wrist and lower back.",
                    List.of(new Injury("Right wrist", null, "FRACTURE", "Swelling and deformity; X-ray: distal radius fracture"),
                            new Injury("Right hip, outer side", "7 x 5 cm", "CONTUSION", null)),
                    station, roll < 5 ? "DISCHARGED" : "REFERRED",
                    roll < 5 ? "Plaster applied; review in orthopaedic OPD" : "Government Medical College, Jalgaon, for spine evaluation",
                    false, null, null, false, false, null);
            case "BURNS" -> new Case(at, type, "RELATIVE", relative + " (husband)", phone, Gender.FEMALE, 22 + r.nextInt(15), v,
                    "Said to be accidental burns while cooking on a kerosene stove at home in the morning.",
                    "Conscious, in pain. Pulse 110/min, BP 106/70 mmHg. Burns of about 22% body surface. Smell of kerosene on the clothes; clothes kept and handed to the police.",
                    List.of(new Injury("Front of the chest and abdomen", null, "BURN", "Superficial and deep burns, about 14%"),
                            new Injury("Both forearms and hands", null, "BURN", "Superficial burns, about 8%")),
                    station, "REFERRED", "Burns ward, Government Medical College, Jalgaon; statement to be recorded by the police", false, null, null, false, false, null);
            case "UNKNOWN_UNCONSCIOUS" -> new Case(at, type, "PASSER_BY", "Shopkeeper near the bus stand", phone, Gender.MALE, 45, "Chopda bus stand",
                    "Found lying unconscious near the Chopda bus stand by a shopkeeper, who called 108. No one with him; no papers in his pockets.",
                    "Unconscious, GCS 8/15. Pulse 64/min, BP 150/90 mmHg. Smell of alcohol. Left pupil larger than the right. Dirty clothes; a black thread on the right wrist.",
                    List.of(new Injury("Left side of the head, above the ear", "6 x 5 cm", "CONTUSION", "Boggy swelling")),
                    "Chopda City Police Station", "REFERRED", "Government Medical College, Jalgaon, neurosurgery, with police escort", true, null, null, false, false, null);
            case "BROUGHT_DEAD" -> new Case(at, type, "RELATIVE", relative + " (son)", phone, Gender.MALE, 62, v,
                    "Found not responding on his cot in the morning at " + v + "; was well at night. Known to have high blood pressure.",
                    "No pulse, no breathing, pupils fixed and dilated, no heart sounds on auscultation for 5 minutes. ECG flat. Rigor mortis present in the jaw and neck. No external injury seen.",
                    List.of(), station, "DIED", "Declared brought dead; body handed over to the police for post-mortem at the Rural Hospital, Chopda",
                    false, null, null, false, false, null);
            case "SEXUAL_ASSAULT" -> new Case(at, type, "POLICE", "PSI Meena Chaudhari, " + station, null, Gender.FEMALE, 24, v,
                    "Brought by the police with a written requisition for medical examination.",
                    "Examined by the lady medical officer with consent, in the presence of a female attendant, as per the Ministry of Health protocol. Findings are written on the separate examination form, sealed and handed to the police with the samples.",
                    List.of(), station, "REFERRED", "One Stop Centre, Jalgaon, for counselling and follow-up", false, null, null, false, false, null);
            default -> new Case(at, "ELECTRIC_SHOCK", "RELATIVE", relative + " (brother)", phone, Gender.MALE, 35, v,
                    "Got an electric shock from the starter of the water pump in the field at " + v + ".",
                    "Conscious, oriented. Pulse 84/min, regular. ECG normal.",
                    List.of(new Injury("Right palm", "2 x 1 cm", "BURN", "Entry wound, charred"),
                            new Injury("Left sole", "1 x 1 cm", "BURN", "Exit wound")),
                    station, "DISCHARGED", "Observed for 24 hours with ECG monitoring; dressing advised", false, null, null, false, false, null);
        };
    }

    private UUID patient(Hospital hospital, Case c, String mlcNumber, Instant at, Random r) {
        String uhid = hospital.getCode() + "-" + String.format("%06d", counters.next(hospital.getId(), "UHID"));
        Patient p = new Patient(hospital.getId(), uhid, null);
        if (c.unknown()) {
            p.setFirstName("Unknown");
            p.setLastName("male (" + mlcNumber + ")");
            p.setPhone("0000000000");
            p.setMedicalHistory("Unknown patient registered for " + mlcNumber + ", age about " + c.age()
                    + " years. Identification: black thread on the right wrist, mole on the left cheek.");
        } else {
            List<String> names = c.gender() == Gender.MALE ? MALE : FEMALE;
            p.setFirstName(names.get(r.nextInt(names.size())));
            p.setLastName(SURNAMES.get(r.nextInt(SURNAMES.size())));
            p.setPhone(c.broughtByPhone() != null ? c.broughtByPhone() : "9" + String.format("%09d", r.nextInt(1_000_000_000)));
            p.setCity(c.village());
            p.setAddress(c.village() + ", Tal. Chopda, Dist. Jalgaon");
        }
        p.setGender(c.gender());
        p.setDateOfBirth(IndiaTime.dateOf(at).minusYears(c.age()).minusDays(r.nextInt(300)));
        p.setCreatedAt(at.plusSeconds(120));
        return patients.saveAndFlush(p).getId();
    }

    // ------------------------------------------------------------------ consent forms

    private record Planned(Instant at, UUID patientId, UUID admissionId, UUID surgeryId, String kind, String language,
                           Map<String, String> fields, String state, Instant signedAt, String signer, String relation,
                           String withdrawReason) {
    }

    private void consentForms(UUID h, Random r) {
        if (count("SELECT count(*) FROM patient_consents WHERE hospital_id = ?", h) > 0) return;
        UUID nurse = first(h, "NURSE");
        UUID reception = first(h, "RECEPTIONIST");
        if (nurse == null || reception == null) return;
        Instant now = Instant.now();
        List<Planned> plan = new ArrayList<>();

        // General consent at admission, for everyone admitted in the last weeks.
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.admitted_at, a.provisional_diagnosis, a.reason, a.attendant_name, d.full_name AS doctor,
                       p.first_name || ' ' || p.last_name AS name, p.date_of_birth, p.preferred_language
                FROM admissions a JOIN doctors d ON d.id = a.doctor_id JOIN patients p ON p.id = a.patient_id
                WHERE a.hospital_id = ? AND a.admitted_at > now() - interval '40 days' ORDER BY a.admitted_at
                """, h)) {
            Instant at = ((java.sql.Timestamp) a.get("admitted_at")).toInstant().plusSeconds(600);
            int age = Db.ageOn(((java.sql.Date) a.get("date_of_birth")).toLocalDate(), IndiaTime.dateOf(at));
            String lang = (String) a.get("preferred_language");
            boolean adult = age >= 18;
            String signer = adult ? (String) a.get("name") : a.get("attendant_name") == null ? "Guardian" : (String) a.get("attendant_name");
            String relation = adult ? (lang.equals("mr") ? "स्वतः" : "Self") : (lang.equals("mr") ? "वडील" : "Father");
            Map<String, String> f = fields(signer, relation, (String) (a.get("provisional_diagnosis") != null ? a.get("provisional_diagnosis") : a.get("reason")),
                    null, null, null, null, null, null, (String) a.get("doctor"), at);
            plan.add(new Planned(at, (UUID) a.get("patient_id"), (UUID) a.get("id"), null, "GENERAL", lang, f, "SIGNED",
                    at.plusSeconds(900), signer, adult ? "Self" : "Father", null));
        }

        // The theatre list: consent for the operation and for anaesthesia.
        for (Map<String, Object> s : jdbc.queryForList("""
                SELECT s.id, s.patient_id, s.admission_id, s.status, s.priority, s.planned_procedure, s.pre_op_diagnosis,
                       s.anaesthetist_name, s.anaesthesia_type, s.scheduled_date, s.start_time, s.started_at, s.created_at,
                       d.full_name AS surgeon, p.first_name || ' ' || p.last_name AS name, p.preferred_language, p.date_of_birth,
                       ad.admitted_at
                FROM surgeries s JOIN doctors d ON d.id = s.surgeon_id JOIN patients p ON p.id = s.patient_id
                LEFT JOIN admissions ad ON ad.id = s.admission_id
                WHERE s.hospital_id = ? ORDER BY s.scheduled_date, s.start_time
                """, h)) {
            String status = (String) s.get("status");
            Instant booked = ((java.sql.Timestamp) s.get("created_at")).toInstant();
            Instant start = s.get("started_at") != null ? ((java.sql.Timestamp) s.get("started_at")).toInstant()
                    : LocalDateTime.of(((java.sql.Date) s.get("scheduled_date")).toLocalDate(), ((java.sql.Time) s.get("start_time")).toLocalTime())
                    .atZone(IndiaTime.ZONE).toInstant();
            Instant at = start.minus(Duration.ofMinutes(150 + r.nextInt(60)));
            if (at.isBefore(booked)) at = booked.plusSeconds(300);
            // On the ward: after the general consent at admission.
            if (s.get("admitted_at") != null) {
                Instant admitted = ((java.sql.Timestamp) s.get("admitted_at")).toInstant();
                if (at.isBefore(admitted.plusSeconds(1800))) at = admitted.plusSeconds(1800);
            }
            if (at.isAfter(now)) at = now.minusSeconds(1800);
            String lang = (String) s.get("preferred_language");
            int age = Db.ageOn(((java.sql.Date) s.get("date_of_birth")).toLocalDate(), IndiaTime.dateOf(at));
            String signer = age >= 18 ? (String) s.get("name") : "Guardian";
            boolean mr = lang.equals("mr");
            String anaesthetist = s.get("anaesthetist_name") == null ? "Dr. Kiran Joshi" : (String) s.get("anaesthetist_name");
            String type = (String) s.get("anaesthesia_type");
            String procedure = (String) s.get("planned_procedure");
            String dx = s.get("pre_op_diagnosis") == null ? procedure : (String) s.get("pre_op_diagnosis");
            Map<String, String> surgery = fields(signer, mr ? "स्वतः" : "Self", dx, procedure, (String) s.get("surgeon"), null, null,
                    mr ? "रक्तस्राव, जखमेत जंतुसंसर्ग, पुन्हा शस्त्रक्रियेची गरज" : "Bleeding, wound infection, need for a second operation",
                    mr ? "औषधोपचार चालू ठेवणे; उशिरा शस्त्रक्रिया केल्यास धोका वाढतो" : "Continue medicines only; delay increases the risk",
                    (String) s.get("surgeon"), at);
            Map<String, String> anaesthesia = fields(signer, mr ? "स्वतः" : "Self", dx, procedure, null, anaesthetist,
                    mr ? ConsentTexts.ANAESTHESIA_MR.getOrDefault(type, type) : type.toLowerCase().replace('_', ' '),
                    mr ? "रक्तदाब कमी होणे, डोकेदुखी" : "Fall in blood pressure, headache", null, anaesthetist, at);
            String state;
            String withdraw = null;
            switch (status) {
                case "COMPLETED", "IN_THEATRE" -> state = "SIGNED";
                case "CANCELLED" -> {
                    state = "WITHDRAWN";
                    withdraw = "Operation postponed: patient has a cough and fever. A fresh consent will be taken when it is booked again.";
                }
                default -> state = r.nextInt(3) == 0 ? "PREPARED" : "SIGNED";
            }
            Instant signedAt = at.plusSeconds(1200);
            if (signedAt.isAfter(now)) signedAt = now.minusSeconds(600);
            plan.add(new Planned(at, (UUID) s.get("patient_id"), (UUID) s.get("admission_id"), (UUID) s.get("id"), "SURGERY", lang,
                    surgery, "CANCELLED".equals(status) ? "WITHDRAWN_SIGNED" : state, signedAt, signer, "Self", withdraw));
            if (!"CANCELLED".equals(status)) {
                // Planned cases: the anaesthetist sees the patient later, so some still wait for that form.
                String aState = "SCHEDULED".equals(status) && "SIGNED".equals(state) && r.nextBoolean() ? "PREPARED" : state;
                plan.add(new Planned(at.plusSeconds(1800), (UUID) s.get("patient_id"), (UUID) s.get("admission_id"),
                        (UUID) s.get("id"), "ANAESTHESIA", lang, anaesthesia, aState, signedAt.plusSeconds(1800), signer, "Self", null));
            }
        }

        // A few others on the wards: blood, high-risk, DAMA, refusal.
        List<Map<String, Object>> ward = jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.admitted_at, a.status, a.discharged_at, a.provisional_diagnosis, a.attendant_name,
                       d.full_name AS doctor, p.preferred_language, w.ward_type
                FROM admissions a JOIN doctors d ON d.id = a.doctor_id JOIN patients p ON p.id = a.patient_id
                JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.hospital_id = ? AND a.admitted_at > now() - interval '40 days' ORDER BY a.admitted_at DESC
                """, h);
        int icu = 0;
        int dama = 0;
        int blood = 0;
        for (Map<String, Object> a : ward) {
            String attendant = a.get("attendant_name") == null ? "Attendant" : (String) a.get("attendant_name");
            Instant admitted = ((java.sql.Timestamp) a.get("admitted_at")).toInstant();
            String dx = a.get("provisional_diagnosis") == null ? "As diagnosed" : (String) a.get("provisional_diagnosis");
            String lang = (String) a.get("preferred_language");
            if ("ICU".equals(a.get("ward_type")) && "ADMITTED".equals(a.get("status")) && icu < 2) {
                Instant at = admitted.plusSeconds(1800);
                plan.add(new Planned(at, (UUID) a.get("patient_id"), (UUID) a.get("id"), null, "HIGH_RISK", lang,
                        fields(attendant, "Son", dx, "Intensive care with central line, and ventilator support if needed", null, null, null,
                                "Kidney failure, need for dialysis, cardiac arrest", "Referral to a higher centre in Jalgaon", (String) a.get("doctor"), at),
                        "SIGNED", at.plusSeconds(900), attendant, "Son", null));
                icu++;
            } else if (dx.toLowerCase().contains("femur") && blood == 0) {
                Instant at = admitted.plus(Duration.ofHours(20));
                if (at.isAfter(now)) at = now.minusSeconds(3600);
                plan.add(new Planned(at, (UUID) a.get("patient_id"), (UUID) a.get("id"), null, "BLOOD_TRANSFUSION", lang,
                        fields(attendant, "Son", "Low haemoglobin (8.2 g/dl) before hip surgery", "Two units of packed red cells", null, null, null,
                                "Transfusion reaction, fluid overload", "Iron injections, which work too slowly before surgery", (String) a.get("doctor"), at),
                        "SIGNED", at.plusSeconds(1200), attendant, "Son", null));
                blood++;
            } else if ("DISCHARGED".equals(a.get("status")) && dama == 0 && a.get("discharged_at") != null) {
                Instant at = ((java.sql.Timestamp) a.get("discharged_at")).toInstant().minusSeconds(3600);
                plan.add(new Planned(at, (UUID) a.get("patient_id"), (UUID) a.get("id"), null, "DAMA", lang,
                        fields(attendant, "Husband", dx, null, null, null, null, "Return of symptoms, complications needing urgent care",
                                "Discharge papers and medicines for 5 days given; review in OPD or come back at once if worse",
                                (String) a.get("doctor"), at).with("reason", "Wants to continue treatment near home at Yawal"),
                        "PREPARED_WITHDRAWN", null, attendant, "Husband",
                        "Family agreed to stay after the doctor spoke to them again; the form was not signed."));
                dama++;
            }
        }
        plan.sort(Comparator.comparing(Planned::at));

        Map<String, Map<String, Object>> current = new HashMap<>();
        for (Map<String, Object> t : jdbc.queryForList("SELECT * FROM consent_templates WHERE hospital_id = ? ORDER BY version", h)) {
            current.put(t.get("kind") + ":" + t.get("version"), t);
        }
        int made = 0;
        for (Planned p : plan) {
            Map<String, Object> t = template(current, p.kind(), p.at());
            if (t == null) continue;
            boolean mr = p.language().equals("mr");
            String fy = IndiaTime.financialYear(IndiaTime.dateOf(p.at()));
            String number = "CF/" + fy + "/" + String.format("%05d", counters.next(h, "CONSENT:" + fy));
            String body = consents.render(h, p.patientId(), (String) (mr ? t.get("body_mr") : t.get("body_en")), p.fields(), mr);
            boolean signed = p.state().equals("SIGNED") || p.state().equals("WITHDRAWN_SIGNED");
            boolean withdrawn = p.state().startsWith("WITHDRAWN") || p.state().equals("PREPARED_WITHDRAWN");
            UUID maker = p.kind().equals("GENERAL") ? reception : nurse;
            Instant signedAt = signed ? p.signedAt() : null;
            jdbc.update("""
                    INSERT INTO patient_consents (id, hospital_id, consent_number, patient_id, admission_id, surgery_id, template_id,
                        kind, template_version, language, title, body, fields, status, first_printed_at, print_count, signer_name,
                        signer_relationship, witness_user_id, witness_name, interpreter_name, signed_at, signed_recorded_by,
                        signed_recorded_at, withdrawn_reason, withdrawn_by, withdrawn_at, created_by, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, number, p.patientId(), p.admissionId(), p.surgeryId(), t.get("id"), p.kind(),
                    t.get("version"), p.language(), mr ? t.get("title_mr") : t.get("title_en"), body, toJson(p.fields()),
                    withdrawn ? "WITHDRAWN" : signed ? "SIGNED" : "PREPARED", Db.ts(p.at().plusSeconds(120)), 1,
                    signed ? p.signer() : null, signed ? p.relation() : null, signed ? maker : null,
                    signed ? (maker.equals(nurse) ? "Rekha Patil" : "Rohan Mahajan") : null, null, Db.ts(signedAt),
                    signed ? maker : null, Db.ts(signedAt == null ? null : signedAt.plusSeconds(300)),
                    withdrawn ? p.withdrawReason() : null, withdrawn ? nurse : null,
                    withdrawn ? Db.ts(min(p.at().plus(Duration.ofMinutes(40)), now.minusSeconds(60))) : null, maker, Db.ts(p.at()));
            made++;
        }
        log.info("Demo consent forms: {}", made);
    }

    /** The template version in force at that time. */
    private static Map<String, Object> template(Map<String, Map<String, Object>> all, String kind, Instant at) {
        Map<String, Object> best = null;
        for (int v = 1; v < 20; v++) {
            Map<String, Object> t = all.get(kind + ":" + v);
            if (t == null) break;
            if (best == null || !((java.sql.Timestamp) t.get("created_at")).toInstant().isAfter(at)) best = t;
        }
        return best;
    }

    private static final class Fields extends LinkedHashMap<String, String> {
        Fields with(String key, String value) {
            put(key, value);
            return this;
        }
    }

    private static Fields fields(String guardian, String relation, String diagnosis, String procedure, String surgeon,
                                 String anaesthetist, String anaesthesiaType, String risks, String alternatives,
                                 String doctor, Instant at) {
        Fields f = new Fields();
        put(f, "guardianName", guardian);
        put(f, "guardianRelationship", relation);
        put(f, "diagnosis", diagnosis);
        put(f, "procedure", procedure);
        put(f, "surgeon", surgeon);
        put(f, "anaesthetist", anaesthetist);
        put(f, "anaesthesiaType", anaesthesiaType);
        put(f, "risks", risks);
        put(f, "alternatives", alternatives);
        put(f, "doctorName", doctor);
        put(f, "date", IndiaTime.dateOf(at).format(DMY));
        return f;
    }

    private static void put(Map<String, String> m, String k, String v) {
        if (v != null) m.put(k, v);
    }

    private static Instant min(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    private UUID first(UUID h, String role) {
        return jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = ? ORDER BY created_at",
                UUID.class, h, role).stream().findFirst().orElse(null);
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
