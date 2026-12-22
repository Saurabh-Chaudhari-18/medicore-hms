package com.medicore.hms;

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
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The client demo, end to end: one patient from registration to receipt, with the safety checks
 * from the MVP's exit criteria along the way.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class OpdFlowTests {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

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

    private static void assertMoney(JsonNode node, String expected) {
        assertThat(node.decimalValue()).isEqualByComparingTo(new BigDecimal(expected));
    }

    @Test
    void oneVisitFromRegistrationToReceipt() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie otherHospital = login("admin@hospital-b.demo");

        // The demo doctor for General Medicine
        String doctorId = null;
        for (JsonNode d : call(get("/api/doctors"), reception, null, status().isOk())) {
            if (d.get("fullName").asText().equals("Dr. Sharad Patil")) {
                doctorId = d.get("id").asText();
            }
        }
        assertThat(doctorId).isNotNull();

        // 1. Register a new patient; registering the same person again is flagged as a duplicate
        String phone = "9" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
        Map<String, Object> patientForm = Map.of(
                "firstName", "Test", "lastName", "Patient" + phone.substring(6),
                "gender", "FEMALE", "dateOfBirth", "1990-01-15", "phone", phone, "allergies", "Penicillin");
        JsonNode patient = call(post("/api/patients"), reception, patientForm, status().isCreated());
        String patientId = patient.get("id").asText();
        assertThat(patient.get("uhid").asText()).startsWith("PHC-");
        JsonNode duplicate = call(post("/api/patients"), reception, patientForm, status().isConflict());
        assertThat(duplicate.get("duplicates")).isNotEmpty();

        // Another hospital cannot see this patient at all
        call(get("/api/patients/" + patientId), otherHospital, null, status().isNotFound());

        // 2. Walk-in: the patient gets a token and joins the doctor's queue at once
        JsonNode visit = call(post("/api/appointments"), reception,
                Map.of("patientId", patientId, "doctorId", doctorId, "walkIn", true), status().isCreated());
        String appointmentId = visit.get("id").asText();
        assertThat(visit.get("status").asText()).isEqualTo("WAITING");
        assertThat(visit.get("tokenNumber").asInt()).isPositive();
        JsonNode queue = call(get("/api/appointments?mine=true"), doctor, null, status().isOk());
        assertThat(queue.toString()).contains(appointmentId);
        // The waiting-room screen shows the token but never the patient's name
        JsonNode board = call(get("/api/queue/board"), reception, null, status().isOk());
        assertThat(board.toString()).contains("\"waiting\"").doesNotContain(patientForm.get("lastName").toString());
        call(get("/api/queue/board"), doctor, null, status().isForbidden());

        // 3. Only the doctor can open the consultation
        call(post("/api/consultations"), reception, Map.of("appointmentId", appointmentId), status().isForbidden());
        JsonNode consultation = call(post("/api/consultations"), doctor, Map.of("appointmentId", appointmentId), status().isOk());
        String consultationId = consultation.get("id").asText();
        assertThat(consultation.get("status").asText()).isEqualTo("DRAFT");
        assertThat(consultation.get("patient").get("allergies").asText()).isEqualTo("Penicillin");

        // 4. Record the visit, prescribe, finalize
        Map<String, Object> notes = Map.of(
                "symptoms", "Fever for 2 days", "temperatureC", 38.4, "pulse", 96,
                "diagnosis", "Viral fever", "labTests", new String[]{"CBC"},
                "prescription", new Object[]{Map.of("medicineName", "Paracetamol 650 mg Tablet", "dose", "1 tablet",
                        "frequency", "1-0-1", "duration", "3 days", "instructions", "After food")});
        JsonNode saved = call(put("/api/consultations/" + consultationId), doctor, notes, status().isOk());
        assertThat(saved.get("prescription")).hasSize(1);
        JsonNode finalized = call(post("/api/consultations/" + consultationId + "/finalize"), doctor, null, status().isOk());
        assertThat(finalized.get("status").asText()).isEqualTo("FINALIZED");

        // 5. A finalized record is never silently overwritten: a correction needs a reason and keeps history
        call(put("/api/consultations/" + consultationId), doctor, notes, status().isBadRequest());
        Map<String, Object> corrected = new java.util.HashMap<>(notes);
        corrected.put("diagnosis", "Viral fever with mild dehydration");
        corrected.put("amendmentReason", "Added dehydration after review");
        JsonNode amended = call(put("/api/consultations/" + consultationId), doctor, corrected, status().isOk());
        assertThat(amended.get("amendmentCount").asInt()).isEqualTo(1);
        JsonNode history = call(get("/api/consultations/" + consultationId + "/amendments"), doctor, null, status().isOk());
        assertThat(history.get(0).get("previous").get("diagnosis").asText()).isEqualTo("Viral fever");

        // Reception and cashier cannot read clinical notes
        call(get("/api/consultations/" + consultationId), reception, null, status().isForbidden());
        call(get("/api/consultations/" + consultationId), cashier, null, status().isForbidden());

        // The CBC written in the consultation is now on the lab worklist
        Cookie labTech = login("lab@patilhospital.demo");
        String labQueue = call(get("/api/lab/orders?patientId=" + patientId), labTech, null, status().isOk()).toString();
        assertThat(labQueue).contains("Complete blood count (CBC)");

        // 6. Bill: consultation fee plus the ordered CBC (₹300 + ₹350); a discount above 10% waits for the admin
        JsonNode invoice = call(post("/api/invoices"), cashier, Map.of("appointmentId", appointmentId), status().isOk());
        String invoiceId = invoice.get("id").asText();
        assertThat(invoice.get("invoiceNumber").asText()).startsWith("INV/");
        assertThat(invoice.toString()).contains("Lab: Complete blood count (CBC)");
        assertMoney(invoice.get("total"), "650.00");

        JsonNode discounted = call(post("/api/invoices/" + invoiceId + "/discount"), cashier,
                Map.of("amount", 100, "reason", "Senior citizen"), status().isOk());
        assertThat(discounted.get("discountStatus").asText()).isEqualTo("PENDING");
        String key = UUID.randomUUID().toString();
        Map<String, Object> payment = Map.of("amount", 550, "mode", "UPI", "reference", "UPI-TEST-1", "idempotencyKey", key);
        call(post("/api/invoices/" + invoiceId + "/payments"), cashier, payment, status().isBadRequest());
        call(post("/api/invoices/" + invoiceId + "/discount/decision"), cashier, Map.of("approve", true), status().isForbidden());

        JsonNode approved = call(post("/api/invoices/" + invoiceId + "/discount/decision"), admin,
                Map.of("approve", true), status().isOk());
        assertMoney(approved.get("total"), "550.00");

        JsonNode paid = call(post("/api/invoices/" + invoiceId + "/payments"), cashier, payment, status().isOk());
        assertThat(paid.get("status").asText()).isEqualTo("PAID");
        assertThat(paid.get("payments")).hasSize(1);
        assertThat(paid.get("payments").get(0).get("receiptNumber").asText()).startsWith("RCP/");

        // The same payment sent twice (for example after a dropped connection) is recorded once
        JsonNode retried = call(post("/api/invoices/" + invoiceId + "/payments"), cashier, payment, status().isOk());
        assertThat(retried.get("payments")).hasSize(1);
        call(post("/api/invoices/" + invoiceId + "/payments"), cashier,
                Map.of("amount", 1, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()), status().isBadRequest());

        // 7. The admin's day summary and audit log reflect the visit
        JsonNode summary = call(get("/api/summary/today"), admin, null, status().isOk());
        assertThat(summary.get("registrations").asLong()).isPositive();
        String audit = call(get("/api/audit"), admin, null, status().isOk()).toString();
        assertThat(audit).contains("CONSULTATION_AMENDED").contains("PAYMENT_RECORDED").contains("DISCOUNT_APPROVED");

        // 8. Owner reports: admin only, one point per day, with the demo history behind them
        JsonNode overview = call(get("/api/reports/overview?days=30"), admin, null, status().isOk());
        assertThat(overview.get("daily")).hasSize(30);
        assertThat(overview.get("totals").get("visits").asLong()).isPositive();
        call(get("/api/reports/overview?days=30"), reception, null, status().isForbidden());

        // 9. Patient timeline: doctors see clinical details, reception sees billing, never the other way round
        JsonNode doctorView = call(get("/api/patients/" + patientId + "/timeline"), doctor, null, status().isOk());
        assertThat(doctorView.get(0).get("clinical").get("diagnosis").asText()).isEqualTo("Viral fever with mild dehydration");
        assertThat(doctorView.get(0).get("billing").isNull()).isTrue();
        JsonNode receptionView = call(get("/api/patients/" + patientId + "/timeline"), reception, null, status().isOk());
        assertThat(receptionView.get(0).get("clinical").isNull()).isTrue();
        assertThat(receptionView.get(0).get("billing").get("status").asText()).isEqualTo("PAID");
        call(get("/api/patients/" + patientId + "/timeline"), cashier, null, status().isForbidden());
    }

    @Test
    void deactivatedStaffAreSignedOutAtOnce() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        String email = "temp" + UUID.randomUUID().toString().substring(0, 8) + "@patilhospital.demo";
        JsonNode staff = call(post("/api/staff"), admin,
                Map.of("fullName", "Temp Receptionist", "email", email, "role", "RECEPTIONIST", "password", "Temp@12345"),
                status().isCreated());
        Cookie temp = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", "Temp@12345"))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("MC_SESSION");
        call(get("/api/patients"), temp, null, status().isOk());

        call(post("/api/staff/" + staff.get("id").asText() + "/status"), admin, Map.of("active", false), status().isOk());
        call(get("/api/patients"), temp, null, status().isUnauthorized());
    }
}
