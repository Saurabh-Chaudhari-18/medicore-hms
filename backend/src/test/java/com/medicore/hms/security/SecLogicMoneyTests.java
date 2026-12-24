package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.demo.DemoDataSeeder;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * sec-logic reproductions: money rules that can be bent through the API. Each test asserts the SAFE behaviour,
 * so it fails while the weakness is present and passes once it is fixed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecLogicMoneyTests {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    // ------------------------------------------------------------------ helpers

    private Cookie login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", DemoDataSeeder.DEMO_PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("MC_SESSION");
    }

    private MvcResult send(MockHttpServletRequestBuilder request, Cookie session, Object body) throws Exception {
        request.cookie(session);
        if (body instanceof String raw) {
            request.contentType(MediaType.APPLICATION_JSON).content(raw);
        } else if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request).andReturn();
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

    private static JsonNode read(ObjectMapper json, MvcResult r) throws Exception {
        String s = r.getResponse().getContentAsString();
        return s.isEmpty() ? json.createObjectNode() : json.readTree(s);
    }

    private String newPatient(Cookie reception) throws Exception {
        String phone = "7" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
        JsonNode p = call(post("/api/patients").param("confirmDuplicate", "true"), reception, Map.of("firstName", "SecLogic",
                "lastName", "Test" + phone.substring(5), "gender", "MALE", "dateOfBirth", "1979-05-01", "phone", phone),
                status().isCreated());
        return p.get("id").asText();
    }

    private String doctorId(Cookie any) throws Exception {
        for (JsonNode d : call(get("/api/doctors"), any, null, status().isOk())) {
            if (d.get("fullName").asText().equals("Dr. Sharad Patil")) return d.get("id").asText();
        }
        throw new AssertionError("Doctor not found");
    }

    private String freeGeneralBed(Cookie reception) throws Exception {
        JsonNode board = call(get("/api/ipd/board"), reception, null, status().isOk());
        for (String type : List.of("GENERAL", "SEMI_PRIVATE", "PRIVATE")) {
            for (JsonNode ward : board.get("wards")) {
                if (!ward.get("wardType").asText().equals(type)) continue;
                for (JsonNode bed : ward.get("beds")) {
                    if (bed.get("status").asText().equals("FREE")) return bed.get("bedId").asText();
                }
            }
        }
        throw new AssertionError("No free bed");
    }

    private Map<String, Object> admitBody(Cookie reception, Integer deposit) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("patientId", newPatient(reception), "doctorId", doctorId(reception),
                "bedId", freeGeneralBed(reception), "reason", "Fever for three days"));
        if (deposit != null) {
            body.put("deposit", Map.of("amount", deposit, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()));
        }
        return body;
    }

    private void discharge(Cookie doctor, Cookie nurse, JsonNode admission) throws Exception {
        String id = admission.get("admission").get("id").asText();
        call(post("/api/ipd/admissions/" + id + "/discharge"), doctor, Map.of("finalDiagnosis", "Viral fever",
                "courseInHospital", "Paracetamol and fluids.", "dischargeAdvice", "Rest.", "conditionAtDischarge", "Stable"),
                status().isOk());
        call(put("/api/ipd/beds/" + admission.get("bedId").asText() + "/status"), nurse, Map.of("status", "FREE"), status().isOk());
    }

    private JsonNode bill(Cookie cashier, String admissionId) throws Exception {
        return call(get("/api/ipd/admissions/" + admissionId), cashier, null, status().isOk()).get("bill");
    }

    private Map<String, Object> refund(BigDecimal amount) {
        return Map.of("kind", "REFUND", "amount", amount, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString());
    }

    // ------------------------------------------------------------------ findings

    /**
     * HIGH. After discharge a cashier (or receptionist) switches a self-pay patient to a government scheme. The draft
     * claim (no packages, nothing sent to the scheme) makes the patient's share zero, so the WHOLE deposit becomes
     * "refundable" in cash. Switching back to self pay deletes the draft and the bill is owed again in full.
     */
    @Test
    void switchingToASchemeAfterDischargeDoesNotUnlockARefundOfTheWholeDeposit() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");

        JsonNode admission = call(post("/api/ipd/admissions"), reception, admitBody(reception, 5000), status().isCreated());
        String id = admission.get("admission").get("id").asText();
        discharge(doctor, nurse, admission);
        JsonNode before = bill(cashier, id);
        BigDecimal total = before.get("total").decimalValue();
        assertThat(total.signum()).isPositive();
        BigDecimal dueBack = new BigDecimal("5000").subtract(total);

        // As self pay, only the excess over the bill may go back.
        call(post("/api/ipd/admissions/" + id + "/payments"), cashier, refund(new BigDecimal("5000")), status().isBadRequest());

        // Switch to MJPJAY with a made-up card number (no claim is ever sent) and ask for all of it back.
        send(put("/api/claims/admissions/" + id + "/payer"), cashier, Map.of("payerType", "MJPJAY", "cardNumber", "FAKE-1"));
        MvcResult fullRefund = send(post("/api/ipd/admissions/" + id + "/payments"), cashier, refund(new BigDecimal("5000")));
        send(put("/api/claims/admissions/" + id + "/payer"), cashier, Map.of("payerType", "SELF"));

        JsonNode after = bill(cashier, id);
        BigDecimal refunded = BigDecimal.ZERO;
        for (JsonNode p : after.get("payments")) {
            if (p.get("kind").asText().equals("REFUND")) refunded = refunded.add(p.get("amount").decimalValue());
        }
        assertThat(fullRefund.getResponse().getStatus())
                .as("refund of the whole deposit after a payer switch; response: " + fullRefund.getResponse().getContentAsString())
                .isGreaterThanOrEqualTo(400);
        assertThat(refunded).as("cash refunded may not exceed deposit minus bill").isLessThanOrEqualTo(dueBack);
    }

    /**
     * MEDIUM. A doctor cannot record IPD money at /payments (403), but can take a cash deposit through the admission
     * form. Doctors have no cash-desk screen, so that cash sits on an "open" day nobody can close.
     */
    @Test
    void doctorCannotTakeACashDepositThroughTheAdmissionForm() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");

        call(post("/api/ipd/admissions/" + UUID.randomUUID() + "/payments"), doctor,
                Map.of("kind", "DEPOSIT", "amount", 100, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()),
                status().isForbidden());
        call(get("/api/cash/day"), doctor, null, status().isForbidden());

        MvcResult r = send(post("/api/ipd/admissions"), doctor, admitBody(reception, 25000));
        if (r.getResponse().getStatus() == 201) {
            JsonNode admission = read(json, r);
            String id = admission.get("admission").get("id").asText();
            JsonNode payments = bill(cashier, id).get("payments");
            discharge(doctor, nurse, admission);
            assertThat(payments.size()).as("deposit recorded by a doctor: " + payments).isZero();
        } else {
            assertThat(r.getResponse().getStatus()).isIn(400, 403);
        }
    }

    /**
     * MEDIUM. The cashier bills a patient while they wait (the billing screen offers WAITING visits). Lab tests the
     * doctor orders afterwards go to the lab worklist but never onto any bill: the invoice is built once.
     */
    @Test
    void labTestsOrderedAfterTheBillIsMadeStillReachTheBill() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");

        JsonNode appointment = call(post("/api/appointments"), reception, Map.of("patientId", newPatient(reception),
                "doctorId", doctorId(reception), "walkIn", true), status().isCreated());
        String appointmentId = appointment.get("id").asText();
        JsonNode invoice = call(post("/api/invoices"), cashier, Map.of("appointmentId", appointmentId), status().isOk());

        JsonNode consultation = call(post("/api/consultations"), doctor, Map.of("appointmentId", appointmentId), status().isOk());
        String cid = consultation.get("id").asText();
        call(put("/api/consultations/" + cid), doctor, Map.of("diagnosis", "Fever, cause to be found",
                "labTests", List.of("CBC", "LFT")), status().isOk());
        call(post("/api/consultations/" + cid + "/finalize"), doctor, null, status().isOk());

        JsonNode now = call(get("/api/invoices/" + invoice.get("id").asText()), cashier, null, status().isOk());
        List<String> types = new ArrayList<>();
        now.get("lines").forEach(l -> types.add(l.get("lineType").asText()));
        assertThat(types).as("lines on the visit's bill after the doctor ordered CBC and LFT").contains("LAB");
    }

    /**
     * MEDIUM. The GST rate field has no bounds before BigDecimal.setScale(2). A pharmacist sends 1e10000000 and one
     * request thread spends seconds building a ten-million-digit number; a larger exponent exhausts the heap.
     */
    @Test
    void absurdGstRateIsRejectedWithoutBurningTheServer() throws Exception {
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        String medicineId = call(get("/api/pharmacy/tax-rates"), pharmacist, null, status().isOk()).get(0).get("medicineId").asText();
        long start = System.nanoTime();
        MvcResult r = send(put("/api/pharmacy/tax-rates/" + medicineId), pharmacist, "{\"hsnCode\":\"3004\",\"gstRate\":1e10000000}");
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(ms).as("time to reject gstRate=1e10000000 (ms)").isLessThan(500);
    }

    /**
     * LOW. Reusing a payment idempotency key with a different amount and mode answers 200 with the old result, so the
     * screen can show the new payment as taken when nothing was recorded. Same for pharmacy sales (different customer).
     */
    @Test
    void reusingAnIdempotencyKeyForADifferentPaymentIsRefused() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        JsonNode appointment = call(post("/api/appointments"), reception, Map.of("patientId", newPatient(reception),
                "doctorId", doctorId(reception), "walkIn", true), status().isCreated());
        String invoiceId = call(post("/api/invoices"), cashier, Map.of("appointmentId", appointment.get("id").asText()),
                status().isOk()).get("id").asText();
        String key = UUID.randomUUID().toString();
        call(post("/api/invoices/" + invoiceId + "/payments"), cashier,
                Map.of("amount", 100, "mode", "CASH", "idempotencyKey", key), status().isOk());
        MvcResult second = send(post("/api/invoices/" + invoiceId + "/payments"), cashier,
                Map.of("amount", 200, "mode", "UPI", "idempotencyKey", key));
        assertThat(second.getResponse().getStatus())
                .as("same key, different amount/mode: " + second.getResponse().getContentAsString()).isIn(409, 422);
    }

    /** LOW/MEDIUM. A nurse can still add charges to a discharged, settled bill (even after the refund was paid out). */
    @Test
    void chargesCannotBeAddedAfterDischarge() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        JsonNode admission = call(post("/api/ipd/admissions"), reception, admitBody(reception, null), status().isCreated());
        String id = admission.get("admission").get("id").asText();
        discharge(doctor, nurse, admission);
        String serviceId = null;
        for (JsonNode s : call(get("/api/services"), nurse, null, status().isOk())) {
            if (!s.has("active") || s.get("active").asBoolean()) { serviceId = s.get("id").asText(); break; }
        }
        assertThat(serviceId).isNotNull();
        MvcResult r = send(post("/api/ipd/admissions/" + id + "/charges"), nurse, Map.of("serviceId", serviceId, "quantity", 100));
        assertThat(r.getResponse().getStatus()).as("charge added to a discharged admission").isEqualTo(400);
    }
}
