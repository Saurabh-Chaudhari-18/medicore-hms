package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Radiology and PC&PNDT Form F: ordering and billing (OPD bill, walk-in bill, inpatient bill), who marks a study done
 * and who reports it, signed reports corrected only by amendment, and the Form F rules: no scan before Section A and
 * the woman's declaration, no signed report before the doctor's declaration, no edits after finishing, amendments
 * audited, unique serial numbers, hospitals kept apart, and the monthly report.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class RadiologyTests extends ClinicalTestSupport {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired JdbcTemplate jdbc;

    private String studyId(Cookie session, String name) throws Exception {
        for (JsonNode s : call(get("/api/radiology/studies"), session, null, status().isOk())) {
            if (s.get("name").asText().equals(name)) return s.get("id").asText();
        }
        throw new AssertionError("Study not found: " + name);
    }

    private Map<String, Object> walkIn(String patientId, String studyId) {
        return new HashMap<>(Map.of("patientId", patientId, "studyIds", List.of(studyId),
                "referringDoctorName", "Dr. Test Referrer", "referringDoctorAddress", "Test Clinic, Main Road, Chopda"));
    }

    private int audits(String action, String entityId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = ? AND entity_id = ?::uuid",
                Integer.class, action, entityId);
        return n == null ? 0 : n;
    }

    @Test
    void catalogueAndSettingsAreKeptByTheAdmin() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");

        JsonNode list = call(get("/api/radiology/studies"), reception, null, status().isOk());
        assertThat(list.toString()).contains("X-ray chest PA").contains("USG obstetric: NT scan");
        call(get("/api/radiology/studies"), cashier, null, status().isForbidden());

        String name = "X-ray test view " + uuid().substring(0, 6);
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "modality", "XRAY", "price", 450, "obstetric", false));
        call(post("/api/radiology/studies"), doctor, body, status().isForbidden());
        body.put("obstetric", true);
        call(post("/api/radiology/studies"), admin, body, status().isBadRequest());
        body.put("obstetric", false);
        JsonNode created = call(post("/api/radiology/studies"), admin, body, status().isCreated());
        call(post("/api/radiology/studies"), admin, body, status().isConflict());
        body.put("price", -1);
        call(put("/api/radiology/studies/" + created.get("id").asText()), admin, body, status().isBadRequest());

        // Doctors keep the normal-report templates
        JsonNode t = call(put("/api/radiology/studies/" + created.get("id").asText() + "/template"), doctor,
                Map.of("templateFindings", "Normal.", "templateImpression", "No abnormality."), status().isOk());
        assertThat(t.get("templateFindings").asText()).isEqualTo("Normal.");
        call(put("/api/radiology/studies/" + created.get("id").asText() + "/template"), reception,
                Map.of("templateFindings", "x"), status().isForbidden());

        call(put("/api/radiology/settings"), doctor, Map.of("pcpndtRegistrationNumber", "X"), status().isForbidden());
        JsonNode settings = call(get("/api/radiology/settings"), reception, null, status().isOk());
        assertThat(settings.get("hospitalName").asText()).startsWith("Patil Hospital");
    }

    @Test
    void walkInXrayIsBilledDoneByTheTechnicianAndSignedReportOnlyAmended() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie lab = login("lab@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie pharmacy = login("pharmacy@patilhospital.demo");
        String patient = newPatient(reception, "Xray", "MALE", "1975-03-02");
        String chest = studyId(reception, "X-ray chest PA");

        // Reception books it: a referral or self-referral is needed, and the study gets its own bill
        Map<String, Object> noReferral = new HashMap<>(Map.of("patientId", patient, "studyIds", List.of(chest)));
        call(post("/api/radiology/orders"), reception, noReferral, status().isBadRequest());
        call(post("/api/radiology/orders"), pharmacy, walkIn(patient, chest), status().isForbidden());
        call(post("/api/radiology/orders"), nurse, walkIn(patient, chest), status().isForbidden());
        Map<String, Object> twice = walkIn(patient, chest);
        twice.put("studyIds", List.of(chest, chest));
        call(post("/api/radiology/orders"), reception, twice, status().isBadRequest());
        JsonNode booked = call(post("/api/radiology/orders"), reception, walkIn(patient, chest), status().isCreated());
        assertThat(booked.get("billedTo").asText()).isEqualTo("WALK_IN_BILL");
        String invoiceNumber = booked.get("invoiceNumber").asText();
        String orderId = booked.get("orders").get(0).get("id").asText();
        assertThat(booked.get("orders").get(0).get("referredBy").asText()).isEqualTo("Dr. Test Referrer");

        String invoiceId = jdbc.queryForObject("SELECT id::text FROM invoices WHERE invoice_number = ?", String.class, invoiceNumber);
        JsonNode bill = call(get("/api/invoices/" + invoiceId), cashier, null, status().isOk());
        assertThat(bill.get("total").decimalValue()).isEqualByComparingTo(new BigDecimal("350"));
        assertThat(bill.get("lines").get(0).get("lineType").asText()).isEqualTo("RADIOLOGY");
        assertThat(bill.get("appointmentId").isNull()).isTrue();
        JsonNode bills = call(get("/api/invoices?date=" + LocalDate.now(IST)), cashier, null, status().isOk());
        assertThat(bills.toString()).contains(invoiceNumber);

        // An X-ray is marked done by the technician or a nurse, not by a doctor or reception
        call(post("/api/radiology/orders/" + orderId + "/perform"), doctor, null, status().isForbidden());
        call(post("/api/radiology/orders/" + orderId + "/perform"), reception, null, status().isForbidden());
        call(put("/api/radiology/orders/" + orderId + "/report"), doctor, Map.of("findings", "x"), status().isBadRequest());
        JsonNode done = call(post("/api/radiology/orders/" + orderId + "/perform"), lab, null, status().isOk());
        assertThat(done.get("order").get("status").asText()).isEqualTo("PERFORMED");
        call(post("/api/radiology/orders/" + orderId + "/perform"), nurse, null, status().isBadRequest());

        // Only a doctor reports; the draft is free to change, reception does not see it before signing
        call(put("/api/radiology/orders/" + orderId + "/report"), lab, Map.of("findings", "x"), status().isForbidden());
        JsonNode draft = call(put("/api/radiology/orders/" + orderId + "/report"), doctor,
                Map.of("findings", "Lungs clear.", "impression", ""), status().isOk());
        assertThat(draft.get("findings").asText()).isEqualTo("Lungs clear.");
        assertThat(call(get("/api/radiology/orders/" + orderId), reception, null, status().isOk()).get("findings").isNull()).isTrue();
        call(post("/api/radiology/orders/" + orderId + "/sign"), doctor, Map.of("findings", "Lungs clear."), status().isBadRequest());
        JsonNode signed = call(post("/api/radiology/orders/" + orderId + "/sign"), doctor,
                Map.of("findings", "Lungs clear. Heart normal.", "impression", "Normal chest."), status().isOk());
        assertThat(signed.get("order").get("status").asText()).isEqualTo("REPORTED");
        assertThat(audits("IMAGING_REPORT_SIGNED", orderId)).isEqualTo(1);

        // A signed report is never edited: only amended, with a reason, keeping the previous version
        call(put("/api/radiology/orders/" + orderId + "/report"), doctor, Map.of("findings", "Changed"), status().isBadRequest());
        call(post("/api/radiology/orders/" + orderId + "/sign"), doctor,
                Map.of("findings", "Changed", "impression", "Changed"), status().isBadRequest());
        call(post("/api/radiology/orders/" + orderId + "/amend"), doctor,
                Map.of("findings", "Lungs clear.", "impression", "Normal chest.", "reason", " "), status().isBadRequest());
        call(post("/api/radiology/orders/" + orderId + "/amend"), lab,
                Map.of("findings", "x", "impression", "y", "reason", "typo"), status().isForbidden());
        JsonNode amended = call(post("/api/radiology/orders/" + orderId + "/amend"), doctor,
                Map.of("findings", "Lungs clear. Heart normal in size.", "impression", "Normal chest radiograph.",
                        "reason", "Wording of the heart size"), status().isOk());
        assertThat(amended.get("order").get("amendmentCount").asInt()).isEqualTo(1);
        assertThat(amended.get("amendments")).hasSize(1);
        assertThat(amended.get("amendments").get(0).get("previous").get("impression").asText()).isEqualTo("Normal chest.");
        assertThat(audits("IMAGING_REPORT_AMENDED", orderId)).isEqualTo(1);

        // The signed report is printable by reception (patients collect it there); each print is audited
        JsonNode printed = call(get("/api/radiology/orders/" + orderId + "/print"), reception, null, status().isOk());
        assertThat(printed.get("impression").asText()).isEqualTo("Normal chest radiograph.");
        assertThat(audits("IMAGING_REPORT_PRINTED", orderId)).isEqualTo(1);
        call(get("/api/radiology/orders/" + orderId), cashier, null, status().isForbidden());

        // Another hospital sees nothing
        Cookie otherDoctor = login("doctor@hospital-b.demo");
        call(get("/api/radiology/orders/" + orderId), otherDoctor, null, status().isNotFound());
        call(post("/api/radiology/orders/" + orderId + "/amend"), otherDoctor,
                Map.of("findings", "x", "impression", "y", "reason", "z"), status().isNotFound());
        JsonNode otherList = call(get("/api/radiology/orders?patientId=" + patient), login("admin@hospital-b.demo"), null, status().isOk());
        assertThat(otherList).isEmpty();
    }

    @Test
    void studyOrderedInConsultationGoesOnTheOpdBillOnce() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie doctor = login("dr.bharat@patilhospital.demo");
        Cookie otherDoctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Knee", "FEMALE", "1962-08-19");
        String visit = call(post("/api/appointments"), reception, Map.of("patientId", patient,
                "doctorId", doctorId(reception, "Dr. Bharat Patil"), "walkIn", true), status().isCreated()).get("id").asText();
        String consultation = call(post("/api/consultations"), doctor, Map.of("appointmentId", visit), status().isOk()).get("id").asText();
        String knee = studyId(doctor, "X-ray knee AP and lateral");
        String spine = studyId(doctor, "X-ray LS spine AP and lateral");

        Map<String, Object> order = new HashMap<>(Map.of("patientId", patient, "studyIds", List.of(knee), "consultationId", consultation));
        call(post("/api/radiology/orders"), otherDoctor, order, status().isForbidden());
        call(post("/api/radiology/orders"), reception, order, status().isForbidden());
        Map<String, Object> noSource = new HashMap<>(Map.of("patientId", patient, "studyIds", List.of(knee)));
        call(post("/api/radiology/orders"), doctor, noSource, status().isBadRequest());
        JsonNode first = call(post("/api/radiology/orders"), doctor, order, status().isCreated());
        assertThat(first.get("billedTo").asText()).isEqualTo("OPD_BILL_PENDING");
        assertThat(first.get("orders").get(0).get("source").asText()).isEqualTo("OPD");

        // The cashier's bill for the visit carries the consultation fee and the X-ray
        JsonNode bill = call(post("/api/invoices"), cashier, Map.of("appointmentId", visit), status().isOk());
        assertThat(bill.toString()).contains("Imaging: X-ray knee AP and lateral");
        BigDecimal before = bill.get("total").decimalValue();

        // Ordered after the bill was made: added to the same bill
        order.put("studyIds", List.of(spine));
        JsonNode second = call(post("/api/radiology/orders"), doctor, order, status().isCreated());
        assertThat(second.get("billedTo").asText()).isEqualTo("OPD_BILL");
        assertThat(second.get("invoiceNumber").asText()).isEqualTo(bill.get("invoiceNumber").asText());
        JsonNode after = call(get("/api/invoices/" + bill.get("id").asText()), cashier, null, status().isOk());
        assertThat(after.get("total").decimalValue()).isEqualByComparingTo(before.add(new BigDecimal("600")));

        // Making the bill again does not bill anything twice
        call(post("/api/invoices"), cashier, Map.of("appointmentId", visit), status().isOk());
        Integer lines = jdbc.queryForObject("SELECT count(*) FROM invoice_lines WHERE invoice_id = ?::uuid AND line_type = 'RADIOLOGY'",
                Integer.class, bill.get("id").asText());
        assertThat(lines).isEqualTo(2);
        JsonNode forVisit = call(get("/api/radiology/orders?consultationId=" + consultation), doctor, null, status().isOk());
        assertThat(forVisit).hasSize(2);
        assertThat(forVisit.get(0).get("billed").asBoolean()).isTrue();
    }

    @Test
    void inpatientStudyIsChargedToTheAdmission() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        String patient = newPatient(reception, "Ward", "MALE", "1958-01-10");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General", "Pneumonia");
        try {
            String chest = studyId(doctor, "X-ray chest PA");
            // Reception cannot book a walk-in for someone who is admitted
            call(post("/api/radiology/orders"), reception, walkIn(patient, chest), status().isBadRequest());
            JsonNode r = call(post("/api/radiology/orders"), doctor, Map.of("patientId", patient, "studyIds", List.of(chest),
                    "admissionId", admission, "urgent", true), status().isCreated());
            assertThat(r.get("billedTo").asText()).isEqualTo("ADMISSION");
            assertThat(r.get("orders").get(0).get("bedCode").asText()).isNotBlank();
            Integer charges = jdbc.queryForObject("""
                    SELECT count(*) FROM ipd_charges WHERE admission_id = ?::uuid AND category = 'RADIOLOGY' AND amount = 350
                    """, Integer.class, admission);
            assertThat(charges).isEqualTo(1);
            JsonNode a = call(get("/api/ipd/admissions/" + admission), admin, null, status().isOk());
            assertThat(a.toString()).contains("Imaging: X-ray chest PA");
            JsonNode list = call(get("/api/radiology/orders?admissionId=" + admission), nurse, null, status().isOk());
            assertThat(list).hasSize(1);
            call(post("/api/radiology/orders/" + list.get(0).get("id").asText() + "/perform"), nurse, null, status().isOk());
        } finally {
            dischargeAndFreeBed(doctor, nurse, admission);
        }
    }

    private Map<String, Object> sectionA(LocalDate lmp) {
        Map<String, Object> a = new HashMap<>();
        a.put("patientName", "Test Mother");
        a.put("patientAge", 27);
        a.put("relativeRelation", "HUSBAND");
        a.put("relativeName", "Test Husband");
        a.put("address", "Near Maruti Mandir, Adavad, Tal. Chopda");
        a.put("phone", "9876543210");
        a.put("children", List.of(Map.of("sex", "DAUGHTER", "ageYears", 4)));
        a.put("selfReferred", false);
        a.put("referringDoctorName", "Dr. Test Referrer");
        a.put("referringDoctorAddress", "Test Clinic, Main Road, Chopda");
        a.put("lmp", lmp.toString());
        return a;
    }

    private Map<String, Object> sectionB() {
        return new HashMap<>(Map.of("indications", List.of(2, 3, 10), "procedureDone", "Ultrasonography, transabdominal",
                "result", "Single live intrauterine foetus of 12 weeks. NT normal.", "mtpAdvised", false));
    }

    private Map<String, Object> consent(Instant at) {
        return new HashMap<>(Map.of("signedOnPaper", true, "declaredAt", at.toString(), "witnessName", "Staff Nurse", "language", "mr"));
    }

    /** Books an obstetric NT scan for a new woman and returns {orderId, formFId}. */
    private String[] bookNtScan(Cookie reception) throws Exception {
        String woman = newPatient(reception, "Mother", "FEMALE", "1998-06-01");
        JsonNode r = call(post("/api/radiology/orders"), reception,
                walkIn(woman, studyId(reception, "USG obstetric: NT scan (11 to 13+6 weeks)")), status().isCreated());
        JsonNode o = r.get("orders").get(0);
        assertThat(o.get("obstetric").asBoolean()).isTrue();
        assertThat(o.get("formFId").isNull()).isFalse();
        return new String[]{o.get("id").asText(), o.get("formFId").asText(), woman};
    }

    @Test
    void formFRulesFromBookingToTheSignedReport() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie sonologist = login("dr.pratibha@patilhospital.demo");
        Cookie otherDoctor = login("doctor@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie lab = login("lab@patilhospital.demo");
        LocalDate lmp = LocalDate.now(IST).minusWeeks(12);

        // Only for a woman
        String man = newPatient(reception, "Husband", "MALE", "1994-02-02");
        call(post("/api/radiology/orders"), reception,
                walkIn(man, studyId(reception, "USG obstetric: NT scan (11 to 13+6 weeks)")), status().isBadRequest());

        String[] b = bookNtScan(reception);
        String order = b[0];
        String form = b[1];
        JsonNode f = call(get("/api/radiology/form-f/" + form), reception, null, status().isOk());
        assertThat(f.get("status").asText()).isEqualTo("DRAFT");
        assertThat(f.get("serialNumber").isNull()).isTrue();
        assertThat(f.get("referringDoctorName").asText()).isEqualTo("Dr. Test Referrer");
        assertThat(f.get("missingBeforeScan").toString()).contains("husband").contains("declaration");
        assertThat(f.get("sexNotice").asText()).contains("prohibited by law");
        assertThat(audits("FORM_F_CREATED", form)).isEqualTo(1);

        // No scan before Section A is complete and her declaration is recorded
        JsonNode refused = call(post("/api/radiology/orders/" + order + "/perform"), sonologist, null, status().isBadRequest());
        assertThat(refused.get("message").asText()).contains("Form F is not ready");
        call(post("/api/radiology/form-f/" + form + "/declaration"), reception, consent(Instant.now()), status().isBadRequest());
        call(put("/api/radiology/form-f/" + form + "/section-a"), lab, sectionA(lmp), status().isForbidden());
        JsonNode a = call(put("/api/radiology/form-f/" + form + "/section-a"), reception, sectionA(lmp), status().isOk());
        assertThat(a.get("weeksOfPregnancy").asInt()).isEqualTo(12);
        assertThat(a.get("livingDaughters").asInt()).isEqualTo(1);
        assertThat(a.get("livingSons").asInt()).isZero();
        assertThat(a.get("missingBeforeScan").toString()).doesNotContain("husband").contains("declaration");
        call(post("/api/radiology/orders/" + order + "/perform"), sonologist, null, status().isBadRequest());
        Map<String, Object> unsigned = consent(Instant.now());
        unsigned.put("signedOnPaper", false);
        call(post("/api/radiology/form-f/" + form + "/declaration"), reception, unsigned, status().isBadRequest());
        call(post("/api/radiology/form-f/" + form + "/declaration"), reception, consent(Instant.now().plus(2, ChronoUnit.HOURS)),
                status().isBadRequest());
        JsonNode declared = call(post("/api/radiology/form-f/" + form + "/declaration"), reception,
                consent(Instant.now().minus(5, ChronoUnit.MINUTES)), status().isOk());
        String serial = declared.get("serialNumber").asText();
        assertThat(serial).matches("FF/\\d{4}-\\d{2}/\\d{4}");
        assertThat(declared.get("missingBeforeScan")).isEmpty();
        // Section A stays complete once she has signed
        Map<String, Object> blanked = sectionA(lmp);
        blanked.put("relativeName", "");
        call(put("/api/radiology/form-f/" + form + "/section-a"), reception, blanked, status().isBadRequest());

        // An ultrasound is done by a doctor
        call(post("/api/radiology/orders/" + order + "/perform"), nurse, null, status().isForbidden());
        JsonNode performed = call(post("/api/radiology/orders/" + order + "/perform"), sonologist, null, status().isOk());
        assertThat(performed.get("sexNotice").asText()).contains("prohibited by law");
        f = call(get("/api/radiology/form-f/" + form), sonologist, null, status().isOk());
        assertThat(f.get("performingDoctorName").asText()).isEqualTo("Dr. Pratibha Patil");
        assertThat(f.get("canFinish").asBoolean()).isTrue();
        // Her declaration cannot be re-dated after the scan
        call(post("/api/radiology/form-f/" + form + "/declaration"), reception, consent(Instant.now()), status().isBadRequest());

        // Section B and the declaration are the performing doctor's
        call(put("/api/radiology/form-f/" + form + "/section-b"), otherDoctor, sectionB(), status().isForbidden());
        call(post("/api/radiology/form-f/" + form + "/finish"), otherDoctor, Map.of("doctorDeclaration", true), status().isForbidden());
        Map<String, Object> badB = sectionB();
        badB.put("indications", List.of(2, 2));
        call(put("/api/radiology/form-f/" + form + "/section-b"), sonologist, badB, status().isBadRequest());
        badB.put("indications", List.of(24));
        call(put("/api/radiology/form-f/" + form + "/section-b"), sonologist, badB, status().isBadRequest());

        // No signed report before the doctor's declaration
        Map<String, Object> report = Map.of("findings", "Single live intrauterine foetus. NT 1.4 mm.", "impression", "Normal NT scan.");
        JsonNode notYet = call(post("/api/radiology/orders/" + order + "/sign"), sonologist, report, status().isBadRequest());
        assertThat(notYet.get("message").asText()).contains("doctor's declaration");
        call(post("/api/radiology/form-f/" + form + "/finish"), sonologist, Map.of("doctorDeclaration", true), status().isBadRequest());
        call(put("/api/radiology/form-f/" + form + "/section-b"), sonologist, sectionB(), status().isOk());
        call(post("/api/radiology/form-f/" + form + "/finish"), sonologist, Map.of("doctorDeclaration", false), status().isBadRequest());
        JsonNode finished = call(post("/api/radiology/form-f/" + form + "/finish"), sonologist, Map.of("doctorDeclaration", true),
                status().isOk());
        assertThat(finished.get("status").asText()).isEqualTo("FINISHED");
        assertThat(finished.get("doctorDeclaration").asBoolean()).isTrue();
        assertThat(audits("FORM_F_FINISHED", form)).isEqualTo(1);

        // A finished Form F is never edited
        call(put("/api/radiology/form-f/" + form + "/section-a"), reception, sectionA(lmp), status().isBadRequest());
        call(put("/api/radiology/form-f/" + form + "/section-b"), sonologist, sectionB(), status().isBadRequest());
        call(post("/api/radiology/form-f/" + form + "/finish"), sonologist, Map.of("doctorDeclaration", true), status().isBadRequest());
        assertThatThrownBy(() -> jdbc.update("DELETE FROM form_f WHERE id = ?::uuid", form)).isInstanceOf(DataAccessException.class);

        // Corrections are amendments with a reason, by a doctor, audited, the previous version kept
        Map<String, Object> amend = new HashMap<>(Map.of("reason", " ", "sectionA", sectionA(lmp), "sectionB", sectionB()));
        call(post("/api/radiology/form-f/" + form + "/amend"), sonologist, amend, status().isBadRequest());
        amend.put("reason", "Husband's name spelt wrongly");
        call(post("/api/radiology/form-f/" + form + "/amend"), reception, amend, status().isForbidden());
        Map<String, Object> corrected = sectionA(lmp);
        corrected.put("relativeName", "Test Husband Corrected");
        amend.put("sectionA", corrected);
        JsonNode amended = call(post("/api/radiology/form-f/" + form + "/amend"), sonologist, amend, status().isOk());
        assertThat(amended.get("relativeName").asText()).isEqualTo("Test Husband Corrected");
        assertThat(amended.get("amendmentCount").asInt()).isEqualTo(1);
        assertThat(amended.get("amendments").get(0).get("previous").get("sectionA").get("relativeName").asText()).isEqualTo("Test Husband");
        assertThat(amended.get("serialNumber").asText()).isEqualTo(serial);
        assertThat(audits("FORM_F_AMENDED", form)).isEqualTo(1);
        // A finished Form F must stay complete
        Map<String, Object> emptied = sectionA(lmp);
        emptied.put("phone", "");
        amend.put("sectionA", emptied);
        call(post("/api/radiology/form-f/" + form + "/amend"), sonologist, amend, status().isBadRequest());

        // Now the report can be signed; prints are audited
        call(post("/api/radiology/orders/" + order + "/sign"), otherDoctor, report, status().isForbidden());
        call(post("/api/radiology/orders/" + order + "/sign"), sonologist, report, status().isOk());
        call(get("/api/radiology/form-f/" + form + "/print"), admin, null, status().isOk());
        assertThat(audits("FORM_F_PRINTED", form)).isEqualTo(1);
        call(get("/api/radiology/form-f/" + form), lab, null, status().isForbidden());

        // Another hospital cannot see or touch it
        Cookie otherAdmin = login("admin@hospital-b.demo");
        Cookie doctorB = login("doctor@hospital-b.demo");
        call(get("/api/radiology/form-f/" + form), otherAdmin, null, status().isNotFound());
        call(get("/api/radiology/form-f/" + form + "/print"), doctorB, null, status().isNotFound());
        call(post("/api/radiology/form-f/" + form + "/amend"), doctorB, amend, status().isNotFound());

        // The monthly report lists it; CSV for the Appropriate Authority; admin and doctors only
        String month = YearMonth.now(IST).toString();
        JsonNode monthly = call(get("/api/radiology/form-f/monthly?month=" + month), admin, null, status().isOk());
        assertThat(monthly.toString()).contains(serial);
        assertThat(monthly.get("dueBy").asText()).isEqualTo(YearMonth.now(IST).plusMonths(1).atDay(5).toString());
        call(get("/api/radiology/form-f/monthly?month=" + month), reception, null, status().isForbidden());
        call(get("/api/radiology/form-f/monthly?month=" + month), lab, null, status().isForbidden());
        call(get("/api/radiology/form-f/monthly?month=26-11"), admin, null, status().isBadRequest());
        String csv = mvc.perform(get("/api/radiology/form-f/monthly.csv?month=" + month).cookie(sonologist))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("Serial no.").contains(serial).contains("Test Husband Corrected");
        JsonNode monthlyB = call(get("/api/radiology/form-f/monthly?month=" + month), otherAdmin, null, status().isOk());
        assertThat(monthlyB.get("rows")).isEmpty();
        JsonNode st = call(get("/api/radiology/form-f/monthly-status"), admin, null, status().isOk());
        assertThat(st.get("month").asText()).isEqualTo(YearMonth.now(IST).minusMonths(1).toString());
        // The current month cannot be marked sent before it ends
        call(post("/api/radiology/form-f/monthly/" + month + "/sent"), admin,
                Map.of("sentOn", LocalDate.now(IST).toString()), status().isBadRequest());
    }

    @Test
    void formFSerialNumbersAreUniqueWhenRecordedTogether() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        LocalDate lmp = LocalDate.now(IST).minusWeeks(12);
        List<String> forms = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String form = bookNtScan(reception)[1];
            call(put("/api/radiology/form-f/" + form + "/section-a"), reception, sectionA(lmp), status().isOk());
            forms.add(form);
        }
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (String form : forms) {
                results.add(pool.submit(() -> call(post("/api/radiology/form-f/" + form + "/declaration"), reception,
                        consent(Instant.now().minus(1, ChronoUnit.MINUTES)), status().isOk()).get("serialNumber").asText()));
            }
            Set<String> serials = new HashSet<>();
            for (Future<String> f : results) serials.add(f.get());
            assertThat(serials).hasSize(6);
        } finally {
            pool.shutdown();
        }
    }
}
