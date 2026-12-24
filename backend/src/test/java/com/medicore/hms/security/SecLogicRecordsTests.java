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
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * sec-logic: search patterns, audit coverage, and race regressions. The first two tests fail while the weakness is
 * present; the race tests document rules that already hold (they pass) so a fix elsewhere does not break them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecLogicRecordsTests {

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

    private int statusOf(MockHttpServletRequestBuilder request, Cookie session, Object body) throws Exception {
        request.cookie(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private Map<String, Object> patientBody() {
        String phone = "8" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
        return Map.of("firstName", "Race" + phone.substring(6), "lastName", "SecLogic", "gender", "FEMALE",
                "dateOfBirth", "1990-03-03", "phone", phone);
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

    private JsonNode admit(Cookie reception, Map<String, Object> payer, Integer deposit) throws Exception {
        String patientId = call(post("/api/patients").param("confirmDuplicate", "true"), reception, patientBody(),
                status().isCreated()).get("id").asText();
        Map<String, Object> body = new HashMap<>(Map.of("patientId", patientId, "doctorId", doctorId(reception),
                "bedId", freeGeneralBed(reception), "reason", "Observation"));
        if (payer != null) body.put("payer", payer);
        if (deposit != null) body.put("deposit", Map.of("amount", deposit, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()));
        return call(post("/api/ipd/admissions"), reception, body, status().isCreated());
    }

    private void discharge(Cookie doctor, Cookie nurse, JsonNode admission) throws Exception {
        call(post("/api/ipd/admissions/" + admission.get("admission").get("id").asText() + "/discharge"), doctor,
                Map.of("finalDiagnosis", "Observation only", "courseInHospital", "Observed.", "dischargeAdvice", "None.",
                        "conditionAtDischarge", "Stable"), status().isOk());
        call(put("/api/ipd/beds/" + admission.get("bedId").asText() + "/status"), nurse, Map.of("status", "FREE"), status().isOk());
    }

    // ------------------------------------------------------------------ findings

    /** LOW. Search text goes into LIKE unescaped: "_" or "%" matches every patient (and forces a full scan). */
    @Test
    void likeWildcardsInSearchAreTakenLiterally() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        JsonNode found = call(get("/api/patients").param("q", "_"), reception, null, status().isOk());
        for (JsonNode p : found) {
            assertThat(p.get("fullName").asText() + p.get("phone").asText() + p.get("uhid").asText())
                    .as("patient matched by a bare '_' search").contains("_");
        }
    }

    /** LOW. Ticking the claim document checklist (the gate for submitting a claim) leaves no audit entry. */
    @Test
    void claimChecklistChangesAreAudited() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        JsonNode admission = admit(reception, Map.of("payerType", "PMJAY", "cardNumber", "PMJAY-SL-" + UUID.randomUUID().toString().substring(0, 6)), null);
        String admissionId = admission.get("admission").get("id").asText();
        String claimId = call(get("/api/claims/admissions/" + admissionId + "/payer"), cashier, null, status().isOk())
                .get("claim").get("id").asText();
        call(put("/api/claims/" + claimId + "/documents/ID_CARD"), cashier, Map.of("received", true), status().isOk());
        JsonNode audit = call(get("/api/audit"), admin, null, status().isOk());
        boolean logged = false;
        for (JsonNode e : audit) {
            if (claimId.equals(e.path("entityId").asText()) && e.get("action").asText().contains("DOC")) logged = true;
        }
        discharge(doctor, nurse, admission);
        assertThat(logged).as("audit entry for ticking a claim document").isTrue();
    }

    // ------------------------------------------------------------------ race regressions (these hold today)

    private <T> List<T> race(int n, java.util.concurrent.Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CyclicBarrier barrier = new CyclicBarrier(n);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            futures.add(pool.submit(() -> { barrier.await(); return task.call(); }));
        }
        List<T> out = new ArrayList<>();
        for (Future<T> f : futures) out.add(f.get());
        pool.shutdown();
        return out;
    }

    @Test
    void parallelRefundsNeverPayOutMoreThanIsDueBack() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        JsonNode admission = admit(reception, null, 5000);
        String id = admission.get("admission").get("id").asText();
        discharge(doctor, nurse, admission);
        BigDecimal owed = call(get("/api/ipd/admissions/" + id), cashier, null, status().isOk()).get("bill").get("balance")
                .decimalValue().negate();
        List<Integer> codes = race(6, () -> statusOf(post("/api/ipd/admissions/" + id + "/payments"), cashier,
                Map.of("kind", "REFUND", "amount", owed, "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString())));
        assertThat(Collections.frequency(codes, 200)).isEqualTo(1);
        BigDecimal balance = call(get("/api/ipd/admissions/" + id), cashier, null, status().isOk()).get("bill").get("balance").decimalValue();
        assertThat(balance.signum()).isZero();
    }

    @Test
    void parallelRegistrationsGetDistinctUhids() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        List<String> uhids = race(6, () -> call(post("/api/patients").param("confirmDuplicate", "true"), reception, patientBody(),
                status().isCreated()).get("uhid").asText());
        Set<String> distinct = new HashSet<>(uhids);
        assertThat(distinct).hasSize(6);
    }
}
