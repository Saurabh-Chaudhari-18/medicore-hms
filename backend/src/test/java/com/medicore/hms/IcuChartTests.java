package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import com.medicore.hms.icu.IcuService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ICU flowsheet: who charts, highlighted values, corrections with a reason, and the fluid balance. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class IcuChartTests extends ClinicalTestSupport {

    @Test
    void nursesChartDoctorsRead() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Icu", "MALE", "1962-07-07");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "ICU (", "Breathlessness, low oxygen");

        Instant hour = IcuService.hourOf(Instant.now());
        Map<String, Object> obs = new HashMap<>(Map.of("hour", hour.toString(), "heartRate", 130, "bpSystolic", 118,
                "bpDiastolic", 76, "spo2", 89, "temperatureC", 37.2));
        call(post("/api/icu/admissions/" + admission + "/hours"), doctor, obs, status().isForbidden());
        call(get("/api/icu/admissions/" + admission + "/chart"), reception, null, status().isForbidden());
        call(get("/api/icu/admissions/" + admission + "/chart"), login("doctor@hospital-b.demo"), null, status().isNotFound());

        JsonNode chart = call(post("/api/icu/admissions/" + admission + "/hours"), nurse, obs, status().isOk());
        JsonNode row = find(chart, hour);
        assertThat(row.get("flags").get("heartRate").asText()).isEqualTo("HIGH");
        assertThat(row.get("flags").get("spo2").asText()).isEqualTo("LOW");
        assertThat(row.get("flags").has("temperatureC")).isFalse();
        assertThat(row.get("map").asInt()).isEqualTo(90);

        // Filling an empty box needs nothing; changing a value needs a reason, and the old value is kept
        JsonNode filled = call(post("/api/icu/admissions/" + admission + "/hours"), nurse,
                Map.of("hour", hour.toString(), "respRate", 26, "ventMode", "NIV", "fio2", 50), status().isOk());
        assertThat(find(filled, hour).get("respRate").asInt()).isEqualTo(26);
        assertThat(find(filled, hour).get("heartRate").asInt()).isEqualTo(130);
        call(post("/api/icu/admissions/" + admission + "/hours"), nurse, Map.of("hour", hour.toString(), "heartRate", 103), status().isBadRequest());
        JsonNode fixed = call(post("/api/icu/admissions/" + admission + "/hours"), nurse,
                Map.of("hour", hour.toString(), "heartRate", 103, "correctionReason", "Probe on the wrong patient's finger"), status().isOk());
        assertThat(find(fixed, hour).get("heartRate").asInt()).isEqualTo(103);
        assertThat(find(fixed, hour).get("amendmentCount").asInt()).isEqualTo(1);
        JsonNode history = call(get("/api/icu/admissions/" + admission + "/hours/amendments?hour=" + hour), doctor, null, status().isOk());
        assertThat(history.get(0).get("previous").get("heart_rate").asText()).isEqualTo("130");
        call(post("/api/icu/admissions/" + admission + "/hours"), nurse,
                Map.of("hour", hour.plus(Duration.ofHours(2)).toString(), "heartRate", 90), status().isBadRequest());

        // Intake and output: running balance, a struck-out entry stays listed but no longer counts
        Instant dayStart = IcuService.dayStart(IcuService.chartDateOf(Instant.now()));
        String date = IcuService.chartDateOf(Instant.now()).toString();
        String url = "/api/icu/admissions/" + admission + "/fluids";
        call(post(url), nurse, Map.of("at", dayStart.plusSeconds(1).toString(), "direction", "IN", "kind", "IV", "volumeMl", 500), status().isOk());
        call(post(url), nurse, Map.of("at", dayStart.plusSeconds(2).toString(), "direction", "IN", "kind", "ORAL", "volumeMl", 200), status().isOk());
        JsonNode bal = call(post(url), nurse, Map.of("at", dayStart.plusSeconds(3).toString(), "direction", "OUT", "kind", "URINE", "volumeMl", 300), status().isOk());
        call(post(url), nurse, Map.of("at", dayStart.plusSeconds(3).toString(), "direction", "IN", "kind", "URINE", "volumeMl", 30), status().isBadRequest());
        assertThat(bal.get("chartDate").asText()).isEqualTo(date);
        assertThat(bal.get("totalIn").asInt()).isEqualTo(700);
        assertThat(bal.get("totalOut").asInt()).isEqualTo(300);
        assertThat(bal.get("balance").asInt()).isEqualTo(400);
        assertThat(bal.get("hours").get(0).get("runningBalance").asInt()).isEqualTo(400);
        assertThat(bal.get("hours").get(23).get("runningBalance").asInt()).isEqualTo(400);
        String oral = null;
        for (JsonNode f : bal.get("fluids")) if (f.get("kind").asText().equals("ORAL")) oral = f.get("id").asText();
        call(post("/api/icu/fluids/" + oral + "/void"), nurse, Map.of("reason", ""), status().isBadRequest());
        JsonNode afterVoid = call(post("/api/icu/fluids/" + oral + "/void"), nurse, Map.of("reason", "Entered on the wrong patient"), status().isOk());
        assertThat(afterVoid.get("balance").asInt()).isEqualTo(200);
        assertThat(afterVoid.get("fluids")).hasSize(3);
        call(post("/api/icu/fluids/" + oral + "/void"), nurse, Map.of("reason", "again"), status().isConflict());

        // Infusions: start, change the rate, stop
        JsonNode inf = call(post("/api/icu/admissions/" + admission + "/infusions"), nurse,
                Map.of("drug", "Noradrenaline", "concentration", "4 mg in 50 ml", "unit", "mcg/kg/min", "rate", 0.1), status().isOk());
        String infusionId = inf.get("infusions").get(0).get("id").asText();
        call(post("/api/icu/infusions/" + infusionId + "/rate"), doctor, Map.of("rate", 0.05), status().isForbidden());
        JsonNode changed = call(post("/api/icu/infusions/" + infusionId + "/rate"), nurse, Map.of("rate", 0.05), status().isOk());
        assertThat(changed.get("infusions").get(0).get("rates")).hasSize(2);
        call(post("/api/icu/infusions/" + infusionId + "/stop"), nurse, Map.of(), status().isOk());
        call(post("/api/icu/infusions/" + infusionId + "/stop"), nurse, Map.of(), status().isConflict());
        call(post("/api/icu/infusions/" + infusionId + "/rate"), nurse, Map.of("rate", 0.2), status().isBadRequest());

        // The doctor sees the chart and the ICU board
        JsonNode read = call(get("/api/icu/admissions/" + admission + "/chart?date=" + date), doctor, null, status().isOk());
        assertThat(read.get("canRecord").asBoolean()).isFalse();
        assertThat(call(get("/api/icu/patients"), doctor, null, status().isOk()).toString()).contains(admission);

        dischargeAndFreeBed(doctor, nurse, admission);
        // After discharge nothing more can be charted
        call(post("/api/icu/admissions/" + admission + "/hours"), nurse, Map.of("hour", hour.toString(), "gcs", 15), status().isBadRequest());
    }

    @Test
    void onlyPatientsInIcuBedsHaveAChart() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        String patient = newPatient(reception, "Ward", "FEMALE", "1980-01-01");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (female)", "Fever");
        call(post("/api/icu/admissions/" + admission + "/hours"), nurse,
                Map.of("hour", IcuService.hourOf(Instant.now()).toString(), "heartRate", 90), status().isBadRequest());
        dischargeAndFreeBed(login("doctor@patilhospital.demo"), nurse, admission);
    }

    private static JsonNode find(JsonNode chart, Instant hour) {
        for (JsonNode h : chart.get("hours")) if (Instant.parse(h.get("hour").asText()).equals(hour)) return h;
        throw new AssertionError("Hour not on the chart: " + hour);
    }
}
