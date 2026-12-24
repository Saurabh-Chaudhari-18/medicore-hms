package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.demo.DemoDataSeeder;
import com.medicore.hms.pharmacy.Gst;
import com.medicore.hms.tenant.HospitalController;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The rules that protect the hospital's money: claims, insurer payments, GST, closed cash days, tenancy and roles. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class MoneyTests {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    // ------------------------------------------------------------------ helpers

    private Cookie login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", DemoDataSeeder.DEMO_PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("MC_SESSION");
    }

    private JsonNode call(MockHttpServletRequestBuilder request, Cookie session, Object body, ResultMatcher expected)
            throws Exception {
        request.cookie(session);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        String response = mvc.perform(request).andExpect(expected).andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? json.createObjectNode() : json.readTree(response);
    }

    private String newPatient(Cookie reception) throws Exception {
        String phone = "7" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
        JsonNode p = call(post("/api/patients"), reception, Map.of("firstName", "Claim", "lastName", "Test" + phone.substring(5),
                "gender", "FEMALE", "dateOfBirth", "1988-02-11", "phone", phone), status().isCreated());
        return p.get("id").asText();
    }

    private String doctorId(Cookie reception) throws Exception {
        for (JsonNode d : call(get("/api/doctors"), reception, null, status().isOk())) {
            if (d.get("fullName").asText().equals("Dr. Sharad Patil")) return d.get("id").asText();
        }
        throw new AssertionError("Doctor not found");
    }

    /** A free bed in a general ward, so the bill stays small and predictable. */
    private String freeGeneralBed(Cookie reception) throws Exception {
        JsonNode board = call(get("/api/ipd/board"), reception, null, status().isOk());
        for (String type : List.of("GENERAL", "SEMI_PRIVATE", "PRIVATE", "ICU")) {
            for (JsonNode ward : board.get("wards")) {
                if (!ward.get("wardType").asText().equals(type)) continue;
                for (JsonNode bed : ward.get("beds")) {
                    if (bed.get("status").asText().equals("FREE")) return bed.get("bedId").asText();
                }
            }
        }
        throw new AssertionError("No free bed");
    }

    private JsonNode admit(Cookie reception, Map<String, Object> payer, Integer deposit) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("patientId", newPatient(reception), "doctorId", doctorId(reception),
                "bedId", freeGeneralBed(reception), "reason", "Fever with vomiting"));
        if (payer != null) body.put("payer", payer);
        if (deposit != null) {
            body.put("deposit", Map.of("amount", deposit, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()));
        }
        return call(post("/api/ipd/admissions"), reception, body, status().isCreated());
    }

    private void discharge(Cookie doctor, Cookie nurse, JsonNode admission) throws Exception {
        String id = admission.get("admission").get("id").asText();
        call(post("/api/ipd/admissions/" + id + "/discharge"), doctor, Map.of("finalDiagnosis", "Acute gastroenteritis",
                "courseInHospital", "IV fluids.", "dischargeAdvice", "ORS.", "conditionAtDischarge", "Stable"), status().isOk());
        call(put("/api/ipd/beds/" + admission.get("bedId").asText() + "/status"), nurse, Map.of("status", "FREE"), status().isOk());
    }

    private JsonNode act(Cookie who, String claimId, Map<String, Object> body, ResultMatcher expected) throws Exception {
        return call(post("/api/claims/" + claimId + "/actions"), who, body, expected);
    }

    private JsonNode bill(Cookie cashier, String admissionId) throws Exception {
        return call(get("/api/ipd/admissions/" + admissionId), cashier, null, status().isOk()).get("bill");
    }

    private static Map<String, Object> step(String action, Object... kv) {
        Map<String, Object> m = new HashMap<>();
        m.put("action", action);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static BigDecimal dec(JsonNode n) {
        return n.decimalValue().setScale(2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ GST

    @Test
    void gstWorkedBackFromMrpAddsUpToThePaisa() {
        for (String rate : List.of("0", "5", "12", "18")) {
            for (int paise = 0; paise <= 250_000; paise += 37) {
                BigDecimal amount = BigDecimal.valueOf(paise, 2);
                Gst.Split s = Gst.fromInclusive(amount, new BigDecimal(rate));
                assertThat(s.taxableValue().add(s.cgst()).add(s.sgst())).isEqualByComparingTo(amount);
                assertThat(s.cgst()).isEqualByComparingTo(s.sgst());
                assertThat(s.taxableValue().signum()).isGreaterThanOrEqualTo(0);
                // The tax is within a paisa of the exact figure on the taxable value.
                BigDecimal exactTax = s.taxableValue().multiply(new BigDecimal(rate)).divide(BigDecimal.valueOf(100));
                assertThat(s.tax().subtract(exactTax).abs()).isLessThanOrEqualTo(new BigDecimal("0.02"));
            }
        }
        // ₹112 at 12%: taxable ₹100, CGST ₹6, SGST ₹6. ₹105 at 5%: ₹100 + ₹2.50 + ₹2.50.
        Gst.Split twelve = Gst.fromInclusive(new BigDecimal("112.00"), new BigDecimal("12"));
        assertThat(twelve.taxableValue()).isEqualByComparingTo("100.00");
        assertThat(twelve.cgst()).isEqualByComparingTo("6.00");
        Gst.Split five = Gst.fromInclusive(new BigDecimal("105.00"), new BigDecimal("5"));
        assertThat(five.cgst()).isEqualByComparingTo("2.50");
        assertThatThrownBy(() -> Gst.fromInclusive(new BigDecimal("10"), new BigDecimal("7"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Gst.fromInclusive(new BigDecimal("-1"), new BigDecimal("5"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void counterBillCarriesGstAndWardIssueDoesNot() throws Exception {
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");

        // Pick a medicine in stock and set its rate to 12% for this test.
        JsonNode stock = call(get("/api/pharmacy/stock"), pharmacist, null, status().isOk());
        String medicineId = null;
        for (JsonNode s : stock) {
            if (s.get("onHand").asInt() > 50 && s.get("form").asText().equals("TABLET")) { medicineId = s.get("medicineId").asText(); break; }
        }
        assertThat(medicineId).isNotNull();
        call(put("/api/pharmacy/tax-rates/" + medicineId), pharmacist, Map.of("hsnCode", "3004", "gstRate", 7), status().isBadRequest());
        call(put("/api/pharmacy/tax-rates/" + medicineId), pharmacist, Map.of("hsnCode", "30A4", "gstRate", 12), status().isBadRequest());
        call(put("/api/pharmacy/tax-rates/" + medicineId), reception, Map.of("hsnCode", "3004", "gstRate", 12), status().isForbidden());
        JsonNode rate = call(put("/api/pharmacy/tax-rates/" + medicineId), pharmacist, Map.of("hsnCode", "30049099", "gstRate", 12), status().isOk());
        assertThat(rate.get("sample").asBoolean()).isFalse();

        JsonNode sale = call(post("/api/pharmacy/sales"), pharmacist, Map.of("customerName", "Walk-in GST test",
                "lines", List.of(Map.of("medicineId", medicineId, "quantity", 7)), "paymentMode", "CASH",
                "idempotencyKey", UUID.randomUUID().toString()), status().isCreated());
        BigDecimal taxable = BigDecimal.ZERO, cgst = BigDecimal.ZERO, sgst = BigDecimal.ZERO;
        for (JsonNode l : sale.get("lines")) {
            assertThat(l.get("hsnCode").asText()).isEqualTo("30049099");
            assertThat(dec(l.get("gstRate"))).isEqualByComparingTo("12");
            assertThat(dec(l.get("taxableValue")).add(dec(l.get("cgst"))).add(dec(l.get("sgst")))).isEqualByComparingTo(dec(l.get("amount")));
            taxable = taxable.add(dec(l.get("taxableValue")));
            cgst = cgst.add(dec(l.get("cgst")));
            sgst = sgst.add(dec(l.get("sgst")));
        }
        assertThat(dec(sale.get("taxableValue"))).isEqualByComparingTo(taxable);
        assertThat(taxable.add(cgst).add(sgst)).isEqualByComparingTo(dec(sale.get("total")));

        // Medicines issued to an inpatient are part of the treatment bill: no separate GST figures.
        JsonNode admission = admit(reception, null, null);
        String admissionId = admission.get("admission").get("id").asText();
        JsonNode issue = call(post("/api/pharmacy/sales"), pharmacist, Map.of("admissionId", admissionId,
                "lines", List.of(Map.of("medicineId", medicineId, "quantity", 2)), "idempotencyKey", UUID.randomUUID().toString()),
                status().isCreated());
        assertThat(issue.get("chargedToAdmission").asBoolean()).isTrue();
        assertThat(issue.get("taxableValue").isNull()).isTrue();
        assertThat(issue.get("lines").get(0).get("cgst").isNull()).isTrue();
        discharge(doctor, nurse, admission);

        // GSTIN on the hospital profile: admin only, and it must be a real-looking number with the right check character.
        call(put("/api/hospital"), admin, Map.of("gstin", "27AAAAA0000A1Z9"), status().isBadRequest());
        call(put("/api/hospital"), reception, Map.of("gstin", "27AAAAA0000A1Z2"), status().isForbidden());
        JsonNode hospital = call(get("/api/hospital"), admin, null, status().isOk());
        JsonNode saved = call(put("/api/hospital"), admin, Map.of("address", hospital.get("address").asText(),
                "phone", hospital.get("phone").asText(), "gstin", "27aaaaa0000a1z2"), status().isOk());
        assertThat(saved.get("gstin").asText()).isEqualTo("27AAAAA0000A1Z2");
        assertThat(HospitalController.validGstin("27AAPFU0939F1ZV")).isTrue();
    }

    // ------------------------------------------------------------------ scheme claim, end to end

    @Test
    void schemeClaimMovesOnlyInOrderAndSettlesTheBill() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie otherHospital = login("admin@hospital-b.demo");

        // A scheme needs the card number.
        Map<String, Object> noCard = Map.of("payerType", "MJPJAY");
        Map<String, Object> admitBody = new HashMap<>(Map.of("patientId", newPatient(reception), "doctorId", doctorId(reception),
                "bedId", freeGeneralBed(reception), "reason", "Loose motions", "payer", noCard));
        call(post("/api/ipd/admissions"), reception, admitBody, status().isBadRequest());

        // Admitted under MJPJAY with a deposit taken before the card was checked. A draft claim opens by itself.
        JsonNode admission = admit(reception, Map.of("payerType", "MJPJAY", "cardNumber", "MJ27001122R",
                "contactName", "Arogyamitra desk", "contactPhone", "9850012345"), 2000);
        String admissionId = admission.get("admission").get("id").asText();
        JsonNode payer = call(get("/api/claims/admissions/" + admissionId + "/payer"), reception, null, status().isOk());
        assertThat(payer.get("payerType").asText()).isEqualTo("MJPJAY");
        String claimId = payer.get("claim").get("id").asText();
        assertThat(payer.get("claim").get("status").asText()).isEqualTo("DRAFT");
        // Cashless: nothing for the patient to pay, the deposit is an advance.
        JsonNode b = bill(cashier, admissionId);
        assertThat(dec(b.get("payer").get("patientShare"))).isEqualByComparingTo("0");
        assertThat(dec(b.get("balance"))).isEqualByComparingTo("-2000");

        // Out of order: the claim cannot be approved or paid as a draft; pre-auth needs a package.
        act(cashier, claimId, step("APPROVE_CLAIM", "amount", 100), status().isConflict());
        act(cashier, claimId, step("RECORD_PAYMENT", "amount", 100, "reference", "X", "date", LocalDate.now().toString()), status().isConflict());
        act(cashier, claimId, step("SUBMIT_PREAUTH"), status().isBadRequest());

        JsonNode packages = call(get("/api/claims/packages?scheme=MJPJAY"), reception, null, status().isOk());
        String packageId = packages.get(0).get("id").asText();
        BigDecimal packageAmount = dec(packages.get(0).get("amount"));
        JsonNode pmjayPackage = call(get("/api/claims/packages?scheme=PMJAY"), reception, null, status().isOk()).get(0);
        call(put("/api/claims/" + claimId), reception, Map.of("packageIds", List.of(pmjayPackage.get("id").asText())), status().isBadRequest());
        JsonNode draft = call(put("/api/claims/" + claimId), reception, Map.of("packageIds", List.of(packageId)), status().isOk());
        assertThat(dec(draft.get("claim").get("claimedAmount"))).isEqualByComparingTo(packageAmount);
        // A scheme pays the package rate: asking for more is refused, and amounts cannot be negative.
        call(put("/api/claims/" + claimId), reception, Map.of("claimedAmount", packageAmount.add(BigDecimal.ONE)), status().isBadRequest());
        call(put("/api/claims/" + claimId), reception, Map.of("claimedAmount", -5), status().isBadRequest());

        act(reception, claimId, step("SUBMIT_PREAUTH", "reference", "MJ-REQ-1"), status().isOk());
        act(reception, claimId, step("SUBMIT_PREAUTH"), status().isConflict());
        act(reception, claimId, step("APPROVE_PREAUTH", "amount", packageAmount.add(BigDecimal.TEN)), status().isBadRequest());
        JsonNode approvedPreauth = act(reception, claimId, step("APPROVE_PREAUTH", "amount", packageAmount, "reference", "PA2601"), status().isOk());
        assertThat(approvedPreauth.get("claim").get("status").asText()).isEqualTo("PREAUTH_APPROVED");

        // The payer cannot be changed while the claim is with the scheme.
        call(put("/api/claims/admissions/" + admissionId + "/payer"), reception, Map.of("payerType", "SELF"), status().isConflict());
        // A claim goes in after discharge, with every document.
        act(cashier, claimId, step("SUBMIT_CLAIM"), status().isBadRequest());
        discharge(doctor, nurse, admission);
        act(cashier, claimId, step("SUBMIT_CLAIM"), status().isBadRequest());
        for (String key : List.of("ID_CARD", "SCHEME_CARD", "DISCHARGE_SUMMARY", "FINAL_BILL", "INVESTIGATIONS")) {
            call(put("/api/claims/" + claimId + "/documents/" + key), cashier, Map.of("received", true), status().isOk());
        }
        // Discharged with the claim unpaid: the deposit goes back, the scheme pays later.
        JsonNode refund = call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier,
                Map.of("kind", "REFUND", "amount", 2000, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isOk());
        assertThat(dec(refund.get("bill").get("balance"))).isEqualByComparingTo("0");

        act(cashier, claimId, step("SUBMIT_CLAIM"), status().isOk());
        // Approved with a deduction: the reason is required, and approval cannot exceed the claim.
        BigDecimal approved = packageAmount.subtract(new BigDecimal("500"));
        act(cashier, claimId, step("APPROVE_CLAIM", "amount", packageAmount.add(BigDecimal.ONE)), status().isBadRequest());
        act(cashier, claimId, step("APPROVE_CLAIM", "amount", approved), status().isBadRequest());
        JsonNode ok = act(cashier, claimId, step("APPROVE_CLAIM", "amount", approved, "note", "Photo not uploaded"), status().isOk());
        assertThat(dec(ok.get("deductionAmount"))).isEqualByComparingTo("500");

        // Payment: not more than approved, not in the future, with a UTR.
        String today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();
        act(cashier, claimId, step("RECORD_PAYMENT", "amount", approved.add(BigDecimal.ONE), "reference", "SBIN1", "date", today), status().isBadRequest());
        act(cashier, claimId, step("RECORD_PAYMENT", "amount", approved, "reference", "SBIN1",
                "date", LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(2).toString()), status().isBadRequest());
        act(cashier, claimId, step("RECORD_PAYMENT", "amount", approved, "date", today), status().isBadRequest());
        JsonNode paid = act(cashier, claimId, step("RECORD_PAYMENT", "amount", approved, "reference", "SBINR52345678", "date", today), status().isOk());
        assertThat(paid.get("claim").get("status").asText()).isEqualTo("PAID");
        assertThat(paid.get("paymentReceipt").asText()).startsWith("RCP/");
        assertThat(paid.get("events")).hasSizeGreaterThanOrEqualTo(6);

        // The scheme's money is on the bill against the payer, and the patient still owes nothing.
        JsonNode settled = bill(cashier, admissionId);
        assertThat(dec(settled.get("payer").get("payerPaid"))).isEqualByComparingTo(approved);
        assertThat(dec(settled.get("payer").get("payerBalance"))).isEqualByComparingTo("0");
        assertThat(dec(settled.get("balance"))).isEqualByComparingTo("0");
        boolean insurerLine = false;
        for (JsonNode p : settled.get("payments")) {
            if (p.get("kind").asText().equals("INSURER")) {
                insurerLine = true;
                assertThat(p.get("mode").asText()).isEqualTo("BANK");
            }
        }
        assertThat(insurerLine).isTrue();
        // Nothing follows a paid claim, and the payer's settlement cannot be entered as a patient payment.
        act(cashier, claimId, step("REJECT_CLAIM", "note", "x"), status().isConflict());
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier,
                Map.of("kind", "INSURER", "amount", 10, "mode", "BANK", "idempotencyKey", UUID.randomUUID().toString()), status().isBadRequest());

        // Tenancy and roles.
        call(get("/api/claims/" + claimId), otherHospital, null, status().isNotFound());
        act(otherHospital, claimId, step("REJECT_CLAIM", "note", "x"), status().isNotFound());
        call(get("/api/claims/admissions/" + admissionId + "/payer"), otherHospital, null, status().isNotFound());
        call(put("/api/claims/admissions/" + admissionId + "/payer"), otherHospital, Map.of("payerType", "SELF"), status().isNotFound());
        call(get("/api/claims"), nurse, null, status().isForbidden());
        call(get("/api/claims"), doctor, null, status().isForbidden());
        call(get("/api/claims/" + claimId), login("pharmacy@patilhospital.demo"), null, status().isForbidden());
        JsonNode board = call(get("/api/claims?payer=MJPJAY&status=PAID"), admin, null, status().isOk());
        assertThat(board.toString()).contains(claimId);
        for (JsonNode c : board.get("claims")) {
            assertThat(c.get("payerType").asText()).isEqualTo("MJPJAY");
            assertThat(c.get("status").asText()).isEqualTo("PAID");
        }
        assertThat(call(get("/api/claims"), otherHospital, null, status().isOk()).toString()).doesNotContain(claimId);
        JsonNode summary = call(get("/api/claims/summary"), admin, null, status().isOk());
        assertThat(summary.get("pendingCount").asInt()).isGreaterThanOrEqualTo(0);
    }

    // ------------------------------------------------------------------ insurance: patient's share and refunds

    @Test
    void insurancePatientPaysTheDifferenceAndRefundWaitsForTheFinalFigure() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");

        call(post("/api/ipd/admissions"), reception, new HashMap<>(Map.of("patientId", newPatient(reception),
                "doctorId", doctorId(reception), "bedId", freeGeneralBed(reception), "reason", "x",
                "payer", Map.of("payerType", "INSURANCE", "cardNumber", "P-1"))), status().isBadRequest());
        JsonNode admission = admit(reception, Map.of("payerType", "INSURANCE", "cardNumber", "31000/48/2611111",
                "insurerName", "Star Health and Allied Insurance", "tpaName", "Medi Assist TPA"), 50000);
        String admissionId = admission.get("admission").get("id").asText();
        String claimId = call(get("/api/claims/admissions/" + admissionId + "/payer"), cashier, null, status().isOk())
                .get("claim").get("id").asText();
        BigDecimal total = dec(bill(cashier, admissionId).get("total"));
        assertThat(total).isPositive();

        BigDecimal ask = total.subtract(BigDecimal.ONE);
        call(put("/api/claims/" + claimId), cashier, Map.of("claimedAmount", ask), status().isOk());
        act(cashier, claimId, step("SUBMIT_PREAUTH"), status().isOk());
        BigDecimal preauth = total.divide(BigDecimal.valueOf(2), 2, RoundingMode.DOWN);
        act(cashier, claimId, step("APPROVE_PREAUTH", "amount", preauth), status().isOk());
        JsonNode b = bill(cashier, admissionId);
        assertThat(dec(b.get("payer").get("covered"))).isEqualByComparingTo(preauth);
        assertThat(dec(b.get("payer").get("patientShare"))).isEqualByComparingTo(total.subtract(preauth));
        assertThat(b.get("payer").get("amountFinal").asBoolean()).isFalse();

        discharge(doctor, nurse, admission);
        // The deposit is more than the patient's share, but the insurer has not decided: no refund yet.
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier,
                Map.of("kind", "REFUND", "amount", 100, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isBadRequest());
        for (String key : List.of("ID_CARD", "SCHEME_CARD", "DISCHARGE_SUMMARY", "FINAL_BILL", "INVESTIGATIONS")) {
            call(put("/api/claims/" + claimId + "/documents/" + key), cashier, Map.of("received", true), status().isOk());
        }
        total = dec(bill(cashier, admissionId).get("total"));
        // An insurer pays at most the bill.
        act(cashier, claimId, step("SUBMIT_CLAIM", "amount", total.add(BigDecimal.ONE)), status().isBadRequest());
        act(cashier, claimId, step("SUBMIT_CLAIM", "amount", total), status().isOk());
        BigDecimal approved = preauth;
        act(cashier, claimId, step("APPROVE_CLAIM", "amount", approved, "note", "Non-payable items"), status().isOk());

        b = bill(cashier, admissionId);
        BigDecimal share = total.subtract(approved);
        assertThat(dec(b.get("payer").get("patientShare"))).isEqualByComparingTo(share);
        BigDecimal owed = new BigDecimal("50000").subtract(share);
        assertThat(dec(b.get("balance"))).isEqualByComparingTo(owed.negate());
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), admin,
                Map.of("kind", "REFUND", "amount", owed.add(BigDecimal.ONE), "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()),
                status().isBadRequest());
        // The cashier recorded the insurer's approval, so a second person gives the refund; reception never does.
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier,
                Map.of("kind", "REFUND", "amount", owed, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isForbidden());
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), reception,
                Map.of("kind", "REFUND", "amount", owed, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isForbidden());
        JsonNode refunded = call(post("/api/ipd/admissions/" + admissionId + "/payments"), admin,
                Map.of("kind", "REFUND", "amount", owed, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isOk());
        assertThat(dec(refunded.get("bill").get("balance"))).isEqualByComparingTo("0");

        // The insurer pays 90% (TDS): a reason is needed; the patient's balance does not move.
        BigDecimal received = approved.multiply(new BigDecimal("0.9")).setScale(2, RoundingMode.HALF_UP);
        String today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();
        act(cashier, claimId, step("RECORD_PAYMENT", "amount", received, "reference", "HDFC1", "date", today), status().isBadRequest());
        act(cashier, claimId, step("RECORD_PAYMENT", "amount", received, "reference", "HDFC1", "date", today, "note", "TDS 10%"), status().isOk());
        b = bill(cashier, admissionId);
        assertThat(dec(b.get("balance"))).isEqualByComparingTo("0");
        assertThat(dec(b.get("payer").get("payerPaid"))).isEqualByComparingTo(received);
        assertThat(dec(b.get("payer").get("shortPaid"))).isEqualByComparingTo(approved.subtract(received));
    }

    @Test
    void payerChangesAndPackagesFollowTheRules() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");

        // Self pay at admission, scheme found later: a draft opens; back to self pay: the draft goes.
        JsonNode admission = admit(reception, null, null);
        String admissionId = admission.get("admission").get("id").asText();
        assertThat(bill(cashier, admissionId).get("payer").get("payerType").asText()).isEqualTo("SELF");
        JsonNode set = call(put("/api/claims/admissions/" + admissionId + "/payer"), reception,
                Map.of("payerType", "PMJAY", "cardNumber", "PMJ412345678"), status().isOk());
        assertThat(set.get("claim").get("status").asText()).isEqualTo("DRAFT");
        call(post("/api/claims"), reception, Map.of("admissionId", admissionId), status().isConflict());
        call(put("/api/claims/admissions/" + admissionId + "/payer"), doctor, Map.of("payerType", "SELF"), status().isForbidden());
        JsonNode self = call(put("/api/claims/admissions/" + admissionId + "/payer"), reception, Map.of("payerType", "SELF"), status().isOk());
        assertThat(self.get("claim").isNull()).isTrue();
        call(post("/api/claims"), reception, Map.of("admissionId", admissionId), status().isBadRequest());
        call(put("/api/claims/admissions/" + admissionId + "/payer"), reception,
                Map.of("payerType", "CORPORATE", "cardNumber", "EMP-1", "contactPhone", "12345"), status().isBadRequest());
        discharge(doctor, nurse, admission);

        // Packages: admin edits, others read; a code is unique per scheme; the amount must be positive.
        String code = "T" + ThreadLocalRandom.current().nextInt(100000, 999999);
        Map<String, Object> pkg = new HashMap<>(Map.of("scheme", "MJPJAY", "code", code, "name", "Test package", "amount", 12000));
        call(post("/api/claims/packages"), cashier, pkg, status().isForbidden());
        JsonNode created = call(post("/api/claims/packages"), admin, pkg, status().isCreated());
        assertThat(created.get("sample").asBoolean()).isFalse();
        call(post("/api/claims/packages"), admin, pkg, status().isConflict());
        pkg.put("amount", -1);
        call(post("/api/claims/packages"), admin, pkg, status().isBadRequest());
        pkg.put("amount", 13000);
        pkg.put("active", false);
        call(put("/api/claims/packages/" + created.get("id").asText()), admin, pkg, status().isOk());
        assertThat(call(get("/api/claims/packages?scheme=MJPJAY"), reception, null, status().isOk()).toString()).doesNotContain(code);
        call(put("/api/claims/packages/" + created.get("id").asText()), login("admin@hospital-b.demo"), pkg, status().isNotFound());
    }

    // ------------------------------------------------------------------ day-end cash

    @Test
    void closedDayRefusesPaymentsUntilTheAdminReopensIt() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        // A cashier of our own, so closing the day does not get in the way of other tests.
        String email = "cash" + ThreadLocalRandom.current().nextInt(1000000, 9999999) + "@patilhospital.demo";
        call(post("/api/staff"), admin, Map.of("fullName", "Test Cashier", "email", email, "role", "CASHIER",
                "password", DemoDataSeeder.DEMO_PASSWORD), status().isCreated());
        Cookie cashier = login(email);

        JsonNode admission = admit(reception, null, null);
        String admissionId = admission.get("admission").get("id").asText();
        String key = UUID.randomUUID().toString();
        Map<String, Object> deposit = Map.of("kind", "DEPOSIT", "amount", 1500, "mode", "CASH", "idempotencyKey", key);
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier, deposit, status().isOk());
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier,
                Map.of("kind", "DEPOSIT", "amount", 700, "mode", "UPI", "reference", "UTR1", "idempotencyKey", UUID.randomUUID().toString()),
                status().isOk());

        JsonNode day = call(get("/api/cash/day"), cashier, null, status().isOk());
        assertThat(dec(day.get("cashIn"))).isEqualByComparingTo("1500");
        assertThat(dec(day.get("upiTotal"))).isEqualByComparingTo("700");
        assertThat(day.get("canClose").asBoolean()).isTrue();
        String today = day.get("date").asText();

        // Counted cash differs from 500 float + 1500: a reason is required. Negative figures are refused.
        call(post("/api/cash/close"), cashier, Map.of("date", today, "openingFloat", 500, "countedCash", 1990), status().isBadRequest());
        call(post("/api/cash/close"), cashier, Map.of("date", today, "openingFloat", -1, "countedCash", 1990), status().isBadRequest());
        call(post("/api/cash/close"), cashier, Map.of("date", LocalDate.parse(today).plusDays(1).toString(), "openingFloat", 0,
                "countedCash", 0), status().isBadRequest());
        JsonNode closed = call(post("/api/cash/close"), cashier, Map.of("date", today, "openingFloat", 500, "countedCash", 1990,
                "differenceReason", "Short by ₹10"), status().isOk());
        assertThat(dec(closed.get("closed").get("difference"))).isEqualByComparingTo("-10");
        assertThat(dec(closed.get("closed").get("expectedCash"))).isEqualByComparingTo("2000");
        call(post("/api/cash/close"), cashier, Map.of("date", today, "openingFloat", 500, "countedCash", 2000), status().isConflict());

        // After closing: no more payments or refunds by this cashier today; a retried old request is still fine.
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier,
                Map.of("kind", "DEPOSIT", "amount", 100, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isConflict());
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier, deposit, status().isOk());
        // Other staff are not affected.
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), reception,
                Map.of("kind", "DEPOSIT", "amount", 100, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isOk());

        // Only the admin sees everyone and reopens, with a reason.
        String closeId = closed.get("closed").get("id").asText();
        String cashierId = closed.get("userId").asText();
        call(get("/api/cash/overview"), cashier, null, status().isForbidden());
        assertThat(call(get("/api/cash/overview?date=" + today), admin, null, status().isOk()).toString()).contains(cashierId);
        call(get("/api/cash/day?userId=" + cashierId), reception, null, status().isNotFound());
        call(get("/api/cash/day?userId=" + cashierId), login("admin@hospital-b.demo"), null, status().isNotFound());
        call(post("/api/cash/closes/" + closeId + "/reopen"), cashier, Map.of("reason", "x"), status().isForbidden());
        call(post("/api/cash/closes/" + closeId + "/reopen"), admin, Map.of("reason", ""), status().isBadRequest());
        call(post("/api/cash/closes/" + closeId + "/reopen"), login("admin@hospital-b.demo"), Map.of("reason", "x"), status().isNotFound());
        JsonNode reopened = call(post("/api/cash/closes/" + closeId + "/reopen"), admin, Map.of("reason", "Late deposit from ICU attendant"), status().isOk());
        assertThat(reopened.get("closed").isNull()).isTrue();
        assertThat(reopened.get("history").get(0).get("status").asText()).isEqualTo("REOPENED");
        call(post("/api/ipd/admissions/" + admissionId + "/payments"), cashier,
                Map.of("kind", "DEPOSIT", "amount", 100, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isOk());
        call(post("/api/cash/close"), cashier, Map.of("date", today, "openingFloat", 500, "countedCash", 2100), status().isOk());
        assertThat(call(get("/api/audit"), admin, null, status().isOk()).toString()).contains("CASH_DAY_REOPENED");

        call(get("/api/cash/day"), nurse, null, status().isForbidden());
        call(get("/api/cash/day"), doctor, null, status().isForbidden());
        discharge(doctor, nurse, admission);
    }

    // ------------------------------------------------------------------ exports

    @Test
    void accountantFilesAddUpAndStayWithinTheHospital() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        String today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();
        String from = LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(60).toString();

        // A counter sale whose customer name looks like a spreadsheet formula.
        String medicineId = null;
        for (JsonNode st : call(get("/api/pharmacy/stock"), pharmacist, null, status().isOk())) {
            if (st.get("onHand").asInt() > 20) { medicineId = st.get("medicineId").asText(); break; }
        }
        JsonNode sale = call(post("/api/pharmacy/sales"), pharmacist, Map.of("customerName", "=HYPERLINK(1)",
                "lines", List.of(Map.of("medicineId", medicineId, "quantity", 1)), "paymentMode", "UPI",
                "idempotencyKey", UUID.randomUUID().toString()), status().isCreated());

        var res = mvc.perform(get("/api/exports/receipts.csv?from=" + from + "&to=" + today).cookie(cashier))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(res.getContentType()).startsWith("text/csv");
        assertThat(res.getHeader("Content-Disposition")).contains("attachment").contains(".csv");
        String csv = res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFFDate,Time,Receipt / bill no.");
        assertThat(csv).contains(sale.get("saleNumber").asText()).contains("'=HYPERLINK(1)").doesNotContain(",=HYPERLINK");
        assertThat(csv).contains("Claim settlement");
        // The total row equals the sum of the rows.
        BigDecimal sum = BigDecimal.ZERO, total = null;
        for (String line : csv.split("\r\n")) {
            if (line.startsWith("\uFEFF") || line.isBlank()) continue;
            List<String> cells = parseCsvLine(line);
            if (cells.get(0).equals("Total")) total = new BigDecimal(cells.get(8));
            else sum = sum.add(new BigDecimal(cells.get(8)));
        }
        assertThat(total).isEqualByComparingTo(sum);

        String gst = mvc.perform(get("/api/exports/pharmacy-gst.csv?from=" + from + "&to=" + today).cookie(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        for (String line : gst.split("\r\n")) {
            List<String> cells = parseCsvLine(line.replace("\uFEFF", ""));
            if (cells.size() < 9 || cells.get(0).startsWith("GST")) continue;
            // taxable + CGST + SGST = value including GST, on every row
            assertThat(new BigDecimal(cells.get(4)).add(new BigDecimal(cells.get(5))).add(new BigDecimal(cells.get(6))))
                    .isEqualByComparingTo(new BigDecimal(cells.get(8)));
        }
        assertThat(gst).contains("Total");
        mvc.perform(get("/api/exports/claims.csv?from=" + from + "&to=" + today).cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/exports/refunds.csv?from=" + from + "&to=" + today).cookie(admin)).andExpect(status().isOk());

        // Tally XML parses, and every voucher's debits equal its credits.
        String xml = mvc.perform(get("/api/exports/tally-receipts.xml?date=" + today).cookie(cashier))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        var doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var vouchers = doc.getElementsByTagName("VOUCHER");
        assertThat(vouchers.getLength()).isPositive();
        for (int i = 0; i < vouchers.getLength(); i++) {
            var amounts = ((org.w3c.dom.Element) vouchers.item(i)).getElementsByTagName("AMOUNT");
            BigDecimal net = BigDecimal.ZERO;
            for (int k = 0; k < amounts.getLength(); k++) net = net.add(new BigDecimal(amounts.item(k).getTextContent()));
            assertThat(net).isEqualByComparingTo("0");
        }
        assertThat(xml).contains(sale.get("saleNumber").asText());

        // Bad ranges, other roles and another hospital.
        mvc.perform(get("/api/exports/receipts.csv?from=" + today + "&to=" + from).cookie(admin)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/exports/receipts.csv?from=2024-01-01&to=" + today).cookie(admin)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/exports/receipts.csv?from=" + from + "&to=" + today).cookie(login("reception@patilhospital.demo")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/exports/receipts.csv?from=" + from + "&to=" + today).cookie(pharmacist)).andExpect(status().isForbidden());
        String other = mvc.perform(get("/api/exports/receipts.csv?from=" + from + "&to=" + today).cookie(login("admin@hospital-b.demo")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(other).doesNotContain(sale.get("saleNumber").asText());
    }

    private static List<String> parseCsvLine(String line) {
        List<String> out = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else if (c == '"') quoted = false;
                else cur.append(c);
            } else if (c == '"') quoted = true;
            else if (c == ',') { out.add(cur.toString()); cur.setLength(0); }
            else cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }
}
