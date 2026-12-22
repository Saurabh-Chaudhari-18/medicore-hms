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

/** Inpatients, lab and pharmacy, end to end, with the access rules for each role. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class HospitalModulesTests {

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

    private String newPatient(Cookie reception) throws Exception {
        String phone = "8" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
        JsonNode p = call(post("/api/patients"), reception, Map.of("firstName", "Ward", "lastName", "Test" + phone.substring(5),
                "gender", "MALE", "dateOfBirth", "1975-06-01", "phone", phone), status().isCreated());
        return p.get("id").asText();
    }

    private String doctorId(Cookie reception, String name) throws Exception {
        for (JsonNode d : call(get("/api/doctors"), reception, null, status().isOk())) {
            if (d.get("fullName").asText().equals(name)) return d.get("id").asText();
        }
        throw new AssertionError("Doctor not found: " + name);
    }

    private String freeBed(JsonNode board) {
        for (JsonNode ward : board.get("wards")) {
            for (JsonNode bed : ward.get("beds")) {
                if (bed.get("status").asText().equals("FREE")) return bed.get("bedId").asText();
            }
        }
        throw new AssertionError("No free bed on the board");
    }

    @Test
    void admitRoundBillAndDischarge() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie otherHospital = login("admin@hospital-b.demo");

        JsonNode board = call(get("/api/ipd/board"), reception, null, status().isOk());
        assertThat(board.get("occupied").asInt()).isPositive();
        String bedId = freeBed(board);
        String patientId = newPatient(reception);

        Map<String, Object> admit = new HashMap<>(Map.of("patientId", patientId, "doctorId", doctorId(reception, "Dr. Sharad Patil"),
                "bedId", bedId, "reason", "High fever with low platelets",
                "deposit", Map.of("amount", 5000, "mode", "UPI", "idempotencyKey", UUID.randomUUID().toString())));
        JsonNode admission = call(post("/api/ipd/admissions"), reception, admit, status().isCreated());
        String id = admission.get("admission").get("id").asText();
        assertThat(admission.get("admission").get("admissionNumber").asText()).startsWith("ADM/");
        assertThat(admission.get("canSeeNotes").asBoolean()).isFalse();
        assertThat(admission.get("bill").get("paid").decimalValue()).isEqualByComparingTo("5000");

        // The same patient cannot be admitted twice, and the bed is no longer free
        admit.put("bedId", freeBed(call(get("/api/ipd/board"), reception, null, status().isOk())));
        call(post("/api/ipd/admissions"), reception, admit, status().isConflict());

        // Another hospital cannot open this admission
        call(get("/api/ipd/admissions/" + id), otherHospital, null, status().isNotFound());

        // Nurse records vitals, doctor does the round; the round adds one doctor-visit charge for the day
        call(post("/api/ipd/admissions/" + id + "/notes"), nurse, Map.of("temperatureC", 38.6, "pulse", 102), status().isOk());
        call(post("/api/ipd/admissions/" + id + "/notes"), doctor, Map.of("note", "Platelets 90,000. Continue fluids."), status().isOk());
        JsonNode afterRounds = call(post("/api/ipd/admissions/" + id + "/notes"), doctor, Map.of("note", "Evening review."), status().isOk());
        assertThat(afterRounds.get("notes")).hasSize(3);
        call(post("/api/ipd/admissions/" + id + "/notes"), reception, Map.of("note", "x"), status().isForbidden());

        JsonNode bill = call(get("/api/ipd/admissions/" + id), cashier, null, status().isOk()).get("bill");
        long visits = 0;
        for (JsonNode c : bill.get("charges")) {
            if (c.get("category").asText().equals("DOCTOR_VISIT")) visits++;
        }
        assertThat(visits).isEqualTo(1);
        assertThat(bill.get("bedTotal").decimalValue()).isPositive();
        assertThat(call(get("/api/ipd/admissions/" + id), cashier, null, status().isOk()).get("notes")).isEmpty();

        // Transfer to another free bed; the first bed goes for cleaning
        String newBed = freeBed(call(get("/api/ipd/board"), reception, null, status().isOk()));
        call(post("/api/ipd/admissions/" + id + "/transfer"), nurse, Map.of("bedId", newBed), status().isOk());

        // Only a doctor discharges; the cashier settles the balance
        Map<String, Object> discharge = Map.of("finalDiagnosis", "Dengue fever", "courseInHospital", "Recovered with fluids.",
                "dischargeAdvice", "Oral fluids. CBC after 3 days.", "conditionAtDischarge", "Stable");
        call(post("/api/ipd/admissions/" + id + "/discharge"), cashier, discharge, status().isForbidden());
        JsonNode done = call(post("/api/ipd/admissions/" + id + "/discharge"), doctor, discharge, status().isOk());
        assertThat(done.get("admission").get("status").asText()).isEqualTo("DISCHARGED");

        JsonNode settled = call(get("/api/ipd/admissions/" + id), cashier, null, status().isOk()).get("bill");
        BigDecimal due = settled.get("balance").decimalValue();
        if (due.signum() < 0) {
            // The deposit was more than the bill: the extra goes back, never more than is owed
            BigDecimal owed = due.negate();
            call(post("/api/ipd/admissions/" + id + "/payments"), cashier,
                    Map.of("kind", "REFUND", "amount", owed.add(BigDecimal.ONE), "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()),
                    status().isBadRequest());
            JsonNode refunded = call(post("/api/ipd/admissions/" + id + "/payments"), cashier,
                    Map.of("kind", "REFUND", "amount", owed, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()),
                    status().isOk());
            assertThat(refunded.get("bill").get("balance").decimalValue()).isEqualByComparingTo("0");
        }
        if (due.signum() > 0) {
            JsonNode paid = call(post("/api/ipd/admissions/" + id + "/payments"), cashier,
                    Map.of("kind", "PAYMENT", "amount", due, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()),
                    status().isOk());
            assertThat(paid.get("bill").get("balance").decimalValue()).isEqualByComparingTo("0");
        }

        // The bed is cleaned and ready again
        call(put("/api/ipd/beds/" + newBed + "/status"), nurse, Map.of("status", "FREE"), status().isOk());
        call(put("/api/ipd/beds/" + bedId + "/status"), nurse, Map.of("status", "FREE"), status().isOk());
    }

    @Test
    void labAndPharmacyFromOnePrescription() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie labTech = login("lab@patilhospital.demo");
        Cookie pharmacist = login("pharmacy@patilhospital.demo");

        String patientId = newPatient(reception);
        JsonNode visit = call(post("/api/appointments"), reception, Map.of("patientId", patientId,
                "doctorId", doctorId(reception, "Dr. Sharad Patil"), "walkIn", true), status().isCreated());
        String consultationId = call(post("/api/consultations"), doctor,
                Map.of("appointmentId", visit.get("id").asText()), status().isOk()).get("id").asText();
        call(put("/api/consultations/" + consultationId), doctor, Map.of("symptoms", "Tiredness", "diagnosis", "Anaemia",
                "labTests", List.of("CBC"),
                "prescription", List.of(Map.of("medicineName", "Paracetamol 650 mg Tablet", "dose", "1 tablet",
                        "frequency", "1-0-1", "duration", "3 days"))), status().isOk());
        call(post("/api/consultations/" + consultationId + "/finalize"), doctor, null, status().isOk());

        // Lab: collect, enter a low haemoglobin, complete; the flag is set by the system
        JsonNode orders = call(get("/api/lab/orders?patientId=" + patientId), labTech, null, status().isOk());
        String orderId = orders.get(0).get("id").asText();
        JsonNode order = call(get("/api/lab/orders/" + orderId), labTech, null, status().isOk());
        JsonNode item = order.get("items").get(0);
        String hb = item.get("parameters").get(0).get("id").asText();
        call(post("/api/lab/orders/" + orderId + "/results"), labTech,
                Map.of("items", List.of(Map.of("itemId", item.get("id").asText(), "results", List.of(Map.of("parameterId", hb, "value", "9.1")))),
                        "complete", true), status().isBadRequest());
        call(post("/api/lab/orders/" + orderId + "/collect"), labTech, null, status().isOk());
        JsonNode report = call(post("/api/lab/orders/" + orderId + "/results"), labTech,
                Map.of("items", List.of(Map.of("itemId", item.get("id").asText(), "results", List.of(Map.of("parameterId", hb, "value", "9.1")))),
                        "complete", true), status().isOk());
        assertThat(report.get("order").get("status").asText()).isEqualTo("COMPLETED");
        assertThat(report.get("items").get(0).get("results").get(0).get("flag").asText()).isEqualTo("LOW");
        call(get("/api/lab/orders/" + orderId), doctor, null, status().isOk());
        call(get("/api/lab/orders/" + orderId), reception, null, status().isForbidden());

        // Pharmacy: the prescription is waiting, the quantity is worked out (1-0-1 for 3 days = 6), stock goes down
        String queue = call(get("/api/pharmacy/prescriptions"), pharmacist, null, status().isOk()).toString();
        assertThat(queue).contains(consultationId);
        JsonNode proposal = call(get("/api/pharmacy/prescriptions/" + consultationId), pharmacist, null, status().isOk());
        JsonNode line = proposal.get("lines").get(0);
        assertThat(line.get("suggestedQuantity").asInt()).isEqualTo(6);
        String medicineId = line.get("medicineId").asText();
        int before = line.get("available").asInt();

        call(post("/api/pharmacy/sales"), pharmacist, Map.of("consultationId", consultationId,
                "lines", List.of(Map.of("medicineId", medicineId, "quantity", 1000)), "paymentMode", "CASH",
                "idempotencyKey", UUID.randomUUID().toString()), status().isConflict());
        String key = UUID.randomUUID().toString();
        Map<String, Object> sale = Map.of("consultationId", consultationId,
                "lines", List.of(Map.of("medicineId", medicineId, "quantity", 6)), "paymentMode", "UPI", "idempotencyKey", key);
        JsonNode sold = call(post("/api/pharmacy/sales"), pharmacist, sale, status().isCreated());
        assertThat(sold.get("saleNumber").asText()).startsWith("PH/");
        call(post("/api/pharmacy/sales"), pharmacist, sale, status().isCreated());
        int after = call(get("/api/pharmacy/prescriptions/" + consultationId), pharmacist, null, status().isOk())
                .get("lines").get(0).get("available").asInt();
        assertThat(after).isEqualTo(before - 6);

        call(get("/api/pharmacy/stock"), reception, null, status().isForbidden());
        call(post("/api/pharmacy/sales"), doctor, sale, status().isForbidden());
    }
}
