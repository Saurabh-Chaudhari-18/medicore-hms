package com.medicore.hms.demo;

import com.medicore.hms.cashdesk.CashDeskService;
import com.medicore.hms.cashdesk.CashDeskService.Entry;
import com.medicore.hms.claims.ClaimService;
import com.medicore.hms.claims.ClaimService.ActionRequest;
import com.medicore.hms.claims.PayerService;
import com.medicore.hms.claims.PayerService.PayerRequest;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.ipd.IpdService;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Demo data for the money side: a sample GSTIN, sample HSN codes and GST rates on the medicines, a sample
 * package list, scheme and insurance claims at every stage, and closed cash days for the last week.
 * Every figure here is synthetic. Package amounts and tax rates are samples, not official rates.
 * Each part is added only if missing.
 */
@Component
public class DemoMoney {

    private static final Logger log = LoggerFactory.getLogger(DemoMoney.class);

    /** scheme | code | name | speciality | amount. Sample rates for the demo only. */
    private static final List<String> PACKAGES = List.of(
            "M01|Acute febrile illness (dengue, malaria), medical management|General Medicine|15000",
            "M02|Acute gastroenteritis with severe dehydration|General Medicine|10000",
            "M03|Pneumonia, medical management in the ward|General Medicine|18000",
            "M04|Pneumonia with respiratory failure, ICU care|General Medicine|45000",
            "M05|Snake bite with envenomation, medical management|Casualty & Emergency|30000",
            "M06|Organophosphorus poisoning, ICU care|Casualty & Emergency|35000",
            "P01|Severe pneumonia in a child, PICU care|Paediatrics|30000",
            "P02|Bronchiolitis in an infant|Paediatrics|12000",
            "O01|Normal vaginal delivery|Obstetrics & Gynaecology|9000",
            "O02|Caesarean section (LSCS)|Obstetrics & Gynaecology|20000",
            "S01|Appendicectomy|General Surgery|20000",
            "S02|Inguinal hernia repair with mesh|General Surgery|22000",
            "R01|Fracture neck of femur, hemiarthroplasty|Orthopaedics|50000",
            "R02|Fracture both bones of leg, internal fixation|Orthopaedics|35000");

    private static final List<String> TPA_PACKAGES = List.of(
            "INSURANCE|TPA-01|Normal delivery package (2 days, semi-special room)|Obstetrics & Gynaecology|30000",
            "INSURANCE|TPA-02|Caesarean section package (4 days, special room)|Obstetrics & Gynaecology|60000",
            "INSURANCE|TPA-03|Appendicectomy package (3 days, semi-special room)|General Surgery|45000",
            "CORPORATE|COR-01|Inguinal hernia repair package (3 days)|General Surgery|40000");

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final IpdService ipd;
    private final PayerService payers;
    private final ClaimService claims;
    private final CashDeskService cashDesk;

    public DemoMoney(JdbcTemplate jdbc, CounterService counters, IpdService ipd, PayerService payers, ClaimService claims,
                     CashDeskService cashDesk) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.ipd = ipd;
        this.payers = payers;
        this.claims = claims;
        this.cashDesk = cashDesk;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        Random r = new Random(hospital.getCode().hashCode() * 17L + 3);
        if (hospital.getGstin() == null) {
            // A made-up number with a valid check character (PAN part AAAAA0000A). The hospital enters its own.
            // Set on the entity, which the seeder's transaction saves (a direct update would be overwritten).
            hospital.setGstin("27AAAAA0000A1Z" + HospitalController.gstinCheckChar("27AAAAA0000A1Z"));
        }
        medicineTax(h);
        packages(h);
        UUID reception = userId(h, "reception@patilhospital.demo");
        UUID cashier = userId(h, "cashier@patilhospital.demo");
        if (reception != null && cashier != null && count("SELECT count(*) FROM claims WHERE hospital_id = ?", h) == 0) {
            currentClaims(h, r, reception, cashier);
            pastClaims(h, r, reception, cashier);
        }
        if (count("SELECT count(*) FROM cash_day_closes WHERE hospital_id = ?", h) == 0) {
            closedDays(h);
        }
    }

    // ------------------------------------------------------------------ GST on medicines

    /** Sample HSN codes and rates; most medicines at 5%, a few health supplements at 12%. Marked sample. */
    private void medicineTax(UUID h) {
        List<Map<String, Object>> meds = jdbc.queryForList(
                "SELECT id, name, form FROM medicines WHERE hospital_id = ? AND hsn_code IS NULL", h);
        if (meds.isEmpty()) {
            return;
        }
        for (Map<String, Object> m : meds) {
            String name = ((String) m.get("name")).toLowerCase(Locale.ROOT);
            String hsn;
            String rate = "5";
            if (name.matches(".*(amoxicillin|azithromycin|cef|ciprofloxacin|ofloxacin|levofloxacin|doxycycline|metronidazole|nitrofurantoin|cotrimoxazole|moxifloxacin|mupirocin|fusidic).*")) {
                hsn = "300420";
            } else if (name.contains("insulin")) {
                hsn = "300431";
            } else if (name.matches(".*(prednisolone|methylprednisolone|hydrocortisone|betamethasone|budesonide|fluticasone).*")) {
                hsn = "300432";
            } else if (name.matches(".*(vitamin|methylcobalamin|folic|calcium|iron).*")) {
                hsn = "300450";
            } else if (name.matches(".*(probiotic|multivitamin|zinc).*")) {
                hsn = "210690";
                rate = "12";
            } else if (name.matches(".*(antacid|ear wax).*")) {
                hsn = "300490";
                rate = "12";
            } else {
                hsn = "300490";
            }
            if (name.equals("multivitamin")) {
                hsn = "210690";
                rate = "12";
            }
            jdbc.update("UPDATE medicines SET hsn_code = ?, gst_rate = ?, gst_sample = TRUE WHERE id = ?", hsn, new BigDecimal(rate), m.get("id"));
        }
        // Demo sales made before the rates were set are worked out again with them.
        jdbc.update("""
                UPDATE pharmacy_sale_lines l SET hsn_code = m.hsn_code, gst_rate = m.gst_rate
                FROM medicines m WHERE m.id = l.medicine_id AND l.hospital_id = ?
                  AND l.sale_id IN (SELECT id FROM pharmacy_sales WHERE hospital_id = ? AND idempotency_key LIKE 'demo-%')
                """, h, h);
        jdbc.update("""
                UPDATE pharmacy_sale_lines l
                SET cgst = round(l.amount * l.gst_rate / (100 + l.gst_rate) / 2, 2),
                    sgst = round(l.amount * l.gst_rate / (100 + l.gst_rate) / 2, 2),
                    taxable_value = l.amount - 2 * round(l.amount * l.gst_rate / (100 + l.gst_rate) / 2, 2)
                FROM pharmacy_sales s WHERE s.id = l.sale_id AND l.hospital_id = ? AND NOT s.charged_to_admission
                  AND s.idempotency_key LIKE 'demo-%'
                """, h);
    }

    // ------------------------------------------------------------------ packages

    private void packages(UUID h) {
        if (count("SELECT count(*) FROM scheme_packages WHERE hospital_id = ?", h) > 0) {
            return;
        }
        List<String> rows = new ArrayList<>();
        for (String scheme : List.of("MJPJAY", "PMJAY")) {
            for (String p : PACKAGES) rows.add(scheme + "|SMP-" + p);
        }
        rows.addAll(TPA_PACKAGES);
        for (String row : rows) {
            String[] f = row.split("\\|");
            jdbc.update("""
                    INSERT INTO scheme_packages (id, hospital_id, scheme, code, name, speciality, amount, sample, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, TRUE, TRUE)
                    """, UUID.randomUUID(), h, f[0], f[1], f[2], f[3], new BigDecimal(f[4]));
        }
    }

    private UUID packageId(UUID h, String scheme, String code) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM scheme_packages WHERE hospital_id = ? AND scheme = ? AND code = ?",
                UUID.class, h, scheme, code);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /** Package code for a diagnosis, when the sample list has one. */
    private static String packageFor(String diagnosis, String wardType) {
        String d = diagnosis == null ? "" : diagnosis.toLowerCase(Locale.ROOT);
        if (d.contains("dengue")) return "M01";
        if (d.contains("gastroenteritis")) return "M02";
        if (d.contains("severe pneumonia")) return "P01";
        if (d.contains("pneumonia")) return "ICU".equals(wardType) ? "M04" : "M03";
        if (d.contains("bronchiolitis")) return "P02";
        if (d.contains("normal vaginal delivery")) return "O01";
        if (d.contains("caesarean")) return "O02";
        if (d.contains("appendicitis")) return "S01";
        if (d.contains("hernia")) return "S02";
        if (d.contains("neck of femur")) return "R01";
        if (d.contains("both bones")) return "R02";
        return null;
    }

    // ------------------------------------------------------------------ claims for patients in the wards now

    private void currentClaims(UUID h, Random r, UUID reception, UUID cashier) {
        List<Map<String, Object>> open = jdbc.queryForList("""
                SELECT a.id, a.admitted_at, a.provisional_diagnosis, w.ward_type, w.name AS ward_name
                FROM admissions a JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' ORDER BY a.admitted_at
                """, h);
        Instant now = Instant.now();
        // payer | final step | wanted ward type (null = any)
        String[][] plan = {
                {"MJPJAY", "PREAUTH_APPROVED", "GENERAL"},
                {"MJPJAY", "PREAUTH_SUBMITTED", "GENERAL"},
                {"PMJAY", "PREAUTH_APPROVED", "ICU"},
                {"PMJAY", "DRAFT", "GENERAL"},
                {"INSURANCE", "PREAUTH_APPROVED", "PRIVATE"},
                {"MJPJAY", "PREAUTH_REJECTED", null},
        };
        Set<UUID> used = new HashSet<>();
        int made = 0;
        for (String[] p : plan) {
            for (Map<String, Object> a : open) {
                UUID id = (UUID) a.get("id");
                if (used.contains(id)) continue;
                String ward = (String) a.get("ward_type");
                if (p[2] != null && !p[2].equals(ward)) continue;
                String code = packageFor((String) a.get("provisional_diagnosis"), ward);
                boolean scheme = !p[0].equals("INSURANCE");
                if (scheme && code == null) continue;
                used.add(id);
                Instant admitted = toInstant(a.get("admitted_at"));
                Instant t = clamp(admitted.plus(Duration.ofHours(2)), now);
                UUID claimId = setPayer(h, reception, id, p[0], r, t);
                if (scheme) {
                    attachPackage(h, claimId, packageId(h, p[0], "SMP-" + code));
                } else {
                    jdbc.update("UPDATE claims SET claimed_amount = 45000 WHERE id = ?", claimId);
                }
                tick(h, claimId, reception, "ID_CARD", "SCHEME_CARD");
                if (p[1].equals("DRAFT")) { made++; break; }
                BigDecimal claimed = jdbc.queryForObject("SELECT claimed_amount FROM claims WHERE id = ?", BigDecimal.class, claimId);
                if (!scheme) {
                    claimed = new BigDecimal("45000");
                }
                act(h, reception, claimId, "SUBMIT_PREAUTH", claimed, scheme ? null : "MA-PA-" + (700000 + r.nextInt(99999)), null, null,
                        clamp(admitted.plus(Duration.ofHours(4)), now));
                Instant decided = clamp(admitted.plus(Duration.ofHours(20)), now);
                switch (p[1]) {
                    case "PREAUTH_APPROVED" -> act(h, reception, claimId, "APPROVE_PREAUTH",
                            scheme ? claimed : new BigDecimal("40000"), "PA" + (2600000 + r.nextInt(99999)), null,
                            scheme ? "Approved on the portal" : "Approved for ₹40,000; enhancement can be asked at discharge", decided);
                    case "PREAUTH_REJECTED" -> act(h, reception, claimId, "REJECT_PREAUTH", null, null, null,
                            "Ration card copy not clear; upload a fresh copy with the patient's photo ID", decided);
                    default -> { }
                }
                made++;
                break;
            }
        }
        log.info("Demo claims: {} for current inpatients", made);
    }

    // ------------------------------------------------------------------ past stays with claims at every stage

    /** diagnosis | reason | ward type | payer | package code | length | discharged days ago | outcome */
    private static final List<String> PAST = List.of(
            "Dengue fever with thrombocytopenia|High fever with low platelets|GENERAL|MJPJAY|SMP-M01|4|48|PAID:38",
            "Elective lower segment caesarean section|Previous caesarean, labour at term|GENERAL|MJPJAY|SMP-O02|4|40|PAID:17",
            "Snake bite with local envenomation|Bitten by a snake in the field|GENERAL|MJPJAY|SMP-M05|5|57|PAID:20",
            "Community-acquired pneumonia with respiratory failure|Fever, cough and breathlessness|ICU|PMJAY|SMP-M04|6|36|CLAIM_SUBMITTED:34",
            "Acute appendicitis|Pain in right lower abdomen with vomiting|SEMI_PRIVATE|PMJAY|SMP-S01|3|21|APPROVED:19",
            "Acute gastroenteritis with dehydration|Loose motions and vomiting, unable to keep fluids down|GENERAL|MJPJAY|SMP-M02|3|12|CLAIM_SUBMITTED:10",
            "Full-term normal vaginal delivery|Labour pains at term|GENERAL|PMJAY|SMP-O01|2|6|CLAIM_SUBMITTED:4",
            "Severe pneumonia|Fast breathing and very sick child|ICU|PMJAY|SMP-P01|5|3|PREAUTH_APPROVED:0",
            "Full-term normal vaginal delivery|Labour pains at term|SEMI_PRIVATE|INSURANCE|TPA-01|2|31|PAID:26",
            "Elective lower segment caesarean section|Previous caesarean, labour at term|PRIVATE|INSURANCE|TPA-02|4|16|APPROVED:14",
            "Lumbar disc prolapse (L4-L5)|Severe low back pain radiating to leg|SEMI_PRIVATE|INSURANCE||5|27|REJECTED:22",
            "Right inguinal hernia|Swelling in the groin, planned surgery|GENERAL|CORPORATE|COR-01|3|23|CLAIM_SUBMITTED:21");

    private void pastClaims(UUID h, Random r, UUID reception, UUID cashier) {
        Map<String, UUID> doctorByDept = new java.util.LinkedHashMap<>();
        Map<UUID, Map<String, Object>> doctorRow = new java.util.LinkedHashMap<>();
        for (Map<String, Object> d : jdbc.queryForList("""
                SELECT d.id, d.user_id, d.full_name, d.fee_follow_up, dep.name AS department FROM doctors d
                JOIN departments dep ON dep.id = d.department_id WHERE d.hospital_id = ? AND d.active ORDER BY d.full_name
                """, h)) {
            doctorByDept.putIfAbsent((String) d.get("department"), (UUID) d.get("id"));
            doctorRow.put((UUID) d.get("id"), d);
        }
        Set<UUID> usedPatients = new HashSet<>(jdbc.queryForList(
                "SELECT patient_id FROM admissions WHERE hospital_id = ? AND status = 'ADMITTED'", UUID.class, h));
        List<Map<String, Object>> patients = jdbc.queryForList(
                "SELECT id, gender, date_of_birth FROM patients WHERE hospital_id = ? ORDER BY created_at", h);
        Instant now = Instant.now();
        LocalDate today = IndiaTime.today();
        int made = 0;
        for (String spec : PAST) {
            String[] f = spec.split("\\|", -1);
            String diagnosis = f[0], reason = f[1], wardType = f[2], payer = f[3], code = f[4];
            int length = Integer.parseInt(f[5]);
            int dischargedAgo = Integer.parseInt(f[6]);
            String[] outcome = f[7].split(":");
            boolean child = diagnosis.equals("Severe pneumonia");
            boolean mother = diagnosis.contains("delivery") || diagnosis.contains("caesarean");
            String dept = child ? "Paediatrics" : mother ? "Obstetrics & Gynaecology"
                    : diagnosis.contains("appendicitis") || diagnosis.contains("hernia") ? "General Surgery"
                    : diagnosis.contains("disc") ? "Orthopaedics" : diagnosis.contains("Snake") ? "Casualty & Emergency" : "General Medicine";
            UUID doctorId = doctorByDept.get(dept);
            if (doctorId == null) continue;
            Map<String, Object> patient = null;
            for (Map<String, Object> p : patients) {
                UUID pid = (UUID) p.get("id");
                if (usedPatients.contains(pid)) continue;
                int age = Db.ageOn(toDate(p.get("date_of_birth")), today);
                boolean female = "FEMALE".equals(p.get("gender"));
                if (child ? age < 12 : age >= 18 && (!mother || (female && age <= 40))) {
                    patient = p;
                    break;
                }
            }
            if (patient == null) continue;
            usedPatients.add((UUID) patient.get("id"));
            String wardName = child ? "%paediatric%" : !"GENERAL".equals(wardType) ? "%"
                    : mother ? "%maternity%" : "FEMALE".equals(patient.get("gender")) ? "%(female)%" : "%(male)%";
            List<Map<String, Object>> beds = jdbc.queryForList("""
                    SELECT b.id, w.daily_rate FROM beds b JOIN wards w ON w.id = b.ward_id
                    WHERE b.hospital_id = ? AND w.ward_type = ? AND lower(w.name) LIKE ? ORDER BY b.code LIMIT 1
                    """, h, wardType, wardName);
            if (beds.isEmpty()) continue;
            LocalDate dischargeDay = today.minusDays(dischargedAgo);
            Instant discharged = dischargeDay.atTime(LocalTime.of(11, 30).plusMinutes(r.nextInt(120))).atZone(IndiaTime.ZONE).toInstant();
            Instant admitted = discharged.minus(Duration.ofDays(length)).minus(Duration.ofHours(2 + r.nextInt(6)));
            Map<String, Object> doctor = doctorRow.get(doctorId);
            UUID admissionId = pastAdmission(h, r, (UUID) patient.get("id"), doctor, (UUID) beds.get(0).get("id"),
                    (BigDecimal) beds.get(0).get("daily_rate"), admitted, discharged, reason, diagnosis, length, cashier);

            boolean scheme = payer.equals("MJPJAY") || payer.equals("PMJAY");
            UUID claimId = setPayer(h, reception, admissionId, payer, r, admitted.plus(Duration.ofHours(1)));
            BigDecimal total = ipd.bill(h, admissionId).total();
            if (!code.isEmpty()) {
                attachPackage(h, claimId, packageId(h, payer, code));
            }
            BigDecimal packageAmount = jdbc.queryForObject("SELECT COALESCE(sum(amount), 0) FROM claim_packages WHERE claim_id = ?",
                    BigDecimal.class, claimId);
            // What the hospital asks for: the package for a scheme; for an insurer, the package or the bill.
            BigDecimal asked = scheme ? packageAmount : packageAmount.signum() > 0 ? packageAmount.min(total) : total;
            BigDecimal preauth = scheme ? asked : asked.multiply(new BigDecimal("0.85")).setScale(-2, RoundingMode.DOWN);
            tick(h, claimId, reception, "ID_CARD", "SCHEME_CARD");
            String status = outcome[0];
            int submittedAgo = Integer.parseInt(outcome[1]);
            Instant preauthAt = admitted.plus(Duration.ofHours(3));
            if (!payer.equals("CORPORATE")) {
                act(h, reception, claimId, "SUBMIT_PREAUTH", asked, scheme ? null : "HI-PA-" + (500000 + r.nextInt(99999)),
                        null, null, preauthAt);
                act(h, reception, claimId, "APPROVE_PREAUTH", preauth, "PA" + (2500000 + r.nextInt(99999)), null,
                        scheme ? "Approved on the portal" : null, preauthAt.plus(Duration.ofHours(18)));
            }
            // At discharge an insurance patient pays what the pre-authorisation does not cover.
            if (!scheme) {
                payment(h, admissionId, "DEPOSIT", new BigDecimal(payer.equals("CORPORATE") ? "0" : "10000"), r, cashier, admitted.plus(Duration.ofMinutes(20)));
                BigDecimal share = ipd.bill(h, admissionId).balance();
                if (share.signum() > 0) payment(h, admissionId, "PAYMENT", share, r, cashier, discharged.minus(Duration.ofMinutes(40)));
            }
            if (status.equals("PREAUTH_APPROVED")) {
                tick(h, claimId, reception, "DISCHARGE_SUMMARY");
                made++;
                continue;
            }
            tick(h, claimId, reception, "DISCHARGE_SUMMARY", "FINAL_BILL", "INVESTIGATIONS");
            Instant submitted = today.minusDays(submittedAgo).atTime(LocalTime.of(15, 10)).atZone(IndiaTime.ZONE).toInstant();
            act(h, cashier, claimId, "SUBMIT_CLAIM", scheme ? asked : total.min(asked.max(preauth)), null, null, null, submitted);
            BigDecimal claimed = jdbc.queryForObject("SELECT claimed_amount FROM claims WHERE id = ?", BigDecimal.class, claimId);
            Instant decided = submitted.plus(Duration.ofDays(Math.max(1, submittedAgo / 3)));
            if (decided.isAfter(now)) decided = now.minus(Duration.ofHours(2));
            switch (status) {
                case "APPROVED", "PAID" -> {
                    BigDecimal approved = scheme
                            ? (code.equals("SMP-S01") ? claimed.subtract(new BigDecimal("1500")) : claimed)
                            : preauth.min(claimed);
                    String why = approved.compareTo(claimed) < 0
                            ? (scheme ? "Post-operative photograph not uploaded; ₹1,500 deducted" : "Non-payable items (consumables, registration) and room rent above eligibility")
                            : null;
                    act(h, cashier, claimId, "APPROVE_CLAIM", approved, null, null, why, decided);
                    if (status.equals("PAID")) {
                        LocalDate paidOn = IndiaTime.dateOf(decided).plusDays(Math.max(2, submittedAgo / 2));
                        if (paidOn.isAfter(today.minusDays(1))) paidOn = today.minusDays(1);
                        Instant paidAt = paidOn.atTime(LocalTime.of(12, 0)).atZone(IndiaTime.ZONE).toInstant();
                        BigDecimal received = scheme ? approved : approved.multiply(new BigDecimal("0.90")).setScale(2, RoundingMode.HALF_UP);
                        act(h, cashier, claimId, "RECORD_PAYMENT", received, (scheme ? "SBIN" : "HDFC") + "R5" + (20000000 + r.nextInt(9999999)),
                                paidOn, scheme ? null : "TDS 10% deducted by the insurer", paidAt);
                    }
                }
                case "REJECTED" -> act(h, cashier, claimId, "REJECT_CLAIM", null, null, null,
                        "Pre-existing back problem not disclosed at the time of taking the policy", decided);
                default -> { }
            }
            made++;
        }
        log.info("Demo claims: {} past stays", made);
    }

    private UUID pastAdmission(UUID h, Random r, UUID patientId, Map<String, Object> doctor, UUID bedId, BigDecimal rate,
                               Instant admitted, Instant discharged, String reason, String diagnosis, int days, UUID cashier) {
        UUID id = UUID.randomUUID();
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(admitted));
        String number = "ADM/" + fy + "/" + String.format("%06d", counters.next(h, "ADM:" + fy));
        UUID doctorUser = (UUID) doctor.get("user_id");
        jdbc.update("""
                INSERT INTO admissions (id, hospital_id, admission_number, patient_id, doctor_id, bed_id, status, admitted_at,
                    reason, provisional_diagnosis, attendant_name, attendant_phone, created_by, discharged_at, final_diagnosis,
                    course_in_hospital, discharge_advice, condition_at_discharge, follow_up_date, discharged_by)
                VALUES (?, ?, ?, ?, ?, ?, 'DISCHARGED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, patientId, doctor.get("id"), bedId, Db.ts(admitted), reason, diagnosis,
                List.of("Sunil (son)", "Meena (wife)", "Rajesh (husband)", "Kavita (daughter)").get(r.nextInt(4)),
                "9" + (100000000 + r.nextInt(899999999)), cashier, Db.ts(discharged), diagnosis,
                "Treated as per protocol. Recovered well.", "Medicines as advised. Review in the OPD after 7 days.",
                "Stable", IndiaTime.dateOf(discharged).plusDays(7), doctorUser);
        jdbc.update("INSERT INTO bed_stays (id, hospital_id, admission_id, bed_id, daily_rate, from_at, to_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), h, id, bedId, rate, Db.ts(admitted), Db.ts(discharged));
        BigDecimal fee = (BigDecimal) doctor.get("fee_follow_up");
        for (int d = 0; d < days; d++) {
            ipd.insertCharge(h, id, "DOCTOR_VISIT", "Doctor visit, " + doctor.get("full_name"), 1, fee, (UUID) doctor.get("id"),
                    doctorUser, admitted.plus(Duration.ofDays(d)).plus(Duration.ofHours(2)));
        }
        ipd.insertCharge(h, id, "LAB", "Lab: Complete blood count (CBC)", 1, new BigDecimal("300"), null, doctorUser, admitted.plus(Duration.ofHours(1)));
        ipd.insertCharge(h, id, "LAB", "Lab: Kidney function test (KFT)", 1, new BigDecimal("600"), null, doctorUser, admitted.plus(Duration.ofHours(1)));
        ipd.insertCharge(h, id, "PHARMACY", "Ward medicines and IV fluids", 1, BigDecimal.valueOf(1800 + 400L * days + r.nextInt(900)),
                null, cashier, admitted.plus(Duration.ofHours(3)));
        String surgery = diagnosis.contains("caesarean") ? "Operation theatre, surgeon and anaesthetist, LSCS|22000"
                : diagnosis.contains("appendicitis") ? "Operation theatre, surgeon and anaesthetist, appendicectomy|18000"
                : diagnosis.contains("hernia") ? "Operation theatre, surgeon and anaesthetist, mesh hernioplasty|20000"
                : diagnosis.contains("normal vaginal") ? "Labour room and delivery charges|5000"
                : diagnosis.contains("Snake") ? "Anti-snake venom, 10 vials|9500" : null;
        if (surgery != null) {
            String[] s = surgery.split("\\|");
            ipd.insertCharge(h, id, "PROCEDURE", s[0], 1, new BigDecimal(s[1]), null, cashier, admitted.plus(Duration.ofHours(5)));
        }
        if (diagnosis.contains("respiratory failure") || diagnosis.equals("Severe pneumonia")) {
            ipd.insertCharge(h, id, "PROCEDURE", "Oxygen and monitoring, per day", days, new BigDecimal("1200"), null, cashier,
                    admitted.plus(Duration.ofHours(5)));
        }
        return id;
    }

    // ------------------------------------------------------------------ helpers

    private UUID setPayer(UUID h, UUID userId, UUID admissionId, String payer, Random r, Instant at) {
        PayerRequest req = switch (payer) {
            case "MJPJAY" -> new PayerRequest(payer, "MJ" + (27000000L + r.nextInt(9999999)) + "R", null, null,
                    "Swati Mahajan (Arogyamitra)", "9850012345", "Ration card (yellow) verified at the help desk");
            case "PMJAY" -> new PayerRequest(payer, "PMJ" + (400000000L + r.nextInt(99999999)), null, null,
                    "Swati Mahajan (Arogyamitra)", "9850012345", "Ayushman card verified on the beneficiary portal");
            case "INSURANCE" -> r.nextBoolean()
                    ? new PayerRequest(payer, "31000/48/" + (2600000 + r.nextInt(99999)), "Star Health and Allied Insurance", null,
                    "TPA desk, Rohan Mahajan", "02586202022", "Cashless; family floater ₹5 lakh")
                    : new PayerRequest(payer, "1623002825" + (10000 + r.nextInt(89999)), "New India Assurance", "Medi Assist TPA",
                    "Medi Assist helpdesk", "08046801010", "Cashless; ₹3 lakh sum insured");
            default -> new PayerRequest(payer, "EMP-" + (1000 + r.nextInt(8999)), "Satpuda Agro Industries (sample employer)", null,
                    "HR office, Mr. Deshmukh", "9822098220", "Employer pays on the final bill against the authorisation letter");
        };
        payers.apply(h, userId, admissionId, req, at);
        return jdbc.queryForObject("""
                SELECT id FROM claims WHERE admission_id = ? AND hospital_id = ? AND status NOT IN ('REJECTED', 'PREAUTH_REJECTED')
                """, UUID.class, admissionId, h);
    }

    private void attachPackage(UUID h, UUID claimId, UUID packageId) {
        if (packageId == null) return;
        Map<String, Object> p = jdbc.queryForMap("SELECT code, name, amount FROM scheme_packages WHERE id = ?", packageId);
        jdbc.update("""
                INSERT INTO claim_packages (id, hospital_id, claim_id, package_id, code, name, amount, sort_order)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0)
                """, UUID.randomUUID(), h, claimId, packageId, p.get("code"), p.get("name"), p.get("amount"));
        jdbc.update("UPDATE claims SET claimed_amount = ? WHERE id = ?", p.get("amount"), claimId);
    }

    private void tick(UUID h, UUID claimId, UUID userId, String... keys) {
        for (String key : keys) {
            jdbc.update("UPDATE claim_documents SET received = TRUE, updated_by = ? WHERE claim_id = ? AND doc_key = ? AND hospital_id = ?",
                    userId, claimId, key, h);
        }
    }

    private void act(UUID h, UUID userId, UUID claimId, String action, BigDecimal amount, String reference, LocalDate date,
                     String note, Instant at) {
        claims.act(h, userId, claimId, new ActionRequest(action, amount, reference, date, note), at);
    }

    private void payment(UUID h, UUID admissionId, String kind, BigDecimal amount, Random r, UUID cashierId, Instant at) {
        if (amount.signum() <= 0) return;
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(at));
        String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(h, "RCP:" + fy));
        String mode = r.nextInt(100) < 60 ? "UPI" : r.nextBoolean() ? "CARD" : "CASH";
        jdbc.update("""
                INSERT INTO ipd_payments (id, hospital_id, admission_id, receipt_number, kind, amount, mode, reference,
                    idempotency_key, received_by, received_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, receipt, kind, amount.setScale(2, RoundingMode.HALF_UP), mode,
                mode.equals("CASH") ? null : (mode.equals("UPI") ? "UTR" : "APP") + (100000 + r.nextInt(899999)),
                "demo-" + UUID.randomUUID(), cashierId, Db.ts(at));
    }

    // ------------------------------------------------------------------ closed cash days

    /** The last six days closed by the cashier and the pharmacist, one with a small shortage explained. */
    private void closedDays(UUID h) {
        LocalDate today = IndiaTime.today();
        for (String email : List.of("cashier@patilhospital.demo", "pharmacy@patilhospital.demo", "admin@patilhospital.demo")) {
            UUID user = userId(h, email);
            if (user == null) continue;
            boolean pharmacy = email.startsWith("pharmacy");
            for (int back = 6; back >= 1; back--) {
                LocalDate day = today.minusDays(back);
                List<Entry> entries = cashDesk.entries(h, user, day);
                if (entries.isEmpty()) continue;
                BigDecimal cashIn = BigDecimal.ZERO, cashOut = BigDecimal.ZERO, upi = BigDecimal.ZERO, card = BigDecimal.ZERO;
                for (Entry e : entries) {
                    switch (e.mode()) {
                        case "CASH" -> { if (e.amount().signum() > 0) cashIn = cashIn.add(e.amount()); else cashOut = cashOut.add(e.amount().negate()); }
                        case "UPI" -> upi = upi.add(e.amount());
                        case "CARD" -> card = card.add(e.amount());
                        default -> { }
                    }
                }
                BigDecimal opening = new BigDecimal(pharmacy ? "1000.00" : "2000.00");
                BigDecimal expected = opening.add(cashIn).subtract(cashOut);
                BigDecimal difference = back == 3 && !pharmacy ? new BigDecimal("-50.00") : back == 2 && pharmacy ? new BigDecimal("20.00") : BigDecimal.ZERO;
                String reason = difference.signum() < 0 ? "Short by ₹50: change given twice to one attendant, noted in the register"
                        : difference.signum() > 0 ? "₹20 extra: a customer left the change" : null;
                Instant closedAt = day.atTime(LocalTime.of(pharmacy ? 21 : 20, 30 + back)).atZone(IndiaTime.ZONE).toInstant();
                jdbc.update("""
                        INSERT INTO cash_day_closes (id, hospital_id, user_id, business_date, status, opening_float, cash_in, cash_out,
                            upi_total, card_total, expected_cash, counted_cash, difference, difference_reason, entries, closed_by, closed_at)
                        VALUES (?, ?, ?, ?, 'CLOSED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, user, day, opening, cashIn, cashOut, upi, card, expected,
                        expected.add(difference), difference, reason, entries.size(), user, Db.ts(closedAt));
            }
        }
    }

    private UUID userId(UUID h, String email) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM user_accounts WHERE hospital_id = ? AND lower(email) = ?", UUID.class, h, email);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private int count(String sql, UUID h) {
        Integer n = jdbc.queryForObject(sql, Integer.class, h);
        return n == null ? 0 : n;
    }

    private static Instant clamp(Instant t, Instant now) {
        Instant latest = now.minus(Duration.ofMinutes(10));
        return t.isAfter(latest) ? latest : t;
    }

    private static Instant toInstant(Object value) {
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        if (value instanceof java.time.OffsetDateTime o) return o.toInstant();
        return (Instant) value;
    }

    private static LocalDate toDate(Object value) {
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        return (LocalDate) value;
    }
}
