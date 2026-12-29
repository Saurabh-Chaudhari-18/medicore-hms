package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.demo.DemoDataSeeder;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared steps for the clinical module tests: sign in, register and admit a patient, discharge and free the bed. */
abstract class ClinicalTestSupport {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    Cookie login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", DemoDataSeeder.DEMO_PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("MC_SESSION");
    }

    JsonNode call(MockHttpServletRequestBuilder request, Cookie session, Object body, ResultMatcher expected) throws Exception {
        request.cookie(session);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        String response = mvc.perform(request).andExpect(expected).andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? json.createObjectNode() : json.readTree(response);
    }

    String newPatient(Cookie reception, String first, String gender, String dob) throws Exception {
        String phone = "7" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
        JsonNode p = call(post("/api/patients"), reception, Map.of("firstName", first, "lastName", "Test" + phone.substring(5),
                "gender", gender, "dateOfBirth", dob, "phone", phone, "address", "Shivaji Nagar", "city", "Chopda"),
                status().isCreated());
        return p.get("patient") != null && !p.get("patient").isNull() ? p.get("patient").get("id").asText() : p.get("id").asText();
    }

    String doctorId(Cookie session, String name) throws Exception {
        for (JsonNode d : call(get("/api/doctors"), session, null, status().isOk())) {
            if (d.get("fullName").asText().equals(name)) return d.get("id").asText();
        }
        throw new AssertionError("Doctor not found: " + name);
    }

    /** A free bed in a ward whose name contains the text (any ward when null). Frees a bed being cleaned if needed. */
    String freeBed(Cookie nurse, String wardContains) throws Exception {
        JsonNode board = call(get("/api/ipd/board"), nurse, null, status().isOk());
        String cleaning = null;
        for (JsonNode ward : board.get("wards")) {
            if (wardContains != null && !ward.get("name").asText().contains(wardContains)) continue;
            for (JsonNode bed : ward.get("beds")) {
                if (bed.get("status").asText().equals("FREE")) return bed.get("bedId").asText();
                if (cleaning == null && bed.get("status").asText().equals("CLEANING")) cleaning = bed.get("bedId").asText();
            }
        }
        if (cleaning != null) {
            call(put("/api/ipd/beds/" + cleaning + "/status"), nurse, Map.of("status", "FREE"), status().isOk());
            return cleaning;
        }
        throw new AssertionError("No free bed in " + wardContains);
    }

    /** Admits the patient and returns the admission id. */
    String admit(Cookie reception, Cookie nurse, String patientId, String doctorName, String wardContains, String reason)
            throws Exception {
        Map<String, Object> admit = new HashMap<>(Map.of("patientId", patientId, "doctorId", doctorId(reception, doctorName),
                "bedId", freeBed(nurse, wardContains), "reason", reason));
        return call(post("/api/ipd/admissions"), reception, admit, status().isCreated()).get("admission").get("id").asText();
    }

    /** Discharges and makes the bed free again, so the next run finds it. */
    void dischargeAndFreeBed(Cookie doctor, Cookie nurse, String admissionId) throws Exception {
        JsonNode a = call(post("/api/ipd/admissions/" + admissionId + "/discharge"), doctor, Map.of("finalDiagnosis", "Test",
                "courseInHospital", "Uneventful.", "dischargeAdvice", "Review in a week.", "conditionAtDischarge", "Stable"),
                status().isOk());
        call(put("/api/ipd/beds/" + a.get("bedId").asText() + "/status"), nurse, Map.of("status", "FREE"), status().isOk());
    }

    /**
     * Prepares a consent form of this kind for the patient (and the surgery, when given), prints it and records it as
     * signed on paper, the way the ward does before theatre. Returns the consent's id.
     */
    String signedConsent(Cookie staff, String patientId, String surgeryId, String kind) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("patientId", patientId, "kind", kind, "language", "mr",
                "fields", Map.of("guardianName", "Test signer", "guardianRelationship", "Self")));
        if (surgeryId != null) body.put("surgeryId", surgeryId);
        String id = call(post("/api/consents"), staff, body, status().isCreated()).get("consent").get("id").asText();
        call(post("/api/consents/" + id + "/print"), staff, null, status().isOk());
        String witness = call(get("/api/consents/witnesses"), staff, null, status().isOk()).get(0).get("id").asText();
        call(post("/api/consents/" + id + "/signed"), staff, Map.of("signerName", "Test signer", "signerRelationship", "Self",
                "witnessUserId", witness, "signedAt", java.time.Instant.now().toString()), status().isOk());
        return id;
    }

    static String uuid() {
        return UUID.randomUUID().toString();
    }
}
