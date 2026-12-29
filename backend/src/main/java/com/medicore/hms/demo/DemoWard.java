package com.medicore.hms.demo;

import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.identity.Role;
import com.medicore.hms.identity.UserAccount;
import com.medicore.hms.identity.UserAccountRepository;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.ward.News2;
import com.medicore.hms.ward.Shifts;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Demo ward nursing (synthetic): vitals with NEWS2 for the current inpatients over their last few days (two of them
 * getting worse), intake and output per shift, diet orders, shift handovers between two nurses, ward tasks, and the
 * doctors' prescription favourites. Each part is added only if missing.
 */
@Component
@Profile("demo")
public class DemoWard {

    private static final Logger log = LoggerFactory.getLogger(DemoWard.class);

    private final JdbcTemplate jdbc;
    private final UserAccountRepository users;

    public DemoWard(JdbcTemplate jdbc, UserAccountRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    private record Patient(UUID id, UUID patientId, String name, int age, String gender, String diagnosis, String department,
                           UUID wardId, String wardName, String bedCode, Instant admittedAt, UUID doctorUser, String kind) {
    }

    @Transactional
    public void seed(Hospital hospital, String passwordHash) {
        UUID h = hospital.getId();
        // A second nurse, so one can hand over to the other.
        users.findByEmailIgnoreCase("nurse2@patilhospital.demo")
                .orElseGet(() -> users.saveAndFlush(new UserAccount(h, "nurse2@patilhospital.demo", passwordHash, "Kavita Sonawane", Role.NURSE)));
        List<UUID> nurses = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND role = 'NURSE' AND active ORDER BY created_at",
                UUID.class, h);
        if (nurses.size() < 2) return;
        Random r = new Random(hospital.getCode().hashCode() * 13L + 5);
        List<Patient> patients = inpatients(h);
        vitals(h, r, patients, nurses);
        fluids(h, r, patients, nurses);
        diets(h, patients);
        handovers(h, r, patients, nurses);
        tasks(h, patients, nurses);
        favourites(h);
    }

    private List<Patient> inpatients(UUID h) {
        List<Patient> out = new ArrayList<>();
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.patient_id, a.admitted_at, COALESCE(a.provisional_diagnosis, a.reason) AS diagnosis, d.user_id AS doctor_user,
                       dep.name AS department, p.first_name || ' ' || p.last_name AS name, p.date_of_birth, p.gender,
                       w.id AS ward_id, w.name AS ward_name, w.ward_type, b.code AS bed_code
                FROM admissions a JOIN doctors d ON d.id = a.doctor_id JOIN departments dep ON dep.id = d.department_id
                JOIN patients p ON p.id = a.patient_id JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY w.sort_order, b.sort_order, b.code
                """, h)) {
            int age = Db.ageOn(((java.sql.Date) a.get("date_of_birth")).toLocalDate(), IndiaTime.today());
            String dx = String.valueOf(a.get("diagnosis")).toLowerCase();
            String dept = (String) a.get("department");
            boolean icu = "ICU".equals(a.get("ward_type"));
            String kind = icu ? "icu" : age < 13 ? "child" : dept.startsWith("Obstetrics") ? "mother"
                    : dx.contains("diabet") ? "diabetes" : dx.contains("hypertens") ? "bp"
                    : dx.contains("gastro") || dx.contains("hyperemesis") ? "gastro"
                    : dx.contains("appendic") || dx.contains("hernia") ? "surgery"
                    : dept.equals("Orthopaedics") ? "ortho"
                    : dx.contains("fever") || dx.contains("dengue") || dx.contains("pneumonia") ? "fever" : "medical";
            out.add(new Patient((UUID) a.get("id"), (UUID) a.get("patient_id"), (String) a.get("name"), age, (String) a.get("gender"),
                    (String) a.get("diagnosis"), dept, (UUID) a.get("ward_id"), (String) a.get("ward_name"), (String) a.get("bed_code"),
                    ((java.sql.Timestamp) a.get("admitted_at")).toInstant(), (UUID) a.get("doctor_user"), kind));
        }
        return out;
    }

    // ------------------------------------------------------------------ vitals

    /** Who is getting worse: an adult with fever (dengue-like warning signs) and an older adult (sepsis-like). */
    private record Roles(UUID worse1, UUID worse2, UUID lowMedium, UUID scale2) {
    }

    private Roles roles(List<Patient> patients) {
        UUID worse1 = null, worse2 = null, lowMedium = null, scale2 = null;
        for (Patient p : patients) {
            if (p.kind().equals("icu") || p.age() < 16 || p.kind().equals("mother")) continue;
            if (worse1 == null && p.kind().equals("fever")) worse1 = p.id();
        }
        for (Patient p : patients) {
            if (p.kind().equals("icu") || p.age() < 16 || p.kind().equals("mother") || p.id().equals(worse1)) continue;
            if (worse2 == null && p.age() >= 50 && !p.kind().equals("ortho")) worse2 = p.id();
            else if (scale2 == null && p.age() >= 55 && p.gender().equals("MALE") && !p.id().equals(worse2)) scale2 = p.id();
            else if (lowMedium == null && p.age() >= 40 && !p.id().equals(worse2) && !p.id().equals(scale2)) lowMedium = p.id();
        }
        if (worse1 == null) {
            for (Patient p : patients) {
                if (!p.kind().equals("icu") && p.age() >= 16 && !p.kind().equals("mother") && !p.id().equals(worse2)) {
                    worse1 = p.id();
                    break;
                }
            }
        }
        return new Roles(worse1, worse2, lowMedium, scale2);
    }

    private void vitals(UUID h, Random r, List<Patient> patients, List<UUID> nurses) {
        if (count("SELECT count(*) FROM ward_vitals WHERE hospital_id = ?", h) > 0) return;
        Instant now = Instant.now();
        Roles roles = roles(patients);
        int n = 0;
        for (Patient p : patients) {
            if (p.kind().equals("icu")) continue;
            int scale = 1;
            if (p.id().equals(roles.scale2())) {
                scale = 2;
                jdbc.update("INSERT INTO ward_spo2_scales (id, hospital_id, admission_id, scale, reason, set_by, set_at) VALUES (?, ?, ?, 2, ?, ?, ?)",
                        UUID.randomUUID(), h, p.id(), "Known COPD, retains CO₂ (earlier ABG pCO₂ 56): target SpO₂ 88–92%",
                        p.doctorUser(), Db.ts(p.admittedAt().plus(Duration.ofHours(2))));
            }
            Instant start = p.admittedAt().plus(Duration.ofMinutes(20));
            Instant floor = now.minus(Duration.ofDays(4));
            if (start.isBefore(floor)) start = floor;
            List<Instant> times = new ArrayList<>();
            times.add(start);
            boolean sick = p.id().equals(roles.worse1()) || p.id().equals(roles.worse2());
            LocalDate d = IndiaTime.dateOf(start);
            int[] hours = sick ? new int[]{2, 6, 10, 14, 18, 22} : new int[]{6, 10, 14, 18, 22};
            // A third of the stable patients missed the last round: they show as overdue.
            boolean missLast = !sick && r.nextInt(3) == 0;
            while (!d.isAfter(IndiaTime.today())) {
                for (int hr : hours) {
                    Instant t = d.atTime(LocalTime.of(hr, 0)).atZone(IndiaTime.ZONE).toInstant().plus(Duration.ofMinutes(r.nextInt(25) - 5));
                    if (t.isAfter(start.plus(Duration.ofMinutes(90))) && t.isBefore(now.minus(Duration.ofMinutes(15)))) times.add(t);
                }
                d = d.plusDays(1);
            }
            if (missLast && times.size() > 2) times.remove(times.size() - 1);
            if (sick) {
                // Watched hourly since the score went up: sets every hour for the last five hours, the last 35 minutes ago.
                Instant from = now.minus(Duration.ofHours(5));
                Instant first = times.get(0);
                times.removeIf(t -> t.isAfter(from) && !t.equals(first));
                for (int k = 4; k >= 0; k--) {
                    Instant t = now.minus(Duration.ofMinutes(35 + 60L * k + r.nextInt(8)));
                    if (t.isAfter(first.plus(Duration.ofMinutes(30)))) times.add(t);
                }
            }
            for (int i = 0; i < times.size(); i++) {
                Instant t = times.get(i);
                double progress = times.size() == 1 ? 1 : (double) i / (times.size() - 1);
                double hoursToNow = Duration.between(t, now).toMinutes() / 60.0;
                Obs o = observe(p, r, progress, hoursToNow, roles, i == times.size() - 1);
                UUID nurse = nurses.get((i + p.bedCode().length()) % nurses.size());
                insertVitals(h, p.id(), t, o, scale, i % 9 == 4 && !sick ? p.doctorUser() : nurse);
                n++;
            }
            // Sugar checks between rounds for the diabetics.
            if (p.kind().equals("diabetes")) {
                for (Instant t = start.plus(Duration.ofHours(3)); t.isBefore(now.minus(Duration.ofHours(1))); t = t.plus(Duration.ofHours(6))) {
                    double progress = (double) Duration.between(start, t).toMinutes() / Math.max(1, Duration.between(start, now).toMinutes());
                    Obs o = new Obs();
                    o.sugar = (int) Math.round(310 - 150 * progress + r.nextInt(40) - 20);
                    o.note = "Pre-meal sugar (glucometer)";
                    insertVitals(h, p.id(), t, o, scale, nurses.get(0));
                    n++;
                }
            }
        }
        // One correction, to show how amendments look: the pulse was written the wrong way round.
        List<Map<String, Object>> one = jdbc.queryForList("""
                SELECT v.id, v.pulse, v.recorded_by FROM ward_vitals v WHERE v.hospital_id = ? AND v.pulse BETWEEN 80 AND 89
                ORDER BY v.taken_at DESC LIMIT 1 OFFSET 7
                """, h);
        if (!one.isEmpty()) {
            Map<String, Object> v = one.get(0);
            int pulse = (Integer) v.get("pulse");
            int wrong = (pulse % 10) * 10 + pulse / 10;
            String name = jdbc.queryForObject("SELECT full_name FROM user_accounts WHERE id = ?", String.class, v.get("recorded_by"));
            jdbc.update("""
                    INSERT INTO clinical_amendments (id, hospital_id, entity_type, entity_id, amended_by, amended_by_name, reason,
                        previous_version, created_at)
                    VALUES (?, ?, 'WARD_VITALS', ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, v.get("id"), v.get("recorded_by"), name,
                    "Pulse typed with the digits swapped (" + wrong + " for " + pulse + ")", "{\"pulse\":\"" + wrong + "\"}", Db.ts(now.minus(Duration.ofHours(5))));
            jdbc.update("UPDATE ward_vitals SET amendment_count = 1 WHERE id = ?", v.get("id"));
        }
        log.info("Demo ward: {} vitals entries", n);
    }

    private static final class Obs {
        BigDecimal temp;
        Integer pulse, sbp, dbp, rr, spo2, pain, sugar;
        Boolean oxygen;
        BigDecimal lpm;
        String avpu, note;
        BigDecimal weight;
    }

    /** Believable observations by the kind of illness: unwell on admission, settling over the stay, except the two getting worse. */
    private Obs observe(Patient p, Random r, double progress, double hoursToNow, Roles roles, boolean last) {
        Obs o = new Obs();
        double settle = 1 - progress;
        double temp = 36.7 + r.nextGaussian() * 0.25;
        double pulse = 80 + r.nextGaussian() * 6;
        double sbp = 122 + r.nextGaussian() * 8;
        double rr = 17 + r.nextInt(3);
        int spo2 = 97 + r.nextInt(3);
        int pain = r.nextInt(3);
        switch (p.kind()) {
            case "fever" -> {
                temp = 37.0 + settle * 1.7 + (r.nextInt(4) == 0 ? 0.6 : 0) + r.nextGaussian() * 0.2;
                pulse = 84 + settle * 18 + r.nextGaussian() * 5;
            }
            case "gastro" -> {
                pulse = 82 + settle * 20 + r.nextGaussian() * 5;
                sbp = 112 + progress * 10 + r.nextGaussian() * 6;
                temp = 37.0 + settle * 0.8 + r.nextGaussian() * 0.2;
            }
            case "bp" -> sbp = 168 - progress * 30 + r.nextGaussian() * 6;
            case "surgery", "ortho" -> {
                pain = (int) Math.round(Math.max(1, 6 * settle + r.nextInt(2)));
                pulse = 84 + settle * 8 + r.nextGaussian() * 5;
            }
            case "child" -> {
                // Normal ranges fall with age: an infant breathes and beats much faster than a ten-year-old.
                double basePulse = p.age() < 2 ? 125 : p.age() < 6 ? 105 : 88;
                double baseRr = p.age() < 2 ? 36 : p.age() < 6 ? 26 : 20;
                pulse = basePulse + settle * 15 + r.nextGaussian() * 5;
                rr = baseRr + settle * (p.age() < 6 ? 10 : 5) + r.nextInt(3);
                sbp = (p.age() < 6 ? 94 : 104) + r.nextGaussian() * 5;
                temp = 37.1 + settle * 1.4 + r.nextGaussian() * 0.2;
                spo2 = 95 + r.nextInt(4);
            }
            case "mother" -> {
                pulse = 84 + r.nextGaussian() * 5;
                sbp = 116 + r.nextGaussian() * 7;
                pain = 2 + r.nextInt(3);
            }
            default -> {
            }
        }
        o.oxygen = false;
        o.avpu = "ALERT";
        if (p.id().equals(roles.worse1()) && hoursToNow < 20) {
            // Dengue with warning signs: pulse climbing, pressure falling, breathing faster.
            double w = 1 - hoursToNow / 20;
            temp = 38.0 + r.nextGaussian() * 0.15;
            pulse = 92 + w * 22 + r.nextGaussian() * 2;
            sbp = 116 - w * 13;
            rr = 18 + w * 4;
            spo2 = 96;
        }
        if (p.id().equals(roles.worse2()) && hoursToNow < 16) {
            // An older patient becoming septic: fever, fast breathing, needing oxygen.
            double w = 1 - hoursToNow / 16;
            temp = 37.6 + w * 0.8;
            pulse = 90 + w * 16;
            sbp = 126 - w * 14;
            rr = 19 + w * 5;
            spo2 = w > 0.5 ? 94 : 95 - (int) Math.round(w * 2);
            if (w > 0.5) {
                o.oxygen = true;
                o.lpm = new BigDecimal("4.0");
            }
            if (last) o.note = "Dr. informed. Blood culture sent. Relatives informed about possible ICU shift.";
        }
        if (p.id().equals(roles.scale2())) {
            spo2 = 89 + r.nextInt(4);
            o.oxygen = true;
            o.lpm = new BigDecimal(r.nextBoolean() ? "1.0" : "2.0");
            rr = 19 + r.nextInt(3);
        }
        if (p.id().equals(roles.lowMedium()) && last) {
            spo2 = 91;
            o.note = "SpO₂ 91% on room air after walking to the toilet. Doctor told.";
        }
        o.temp = BigDecimal.valueOf(temp).setScale(1, RoundingMode.HALF_UP);
        o.pulse = (int) Math.round(pulse);
        o.sbp = (int) Math.round(sbp);
        o.dbp = (int) Math.round(o.sbp * 0.62 + r.nextInt(6));
        o.rr = (int) Math.round(rr);
        o.spo2 = spo2;
        o.pain = pain;
        if (p.kind().equals("diabetes") && r.nextInt(2) == 0) o.sugar = (int) Math.round(280 - 120 * progress + r.nextInt(30));
        if (progress == 0) o.weight = BigDecimal.valueOf(p.age() < 13 ? 8 + p.age() * 2.5 : p.gender().equals("MALE") ? 58 + r.nextInt(22) : 48 + r.nextInt(20))
                .setScale(1, RoundingMode.HALF_UP);
        return o;
    }

    private void insertVitals(UUID h, UUID admissionId, Instant at, Obs o, int scale, UUID by) {
        News2.Result n = News2.score(new News2.Input(o.rr, o.spo2, o.spo2 == null ? null : o.oxygen, o.sbp, o.pulse, o.avpu, o.temp, scale));
        jdbc.update("""
                INSERT INTO ward_vitals (id, hospital_id, admission_id, taken_at, temperature_c, pulse, bp_systolic, bp_diastolic,
                    resp_rate, spo2, on_oxygen, oxygen_lpm, consciousness, pain_score, blood_sugar, weight_kg, note, spo2_scale,
                    news2_score, news2_complete, news2_risk, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, Db.ts(at), o.temp, o.pulse, o.sbp, o.dbp, o.rr, o.spo2,
                o.spo2 == null ? null : o.oxygen, o.lpm, o.avpu, o.pain, o.sugar, o.weight, o.note, scale, n.score(), n.complete(),
                n.risk() == null ? null : n.risk().name(), by, Db.ts(at.plus(Duration.ofMinutes(4))));
    }

    // ------------------------------------------------------------------ intake and output

    private void fluids(UUID h, Random r, List<Patient> patients, List<UUID> nurses) {
        if (count("SELECT count(*) FROM ward_fluid_shifts WHERE hospital_id = ?", h) > 0) return;
        Instant now = Instant.now();
        Shifts shifts = Shifts.DEFAULT;
        int n = 0;
        for (Patient p : patients) {
            if (p.kind().equals("icu")) continue;
            boolean onIv = List.of("fever", "gastro", "surgery", "diabetes").contains(p.kind());
            if (!onIv && !p.kind().equals("mother") && r.nextInt(3) != 0) continue;
            Shifts.Slot slot = shifts.at(p.admittedAt());
            Shifts.Slot current = shifts.at(now);
            while (!slot.equals(current)) {
                if (slot.end().isAfter(now.minus(Duration.ofDays(4)))) {
                    double hours = Duration.between(slot.start(), slot.end()).toMinutes() / 60.0;
                    double stay = Duration.between(p.admittedAt(), slot.start()).toHours() / 24.0;
                    boolean early = stay < 1;
                    int oral = (int) Math.round(hours * (early && p.kind().equals("gastro") ? 25 : 70) + r.nextInt(100)) / 10 * 10;
                    Integer iv = onIv && stay < 2.5 ? (int) Math.round(hours * (early ? 110 : 75)) / 50 * 50 : null;
                    int urine = (int) Math.round(hours * (55 + r.nextInt(25))) / 10 * 10;
                    Integer vomit = p.kind().equals("gastro") && early ? 100 + r.nextInt(3) * 50 : null;
                    Integer drain = p.kind().equals("surgery") && stay < 2 ? 20 + r.nextInt(6) * 10 : null;
                    jdbc.update("""
                            INSERT INTO ward_fluid_shifts (id, hospital_id, admission_id, shift_date, shift, oral_ml, iv_ml, other_in_ml,
                                urine_ml, drain_ml, vomit_ml, other_out_ml, note, recorded_by, created_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, NULL, ?, ?, ?)
                            """, UUID.randomUUID(), h, p.id(), slot.date(), slot.shift(), oral, iv, urine, drain, vomit,
                            vomit != null ? "Vomited twice" : null, nurses.get(slot.shift().equals("NIGHT") ? 1 : 0),
                            Db.ts(slot.end().minus(Duration.ofMinutes(15))));
                    n++;
                }
                slot = shifts.next(slot);
            }
        }
        log.info("Demo ward: {} intake and output shifts", n);
    }

    // ------------------------------------------------------------------ diet

    private void diets(UUID h, List<Patient> patients) {
        if (count("SELECT count(*) FROM diet_orders WHERE hospital_id = ?", h) > 0) return;
        Instant now = Instant.now();
        LocalDate today = IndiaTime.today();
        int n = 0;
        for (Patient p : patients) {
            Instant at = p.admittedAt().plus(Duration.ofMinutes(50));
            boolean surgeryTomorrow = count("""
                    SELECT count(*) FROM surgeries WHERE admission_id = ? AND status = 'SCHEDULED' AND scheduled_date BETWEEN ? AND ?
                    """, p.id(), today, today.plusDays(1)) > 0;
            String dx = p.diagnosis().toLowerCase();
            switch (p.kind()) {
                case "diabetes" -> n += diet(h, p, "DIABETIC", null, null, "1800 kcal. No sugar in tea. Bhakri instead of rice at night.", at);
                case "bp" -> n += diet(h, p, "LOW_SALT", null, null, "No papad, pickle or extra salt on the plate.", at);
                case "gastro" -> {
                    n += diet(h, p, "LIQUID", null, null, "ORS, rice water (pej), coconut water, buttermilk.", at);
                    if (Duration.between(p.admittedAt(), now).toHours() > 24) {
                        n += diet(h, p, "SOFT", null, null, "Khichdi, curd rice, banana. No spicy food.", p.admittedAt().plus(Duration.ofHours(26)));
                    }
                }
                case "surgery" -> {
                    n += diet(h, p, "NIL_BY_MOUTH", null, at, "For surgery.", at);
                    if (Duration.between(p.admittedAt(), now).toHours() > 18) {
                        n += diet(h, p, "CLEAR_LIQUID", null, null, "Sips of water, then clear soup and coconut water.", p.admittedAt().plus(Duration.ofHours(14)));
                    }
                    if (Duration.between(p.admittedAt(), now).toHours() > 36) {
                        n += diet(h, p, "SOFT", null, null, null, p.admittedAt().plus(Duration.ofHours(34)));
                    }
                }
                case "ortho" -> n += diet(h, p, "HIGH_PROTEIN", null, null, "Extra egg or paneer, milk twice a day.", at);
                case "mother" -> n += diet(h, p, dx.contains("hyperemesis") ? "LIQUID" : "HIGH_PROTEIN", null, null,
                        dx.contains("hyperemesis") ? "Small sips often; dry toast when vomiting settles." : "Extra milk, dal and dry-fruit laddoo.", at);
                case "child" -> {
                    if (p.age() < 2) n += diet(h, p, "OTHER", "Breastfeeding on demand", null, "Mother stays with the baby.", at);
                    else n += diet(h, p, "SOFT", null, null, "Child's portion. Mother feeds.", at);
                }
                case "fever" -> n += diet(h, p, "NORMAL", null, null, dx.contains("dengue") ? "Plenty of oral fluids: coconut water, juice, ORS." : "Plenty of oral fluids.", at);
                case "icu" -> n += diet(h, p, dx.contains("pneumonia") ? "LIQUID" : "NIL_BY_MOUTH", null,
                        dx.contains("pneumonia") ? null : at, dx.contains("pneumonia") ? "Ryle's tube feeds 150 ml every 2 hours." : "On ventilator.", at);
                default -> n += diet(h, p, "NORMAL", null, null, null, at);
            }
            if (surgeryTomorrow && !p.kind().equals("surgery")) {
                Instant midnight = IndiaTime.startOf(today.plusDays(1));
                if (midnight.isAfter(now)) n += diet(h, p, "NIL_BY_MOUTH", null, midnight, "Nil by mouth from midnight for surgery tomorrow.",
                        now.minus(Duration.ofHours(2)));
            }
        }
        log.info("Demo ward: {} diet orders", n);
    }

    private int diet(UUID h, Patient p, String diet, String other, Instant nbm, String notes, Instant at) {
        Instant now = Instant.now();
        if (at.isAfter(now)) at = now.minus(Duration.ofMinutes(5));
        jdbc.update("""
                INSERT INTO diet_orders (id, hospital_id, admission_id, diet, nbm_from, other_diet, notes, ordered_by, ordered_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, p.id(), diet, Db.ts(nbm), other, notes, p.doctorUser(), Db.ts(at));
        return 1;
    }

    // ------------------------------------------------------------------ handovers

    private void handovers(UUID h, Random r, List<Patient> patients, List<UUID> nurses) {
        if (count("SELECT count(*) FROM ward_handovers WHERE hospital_id = ?", h) > 0) return;
        Shifts shifts = Shifts.DEFAULT;
        Instant now = Instant.now();
        Shifts.Slot current = shifts.at(now);
        List<Shifts.Slot> past = new ArrayList<>();
        Shifts.Slot s = shifts.previous(current);
        for (int i = 0; i < 4; i++) {
            past.add(0, s);
            s = shifts.previous(s);
        }
        Roles roles = roles(patients);
        int n = 0;
        for (int k = 0; k < past.size(); k++) {
            Shifts.Slot slot = past.get(k);
            boolean latest = k == past.size() - 1;
            UUID writer = nurses.get(k % 2);
            UUID receiver = nurses.get((k + 1) % 2);
            for (Patient p : patients) {
                if (p.admittedAt().isAfter(slot.end().minus(Duration.ofMinutes(60)))) continue;
                Map<String, String> sbar = sbar(p, roles, latest, r, slot.end());
                Instant written = slot.end().minus(Duration.ofMinutes(10 + r.nextInt(15)));
                // The newest shift's notes on the male general ward are still waiting for the incoming nurse.
                boolean received = !(latest && p.wardName().contains("male") && !p.wardName().contains("female"));
                jdbc.update("""
                        INSERT INTO ward_handovers (id, hospital_id, admission_id, ward_id, bed_code, shift_date, shift, situation, background,
                            assessment, recommendation, written_by, written_at, received_by, received_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, p.id(), p.wardId(), p.bedCode(), slot.date(), slot.shift(), sbar.get("s"), sbar.get("b"),
                        sbar.get("a"), sbar.get("r"), writer, Db.ts(written), received ? receiver : null,
                        received ? Db.ts(slot.end().plus(Duration.ofMinutes(5 + r.nextInt(15)))) : null);
                n++;
            }
        }
        log.info("Demo ward: {} handover notes", n);
    }

    private Map<String, String> sbar(Patient p, Roles roles, boolean latest, Random r, Instant at) {
        long day = Math.max(1, Duration.between(p.admittedAt(), at).toDays() + 1);
        String dx = p.diagnosis();
        Map<String, String> m = new LinkedHashMap<>();
        String bg = "Day " + day + ", " + dx + ". Under " + doctorOf(p) + ".";
        m.put("b", bg);
        if (p.id().equals(roles.worse1()) && latest) {
            m.put("s", "Pulse rising (110s) and BP narrowing since evening. Still febrile 38 °C. Complains of abdominal pain.");
            m.put("a", "Dengue warning signs. NEWS2 5. Urine output falling this shift.");
            m.put("r", "Hourly vitals. Repeat CBC with platelets sent. Watch for bleeding and cold hands. Call duty doctor if BP below 100.");
            return m;
        }
        if (p.id().equals(roles.worse2()) && latest) {
            m.put("s", "Fever 38.4 °C, breathing faster, SpO₂ down to 94% on 4 litres oxygen. Slightly drowsy at times.");
            m.put("a", "Getting worse. NEWS2 high. Blood culture sent before the antibiotic.");
            m.put("r", "Half-hourly observations. Doctor to review for ICU shift. Keep relatives informed.");
            return m;
        }
        switch (p.kind()) {
            case "fever" -> {
                m.put("s", r.nextBoolean() ? "Afebrile since morning, taking orally well." : "One fever spike 38.6 °C, Paracetamol given, settled.");
                m.put("a", "Stable. Vitals within limits apart from the fever.");
                m.put("r", "4-hourly temperature. Encourage oral fluids. CBC report to be shown to the doctor.");
            }
            case "gastro" -> {
                m.put("s", "No vomiting this shift. Two loose stools. Taking ORS.");
                m.put("a", "Better hydrated. Passing urine well.");
                m.put("r", "Continue IV fluids as charted. Count stools. Soft diet if no vomiting.");
            }
            case "diabetes" -> {
                m.put("s", "Sugar 210 before lunch, insulin given as per chart.");
                m.put("a", "Sugars coming down. No hypoglycaemia.");
                m.put("r", "Pre-meal sugar checks. Diabetic diet only, no sweets from home.");
            }
            case "bp" -> {
                m.put("s", "BP 146/90, headache settled.");
                m.put("a", "BP improving on oral medicines.");
                m.put("r", "BP every 4 hours. Low salt diet. Report BP above 170.");
            }
            case "surgery" -> {
                m.put("s", "Post-operative, wound dressing dry. Pain 3 out of 10.");
                m.put("a", "Stable. Passed urine after the operation. Bowel sounds present.");
                m.put("r", "Encourage walking. Diet as ordered. Watch the dressing for soakage.");
            }
            case "ortho" -> {
                m.put("s", "Pain controlled, limb elevated. Toes warm with good movement.");
                m.put("a", "Stable. No numbness.");
                m.put("r", "Check toes every 4 hours. Physiotherapy in the morning. Pain relief as charted.");
            }
            case "mother" -> {
                m.put("s", "Mother stable, breastfeeding well. Uterus well contracted, bleeding normal.");
                m.put("a", "Stable.");
                m.put("r", "Check bleeding and BP every 4 hours. Iron and calcium after food.");
            }
            case "child" -> {
                m.put("s", "Child playful, feeding well. Mother with the child.");
                m.put("a", "Breathing comfortable.");
                m.put("r", "Temperature every 4 hours. Nebulisation as charted.");
            }
            case "icu" -> {
                m.put("s", "On ICU chart. Hourly observations recorded.");
                m.put("a", "Critical but stable this shift.");
                m.put("r", "Continue as per ICU orders.");
            }
            default -> {
                m.put("s", "Comfortable, no new complaints.");
                m.put("a", "Stable.");
                m.put("r", "Routine 4-hourly observations.");
            }
        }
        return m;
    }

    private String doctorOf(Patient p) {
        List<String> n = jdbc.queryForList("SELECT full_name FROM user_accounts WHERE id = ?", String.class, p.doctorUser());
        return n.isEmpty() ? "the treating doctor" : n.get(0);
    }

    // ------------------------------------------------------------------ tasks

    private void tasks(UUID h, List<Patient> patients, List<UUID> nurses) {
        if (count("SELECT count(*) FROM ward_tasks WHERE hospital_id = ?", h) > 0) return;
        Instant now = Instant.now();
        int i = 0;
        for (Patient p : patients) {
            if (p.kind().equals("icu")) continue;
            String task = switch (p.kind()) {
                case "diabetes" -> "Sugar check at 10 pm";
                case "fever" -> "CBC sample at 6 am";
                case "surgery" -> "Remove urinary catheter in the morning";
                case "ortho" -> "Physiotherapist visit at 11 am";
                case "mother" -> "Baby's BCG and OPV before discharge";
                default -> null;
            };
            if (task == null || i > 9) continue;
            boolean done = i % 4 == 3;
            Instant created = now.minus(Duration.ofHours(3 + i));
            jdbc.update("""
                    INSERT INTO ward_tasks (id, hospital_id, admission_id, description, due_at, created_by, created_at, done_by, done_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, p.id(), task, Db.ts(dueOf(task, now)), nurses.get(i % 2),
                    Db.ts(created), done ? nurses.get((i + 1) % 2) : null, done ? Db.ts(now.minus(Duration.ofMinutes(40))) : null);
            i++;
        }
    }

    /** The time written in the task ("at 10 pm", "at 6 am", "in the morning"): its next occurrence, or none. */
    private static Instant dueOf(String task, Instant now) {
        LocalTime t = task.contains("10 pm") ? LocalTime.of(22, 0) : task.contains("6 am") ? LocalTime.of(6, 0)
                : task.contains("11 am") ? LocalTime.of(11, 0) : task.contains("morning") ? LocalTime.of(9, 0) : null;
        if (t == null) return null;
        Instant at = IndiaTime.today().atTime(t).atZone(IndiaTime.ZONE).toInstant();
        return at.isBefore(now) ? at.plus(Duration.ofDays(1)) : at;
    }

    // ------------------------------------------------------------------ prescription favourites

    private record Item(String medicine, String strength, String dose, String frequency, String duration, String instructions) {
    }

    private void favourites(UUID h) {
        if (count("SELECT count(*) FROM rx_favourites WHERE hospital_id = ?", h) > 0) return;
        UUID sharad = userId(h, "doctor@patilhospital.demo");
        UUID chandrakant = userId(h, "dr.chandrakant@patilhospital.demo");
        UUID sharvari = userId(h, "dr.sharvari@patilhospital.demo");
        if (sharad == null) return;
        favourite(h, sharad, "Viral fever", "viral fever, pyrexia, fever with body ache", true,
                "Plenty of oral fluids, about 3 litres a day. Sponge with lukewarm water if fever is above 101 °F. Rest at home. "
                        + "Come back if fever lasts more than 3 days, or with a rash, bleeding, vomiting or severe weakness.",
                List.of(new Item("Paracetamol", "650 mg", "1 tablet", "1-1-1", "3 days", "After food, for fever or body ache"),
                        new Item("Cetirizine", "10 mg", "1 tablet", "0-0-1", "3 days", "At night")), List.of("CBC"));
        favourite(h, sharad, "Acute gastroenteritis", "acute gastroenteritis, AGE, loose motions, diarrhoea, vomiting", true,
                "ORS after every loose motion. Light home food: rice, dal, curd, banana. Boiled water only. No outside food. "
                        + "Come back at once if vomiting does not stop, very little urine is passed, or there is blood in the stool.",
                List.of(new Item("Oral rehydration salts", "21 g", "1 sachet in 1 litre water", "SOS", "3 days", "Sip after every loose motion"),
                        new Item("Ondansetron", "4 mg", "1 tablet", "1-0-1", "2 days", "Before food, for vomiting"),
                        new Item("Probiotic", null, "1 capsule", "1-0-1", "5 days", "After food"),
                        new Item("Pantoprazole", "40 mg", "1 tablet", "1-0-0", "5 days", "Before breakfast")), List.of());
        favourite(h, sharad, "Hypertension follow-up", "hypertension, HTN, high blood pressure", false,
                "Low salt diet: no extra salt, papad or pickle. Walk 30 minutes a day. Do not stop the tablets on your own. "
                        + "Check BP every 2 weeks and bring the readings.",
                List.of(new Item("Amlodipine", "5 mg", "1 tablet", "1-0-0", "30 days", "Every morning"),
                        new Item("Telmisartan", "40 mg", "1 tablet", "1-0-0", "30 days", "Every morning")), List.of("KFT", "LIPID"));
        favourite(h, sharad, "Type 2 diabetes follow-up", "type 2 diabetes mellitus, T2DM, DM, diabetes, high sugar", false,
                "Diabetic diet: no sugar, sweets or sweet tea; less rice; more vegetables, dal and jowar or bajra bhakri. "
                        + "Walk 30 minutes a day. Look at your feet every day. If you sweat or shake, take sugar at once.",
                List.of(new Item("Metformin", "500 mg", "1 tablet", "1-0-1", "30 days", "After food"),
                        new Item("Glimepiride", "1 mg", "1 tablet", "1-0-0", "30 days", "15 minutes before breakfast")),
                List.of("FBS", "PPBS", "HBA1C"));
        favourite(h, sharad, "Urinary tract infection", "urinary tract infection, UTI, burning micturition, cystitis", false,
                "Drink 3 litres of water a day. Do not hold urine. Finish the full course of tablets. "
                        + "Come back if there is fever with chills or pain in the back.",
                List.of(new Item("Nitrofurantoin", "100 mg", "1 capsule", "1-0-1", "5 days", "After food"),
                        new Item("Paracetamol", "650 mg", "1 tablet", "SOS", "3 days", "For pain or fever, up to 3 a day")), List.of("URINE"));
        favourite(h, sharad, "Upper respiratory tract infection", "upper respiratory tract infection, URTI, common cold, sore throat, pharyngitis, cough", true,
                "Warm salt-water gargles 3 times a day. Steam inhalation twice a day. Warm fluids. Antibiotics are not needed for a cold. "
                        + "Come back if fever lasts more than 3 days or there is breathlessness.",
                List.of(new Item("Paracetamol", "650 mg", "1 tablet", "1-1-1", "3 days", "After food, for fever or body ache"),
                        new Item("Levocetirizine", "5 mg", "1 tablet", "0-0-1", "5 days", "At night; may cause sleepiness"),
                        new Item("Xylometazoline nasal drops", "0.1%", "2 drops in each nostril", "1-0-1", "3 days", "Not for more than 5 days")),
                List.of());
        if (chandrakant != null) {
            favourite(h, chandrakant, "URTI with dry cough", "URTI, common cold, dry cough, throat irritation", true,
                    "Warm water gargles and steam inhalation. Avoid cold drinks. Come back if breathless or fever beyond 3 days.",
                    List.of(new Item("Paracetamol", "500 mg", "1 tablet", "1-1-1", "3 days", "After food"),
                            new Item("Dextromethorphan", "10 mg/5 ml", "10 ml", "1-1-1", "5 days", "For dry cough"),
                            new Item("Cetirizine", "10 mg", "1 tablet", "0-0-1", "5 days", "At night")), List.of());
            favourite(h, chandrakant, "Viral fever (casualty)", "viral fever, fever, body ache", false,
                    "Oral fluids, rest. Review in the OPD after 2 days if fever persists.",
                    List.of(new Item("Paracetamol", "650 mg", "1 tablet", "1-1-1", "3 days", "After food")), List.of("CBC", "MP"));
        }
        if (sharvari != null) {
            favourite(h, sharvari, "UTI (cefixime)", "UTI, urinary tract infection, burning micturition", false,
                    "Plenty of water. Finish the course. Urine routine report to be shown at follow-up.",
                    List.of(new Item("Cefixime", "200 mg", "1 tablet", "1-0-1", "5 days", "After food")), List.of("URINE"));
        }
        log.info("Demo ward: prescription favourites added");
    }

    private void favourite(UUID h, UUID owner, String name, String diagnosis, boolean shared, String advice, List<Item> items,
                           List<String> tests) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO rx_favourites (id, hospital_id, owner_user_id, name, diagnosis, advice, shared, use_count)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, owner, name, diagnosis, advice, shared, Math.abs(name.hashCode()) % 30);
        int order = 0;
        for (Item i : items) {
            List<Map<String, Object>> m = i.strength() == null
                    ? jdbc.queryForList("SELECT id, name, form, strength FROM medicines WHERE hospital_id = ? AND name = ? AND active", h, i.medicine())
                    : jdbc.queryForList("SELECT id, name, form, strength FROM medicines WHERE hospital_id = ? AND name = ? AND strength = ? AND active",
                    h, i.medicine(), i.strength());
            if (m.isEmpty()) {
                log.warn("Demo favourite {}: medicine {} {} is not in the catalogue, left out", name, i.medicine(), i.strength());
                continue;
            }
            // The name as the consultation's medicine search shows it, e.g. "Paracetamol 650 mg Tablet".
            Object strength = m.get(0).get("strength");
            String form = String.valueOf(m.get(0).get("form"));
            String display = m.get(0).get("name") + (strength == null || String.valueOf(strength).isBlank() ? "" : " " + strength)
                    + " " + form.charAt(0) + form.substring(1).toLowerCase();
            jdbc.update("""
                    INSERT INTO rx_favourite_items (id, hospital_id, favourite_id, medicine_id, medicine_name, dose, frequency, duration,
                        instructions, sort_order) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, m.get(0).get("id"), display, i.dose(), i.frequency(), i.duration(), i.instructions(), order++);
        }
        order = 0;
        for (String code : tests) {
            List<UUID> t = jdbc.queryForList("SELECT id FROM lab_tests WHERE hospital_id = ? AND code = ?", UUID.class, h, code);
            if (!t.isEmpty()) {
                jdbc.update("INSERT INTO rx_favourite_tests (hospital_id, favourite_id, lab_test_id, sort_order) VALUES (?, ?, ?, ?)",
                        h, id, t.get(0), order++);
            }
        }
    }

    private UUID userId(UUID h, String email) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND lower(email) = ?", UUID.class, h, email);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
