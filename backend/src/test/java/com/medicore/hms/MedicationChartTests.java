package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Medication chart: doctors order, nurses chart each dose once, overdue doses show on the medicine round. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class MedicationChartTests extends ClinicalTestSupport {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private String medicine(Cookie doctor, String q) throws Exception {
        for (JsonNode m : call(get("/api/medicines?q=" + q), doctor, null, status().isOk())) {
            if (m.get("name").asText().startsWith(q)) return m.get("id").asText();
        }
        throw new AssertionError("No medicine " + q);
    }

    /** Every dose of the order on the days the window touches. */
    private List<JsonNode> doses(Cookie session, String admission, String orderId, Instant from) throws Exception {
        Set<LocalDate> days = new LinkedHashSet<>(List.of(LocalDate.ofInstant(from, IST), LocalDate.now(IST)));
        List<JsonNode> out = new ArrayList<>();
        for (LocalDate d : days) {
            for (JsonNode o : call(get("/api/medication/admissions/" + admission + "?date=" + d), session, null, status().isOk()).get("orders")) {
                if (o.get("id").asText().equals(orderId)) o.get("doses").forEach(out::add);
            }
        }
        return out;
    }

    @Test
    void orderChartAndRound() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Mar", "MALE", "1971-03-03");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (male)", "Fever with chills");
        Instant start = Instant.now().minus(Duration.ofHours(11));
        Map<String, Object> order = new HashMap<>(Map.of("medicineId", medicine(doctor, "Paracetamol"), "dose", "650 mg", "route", "PO",
                "frequency", "Q4H", "startAt", start.toString(), "days", 3, "instructions", "After food"));

        call(post("/api/medication/admissions/" + admission + "/orders"), nurse, order, status().isForbidden());
        call(get("/api/medication/admissions/" + admission), reception, null, status().isForbidden());
        call(get("/api/medication/admissions/" + admission), login("doctor@hospital-b.demo"), null, status().isNotFound());
        Map<String, Object> outside = new HashMap<>(order);
        outside.put("medicineId", java.util.UUID.randomUUID().toString());
        call(post("/api/medication/admissions/" + admission + "/orders"), doctor, outside, status().isBadRequest());

        JsonNode mar = call(post("/api/medication/admissions/" + admission + "/orders"), doctor, order, status().isOk());
        String orderId = mar.get("orders").get(0).get("id").asText();
        assertThat(mar.get("orders").get(0).get("medicineName").asText()).startsWith("Paracetamol");

        // In 11 hours of a four-hourly order there are past doses, and the older ones are overdue
        List<JsonNode> doses = doses(nurse, admission, orderId, start);
        List<JsonNode> overdue = doses.stream().filter(d -> d.get("state").asText().equals("OVERDUE")).toList();
        assertThat(overdue).isNotEmpty();
        JsonNode round = call(get("/api/medication/due"), nurse, null, status().isOk());
        assertThat(round.toString()).contains(orderId);

        // The nurse gives one dose, once; the doctor does not chart doses
        String first = overdue.get(0).get("scheduledAt").asText();
        Map<String, Object> given = Map.of("scheduledAt", first, "status", "GIVEN", "note", "Given late, patient was in X-ray");
        call(post("/api/medication/orders/" + orderId + "/doses"), doctor, given, status().isForbidden());
        call(post("/api/medication/orders/" + orderId + "/doses"), nurse, given, status().isOk());
        call(post("/api/medication/orders/" + orderId + "/doses"), nurse, given, status().isConflict());
        JsonNode charted = doses(nurse, admission, orderId, start).stream()
                .filter(d -> d.get("scheduledAt").asText().equals(first)).findFirst().orElseThrow();
        assertThat(charted.get("status").asText()).isEqualTo("GIVEN");
        assertThat(charted.get("recordedByName").asText()).isEqualTo("Rekha Patil");

        // Held or refused needs the reason; a time that is not a dose time, or far ahead, is refused
        if (overdue.size() > 1) {
            String second = overdue.get(1).get("scheduledAt").asText();
            call(post("/api/medication/orders/" + orderId + "/doses"), nurse, Map.of("scheduledAt", second, "status", "HELD"), status().isBadRequest());
            call(post("/api/medication/orders/" + orderId + "/doses"), nurse,
                    Map.of("scheduledAt", second, "status", "HELD", "note", "Temperature normal, held as advised"), status().isOk());
        }
        call(post("/api/medication/orders/" + orderId + "/doses"), nurse,
                Map.of("scheduledAt", Instant.parse(first).plusSeconds(1800).toString(), "status", "GIVEN"), status().isBadRequest());
        call(post("/api/medication/orders/" + orderId + "/doses"), nurse,
                Map.of("scheduledAt", Instant.parse(first).plus(Duration.ofHours(24)).toString(), "status", "GIVEN"), status().isBadRequest());

        // When-needed medicine: charted without a dose time
        Map<String, Object> sos = new HashMap<>(Map.of("medicineId", medicine(doctor, "Ondansetron"), "dose", "4 mg", "route", "IV", "frequency", "SOS"));
        JsonNode withSos = call(post("/api/medication/admissions/" + admission + "/orders"), doctor, sos, status().isOk());
        String sosId = null;
        for (JsonNode o : withSos.get("orders")) if (o.get("frequency").asText().equals("SOS")) sosId = o.get("id").asText();
        call(post("/api/medication/orders/" + sosId + "/doses"), nurse, Map.of("scheduledAt", first, "status", "GIVEN"), status().isBadRequest());
        JsonNode afterSos = call(post("/api/medication/orders/" + sosId + "/doses"), nurse, Map.of("status", "GIVEN", "note", "Vomited twice"), status().isOk());
        for (JsonNode o : afterSos.get("orders")) if (o.get("id").asText().equals(sosId)) assertThat(o.get("asNeeded")).hasSize(1);

        // The doctor stops an order with a reason; it is not stopped twice
        call(post("/api/medication/orders/" + orderId + "/stop"), doctor, Map.of("reason", ""), status().isBadRequest());
        JsonNode stopped = call(post("/api/medication/orders/" + orderId + "/stop"), doctor, Map.of("reason", "Afebrile for 24 hours"), status().isOk());
        for (JsonNode o : stopped.get("orders")) if (o.get("id").asText().equals(orderId)) assertThat(o.get("active").asBoolean()).isFalse();
        call(post("/api/medication/orders/" + orderId + "/stop"), doctor, Map.of("reason", "again"), status().isConflict());
        assertThat(call(get("/api/medication/due"), nurse, null, status().isOk()).toString()).doesNotContain(orderId);

        dischargeAndFreeBed(doctor, nurse, admission);
        call(post("/api/medication/orders/" + sosId + "/doses"), nurse, Map.of("status", "GIVEN"), status().isBadRequest());
    }
}
