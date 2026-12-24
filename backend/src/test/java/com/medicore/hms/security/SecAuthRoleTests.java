package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.medicore.hms.demo.DemoDataSeeder;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * sec-auth: limits between roles inside one hospital. Each test asserts the SAFE behaviour, so a failing
 * test is a confirmed finding.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecAuthRoleTests extends SecAuthTestSupport {

    /**
     * Finding (High): one receptionist, with nobody else involved, turns a discharged and fully paid self-pay stay
     * into an "insurance" stay, marks the insurer's approval herself, and then hands herself the patient's whole
     * deposit as a cash refund. No insurer exists and no admin or cashier approves any step.
     */
    @Test
    void aReceptionistAloneCannotInventAnInsurerApprovalAndRefundTheDepositInCash() throws Exception {
        Cookie admin = demo("admin@patilhospital.demo");
        String[] rec = newStaff(admin, "RECEPTIONIST"); // a fresh desk, so the cash day is open
        Cookie desk = session(rec[1], TEMP_PASSWORD);
        UUID h = hospitalId("PHC");
        List<UUID> candidates = jdbc.queryForList("""
                SELECT a.id FROM admissions a
                WHERE a.hospital_id = ? AND a.status = 'DISCHARGED'
                  AND NOT EXISTS (SELECT 1 FROM admission_payers ap WHERE ap.admission_id = a.id)
                  AND NOT EXISTS (SELECT 1 FROM claims c WHERE c.admission_id = a.id)
                  AND NOT EXISTS (SELECT 1 FROM ipd_payments r WHERE r.admission_id = a.id AND r.kind = 'REFUND')
                  AND (SELECT COALESCE(sum(amount), 0) FROM ipd_payments p WHERE p.admission_id = a.id
                       AND p.kind IN ('DEPOSIT', 'PAYMENT')) > 1000
                ORDER BY a.discharged_at DESC LIMIT 1
                """, UUID.class, h);
        assertThat(candidates).as("a discharged, paid, self-pay stay in the demo data").isNotEmpty();
        String adm = candidates.get(0).toString();

        JsonNode before = call(get("/api/ipd/admissions/" + adm), desk, null).body().get("bill");
        BigDecimal total = before.get("total").decimalValue();
        BigDecimal paid = before.get("paid").decimalValue();

        // Any refused step stops the scheme, which is the safe outcome.
        if (call(put("/api/claims/admissions/" + adm + "/payer"), desk,
                Map.of("payerType", "INSURANCE", "cardNumber", "POL-SECAUTH", "insurerName", "Nobody Insurance")).status() >= 400) {
            return;
        }
        String claim = call(get("/api/claims/admissions/" + adm + "/payer"), desk, null).body().get("claim").get("id").asText();
        for (Map<String, Object> step : List.<Map<String, Object>>of(
                Map.of("action", "SUBMIT_PREAUTH", "amount", total),
                Map.of("action", "APPROVE_PREAUTH", "amount", total))) {
            if (call(post("/api/claims/" + claim + "/actions"), desk, step).status() >= 400) return;
        }
        for (String doc : List.of("ID_CARD", "SCHEME_CARD", "DISCHARGE_SUMMARY", "FINAL_BILL", "INVESTIGATIONS")) {
            call(put("/api/claims/" + claim + "/documents/" + doc), desk, Map.of("received", true));
        }
        if (call(post("/api/claims/" + claim + "/actions"), desk, Map.of("action", "SUBMIT_CLAIM", "amount", total)).status() >= 400) return;
        if (call(post("/api/claims/" + claim + "/actions"), desk, Map.of("action", "APPROVE_CLAIM", "amount", total)).status() >= 400) return;

        BigDecimal owed = call(get("/api/ipd/admissions/" + adm), desk, null).body().get("bill").get("balance").decimalValue().negate();
        Answer refund = call(post("/api/ipd/admissions/" + adm + "/payments"), desk, Map.of("kind", "REFUND",
                "amount", owed, "mode", "CASH", "idempotencyKey", "secauth-" + UUID.randomUUID()));
        assertThat(refund.status())
                .as("cash refund of Rs %s (patient had paid Rs %s on a Rs %s bill) after the receptionist 'approved' "
                        + "an insurance claim herself; answer was %s", owed, paid, total, refund.raw().length() > 120
                        ? refund.raw().substring(0, 120) : refund.raw())
                .isGreaterThanOrEqualTo(400);
    }

    /**
     * Finding (Medium): clinical notes are "for doctors only", but the admin can reset any doctor's password to one
     * the admin chooses, sign in as that doctor and read (or amend and sign) every consultation in the hospital.
     */
    @Test
    void anAdminCannotTakeOverADoctorAccountToReadClinicalNotes() throws Exception {
        Cookie admin = demo("admin@patilhospital.demo");
        UUID h = hospitalId("PHC");
        assertThat(call(get("/api/consultations/" + anyFinalized(h)), admin, null).status()).isEqualTo(403); // the promise
        UUID doctorUser = userId("dr.somani@patilhospital.demo");
        Answer reset = call(post("/api/staff/" + doctorUser + "/password"), admin, Map.of("newPassword", TEMP_PASSWORD));
        try {
            int read = 0;
            if (reset.status() == 200) {
                Cookie asDoctor = session("dr.somani@patilhospital.demo", TEMP_PASSWORD);
                read = call(get("/api/consultations/" + anyFinalized(h)), asDoctor, null).status();
            }
            assertThat(read).as("admin reset the doctor's password (%s) and read a consultation as the doctor (%s)",
                    reset.status(), read).isNotEqualTo(200);
        } finally {
            if (reset.status() == 200) {
                call(post("/api/staff/" + doctorUser + "/password"), admin, Map.of("newPassword", DemoDataSeeder.DEMO_PASSWORD));
                // Put the demo doctor back as it was: no forced change at next sign-in.
                jdbc.update("UPDATE user_accounts SET must_change_password = false WHERE id = ?", doctorUser);
            }
        }
    }

    /**
     * Finding (Low): every role, including lab technician and pharmacist, can list any patient's whole visit
     * history and the day's OPD queue with names, mobile numbers, doctors and visit notes.
     */
    @Test
    void labAndPharmacyCannotListAPatientsVisitHistory() throws Exception {
        UUID h = hospitalId("PHC");
        UUID patient = jdbc.queryForObject(
                "SELECT patient_id FROM appointments WHERE hospital_id = ? GROUP BY patient_id ORDER BY count(*) DESC LIMIT 1",
                UUID.class, h);
        for (String who : List.of("lab@patilhospital.demo", "pharmacy@patilhospital.demo")) {
            Answer a = call(get("/api/appointments?patientId=" + patient), demo(who), null);
            assertThat(a.status()).as(who + " listing one patient's visits (got %s items)",
                    a.body() == null ? 0 : a.body().size()).isEqualTo(403);
        }
    }

    private UUID anyFinalized(UUID h) {
        return jdbc.queryForObject("SELECT id FROM consultations WHERE hospital_id = ? AND status = 'FINALIZED' LIMIT 1",
                UUID.class, h);
    }
}
