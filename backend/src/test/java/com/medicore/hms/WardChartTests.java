package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ward vitals chart: who records, NEWS2 from the server, value ranges, corrections only by amendment, intake and output. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class WardChartTests extends ClinicalTestSupport {

    static Map<String, Object> set(int rr, int spo2, boolean o2, int sbp, int dbp, int pulse, String avpu, double temp) {
        Map<String, Object> m = new HashMap<>();
        m.put("respRate", rr);
        m.put("spo2", spo2);
        m.put("onOxygen", o2);
        m.put("bpSystolic", sbp);
        m.put("bpDiastolic", dbp);
        m.put("pulse", pulse);
        m.put("consciousness", avpu);
        m.put("temperatureC", temp);
        return m;
    }

    static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> m = new HashMap<>(base);
        m.put(key, value);
        return m;
    }

    @Test
    void nursesAndDoctorsRecordAndTheServerWorksOutNews2() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Vitals", "MALE", "1968-02-11");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (male)", "Fever with breathlessness");
        String url = "/api/ward/admissions/" + admission + "/vitals";

        // Who may record and read
        Map<String, Object> normal = set(16, 98, false, 125, 80, 75, "ALERT", 37.0);
        call(post(url), reception, normal, status().isForbidden());
        call(post(url), login("lab@patilhospital.demo"), normal, status().isForbidden());
        call(get(url), reception, null, status().isForbidden());
        call(get(url), login("cashier@patilhospital.demo"), null, status().isForbidden());
        call(get(url), login("doctor@hospital-b.demo"), null, status().isNotFound());
        call(post(url), login("doctor@hospital-b.demo"), normal, status().isNotFound());

        JsonNode chart = call(post(url), nurse, with(normal, "takenAt", Instant.now().minus(Duration.ofMinutes(25)).toString()), status().isOk());
        JsonNode first = chart.get("entries").get(0);
        assertThat(first.get("news2").get("score").asInt()).isZero();
        assertThat(first.get("news2").get("risk").asText()).isEqualTo("LOW");
        assertThat(first.get("recordedByName").asText()).isEqualTo("Rekha Patil");
        assertThat(chart.get("canRecord").asBoolean()).isTrue();
        assertThat(chart.get("news2Applies").asBoolean()).isTrue();

        // A single parameter scoring 3 (SpO2 91% on air): total 3 but low-medium
        chart = call(post(url), doctor, with(set(16, 91, false, 125, 80, 75, "ALERT", 37.0), "takenAt",
                Instant.now().minus(Duration.ofMinutes(20)).toString()), status().isOk());
        JsonNode single = chart.get("entries").get(0);
        assertThat(single.get("news2").get("score").asInt()).isEqualTo(3);
        assertThat(single.get("news2").get("risk").asText()).isEqualTo("LOW_MEDIUM");
        assertThat(single.get("news2").get("parts").get("spo2").asInt()).isEqualTo(3);
        assertThat(single.get("recordedByRole").asText()).isEqualTo("DOCTOR");

        // Medium (5) and high (7 or more)
        chart = call(post(url), nurse, with(set(22, 95, false, 105, 70, 95, "ALERT", 37.0), "takenAt",
                Instant.now().minus(Duration.ofMinutes(15)).toString()), status().isOk());
        assertThat(chart.get("entries").get(0).get("news2").get("score").asInt()).isEqualTo(5);
        assertThat(chart.get("entries").get(0).get("news2").get("risk").asText()).isEqualTo("MEDIUM");
        chart = call(post(url), nurse, set(26, 93, true, 95, 60, 115, "CONFUSION", 39.2), status().isOk());
        assertThat(chart.get("entries").get(0).get("news2").get("score").asInt()).isEqualTo(16);
        assertThat(chart.get("entries").get(0).get("news2").get("risk").asText()).isEqualTo("HIGH");
        assertThat(chart.get("latestFullSet").get("news2").get("risk").asText()).isEqualTo("HIGH");
        // High needs watching every 30 minutes
        assertThat(Instant.parse(chart.get("nextDueAt").asText())).isBefore(Instant.now().plus(Duration.ofMinutes(31)));

        // A partial entry (sugar only) is kept but has no NEWS2 risk of its own
        chart = call(post(url), nurse, Map.of("bloodSugar", 182, "note", "Before dinner"), status().isOk());
        assertThat(chart.get("entries").get(0).get("news2").get("complete").asBoolean()).isFalse();
        assertThat(chart.get("entries").get(0).get("news2").get("risk").isNull()).isTrue();
        assertThat(chart.get("latestFullSet").get("news2").get("risk").asText()).isEqualTo("HIGH");

        // The nurse's watch list has this patient
        boolean listed = false;
        for (JsonNode w : call(get("/api/ward/watch"), nurse, null, status().isOk())) {
            if (w.get("admissionId").asText().equals(admission)) {
                listed = true;
                assertThat(w.get("risk").asText()).isEqualTo("HIGH");
            }
        }
        assertThat(listed).isTrue();
        call(get("/api/ward/watch"), reception, null, status().isForbidden());

        dischargeAndFreeBed(doctor, nurse, admission);
        call(post(url), nurse, normal, status().isBadRequest());
    }

    @Test
    void valuesMustBeInSensibleRanges() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Ranges", "FEMALE", "1980-04-04");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (female)", "Observation");
        String url = "/api/ward/admissions/" + admission + "/vitals";
        Map<String, Object> ok = set(16, 98, false, 120, 80, 80, "ALERT", 37.0);

        JsonNode bad = call(post(url), nurse, with(ok, "temperatureC", 44.0), status().isBadRequest());
        assertThat(bad.get("fields").get("temperatureC").asText()).contains("30.0 and 43.0");
        call(post(url), nurse, with(ok, "temperatureC", 29.9), status().isBadRequest());
        call(post(url), nurse, with(ok, "temperatureC", 37.25), status().isBadRequest());
        call(post(url), nurse, with(ok, "pulse", 300), status().isBadRequest());
        call(post(url), nurse, with(ok, "pulse", 10), status().isBadRequest());
        call(post(url), nurse, with(ok, "bpSystolic", 320), status().isBadRequest());
        call(post(url), nurse, with(ok, "respRate", 2), status().isBadRequest());
        call(post(url), nurse, with(ok, "respRate", 90), status().isBadRequest());
        call(post(url), nurse, with(ok, "spo2", 101), status().isBadRequest());
        call(post(url), nurse, with(ok, "spo2", 40), status().isBadRequest());
        call(post(url), nurse, with(ok, "consciousness", "SLEEPY"), status().isBadRequest());
        call(post(url), nurse, with(ok, "painScore", 11), status().isBadRequest());
        call(post(url), nurse, with(ok, "bloodSugar", 700), status().isBadRequest());
        call(post(url), nurse, with(ok, "weightKg", 400), status().isBadRequest());
        call(post(url), nurse, with(ok, "oxygenLpm", 4), status().isBadRequest());             // flow given while on air
        call(post(url), nurse, with(with(ok, "onOxygen", true), "oxygenLpm", 80), status().isBadRequest());
        // The upper BP must be the higher one; SpO2 needs to say air or oxygen
        call(post(url), nurse, with(with(ok, "bpSystolic", 80), "bpDiastolic", 90), status().isBadRequest());
        Map<String, Object> noAir = new HashMap<>(ok);
        noAir.remove("onOxygen");
        call(post(url), nurse, noAir, status().isBadRequest());
        call(post(url), nurse, Map.of("note", "Nothing measured"), status().isBadRequest());
        // Time taken: not in the future, not more than 48 hours back
        call(post(url), nurse, with(ok, "takenAt", Instant.now().plus(Duration.ofMinutes(30)).toString()), status().isBadRequest());
        call(post(url), nurse, with(ok, "takenAt", Instant.now().minus(Duration.ofHours(49)).toString()), status().isBadRequest());
        // The edges themselves are accepted
        Map<String, Object> edges = set(4, 50, true, 40, 20, 20, "UNRESPONSIVE", 30.0);
        edges.put("oxygenLpm", 15);
        edges.put("painScore", 10);
        edges.put("bloodSugar", 20);
        edges.put("weightKg", 0.5);
        JsonNode chart = call(post(url), nurse, edges, status().isOk());
        assertThat(chart.get("entries")).hasSize(1);
        dischargeAndFreeBed(doctor, nurse, admission);
    }

    @Test
    void correctionsAreAmendmentsWithAReasonNeverEdits() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie nurse2 = login("nurse2@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Amend", "MALE", "1972-08-19");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (male)", "Chest pain, observation");
        String url = "/api/ward/admissions/" + admission + "/vitals";
        JsonNode chart = call(post(url), nurse, set(16, 98, false, 125, 80, 38, "ALERT", 37.0), status().isOk());
        JsonNode entry = chart.get("entries").get(0);
        String id = entry.get("id").asText();
        assertThat(entry.get("news2").get("parts").get("pulse").asInt()).isEqualTo(3);

        // No edit or delete: there is no such route, and the entry is unchanged
        mvc.perform(put("/api/ward/vitals/" + id).cookie(nurse).contentType("application/json").content("{}"))
                .andExpect(status().is4xxClientError());
        mvc.perform(delete("/api/ward/vitals/" + id).cookie(nurse)).andExpect(status().is4xxClientError());

        // A correction needs a reason
        Map<String, Object> fixed = set(16, 98, false, 125, 80, 83, "ALERT", 37.0);
        call(post("/api/ward/vitals/" + id + "/amend"), nurse2, Map.of("values", fixed, "reason", ""), status().isBadRequest());
        call(post("/api/ward/vitals/" + id + "/amend"), nurse2, Map.of("values", set(16, 98, false, 125, 80, 38, "ALERT", 37.0),
                "reason", "No change"), status().isBadRequest());
        call(post("/api/ward/vitals/" + id + "/amend"), reception, Map.of("values", fixed, "reason", "x"), status().isForbidden());
        call(post("/api/ward/vitals/" + id + "/amend"), login("doctor@hospital-b.demo"), Map.of("values", fixed, "reason", "x"),
                status().is4xxClientError());
        chart = call(post("/api/ward/vitals/" + id + "/amend"), nurse2, Map.of("values", fixed, "reason", "Pulse typed as 38 instead of 83"),
                status().isOk());
        entry = chart.get("entries").get(0);
        assertThat(entry.get("pulse").asInt()).isEqualTo(83);
        assertThat(entry.get("amendmentCount").asInt()).isEqualTo(1);
        assertThat(entry.get("news2").get("score").asInt()).isZero();
        JsonNode history = call(get("/api/ward/vitals/" + id + "/amendments"), doctor, null, status().isOk());
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("previous").get("pulse").asText()).isEqualTo("38");
        assertThat(history.get(0).get("previous").get("news2_score").asText()).isEqualTo("3");
        assertThat(history.get(0).get("amendedByName").asText()).isEqualTo("Kavita Sonawane");
        call(get("/api/ward/vitals/" + id + "/amendments"), login("doctor@hospital-b.demo"), null, status().isNotFound());

        // Entered on the wrong patient: struck out with a reason, stays on the chart, no longer the latest
        call(post("/api/ward/vitals/" + id + "/amend"), nurse, Map.of("enteredInError", true, "reason", ""), status().isBadRequest());
        chart = call(post("/api/ward/vitals/" + id + "/amend"), nurse, Map.of("enteredInError", true, "reason", "Entered on the wrong patient"),
                status().isOk());
        assertThat(chart.get("entries").get(0).get("enteredInError").asBoolean()).isTrue();
        assertThat(chart.get("latestFullSet").isNull()).isTrue();
        call(post("/api/ward/vitals/" + id + "/amend"), nurse, Map.of("values", fixed, "reason", "again"), status().isConflict());
        assertThat(call(get("/api/ward/vitals/" + id + "/amendments"), nurse, null, status().isOk())).hasSize(2);
        dischargeAndFreeBed(doctor, nurse, admission);
    }

    @Test
    void theDoctorSetsSpo2Scale2() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Copd", "MALE", "1955-01-30");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (male)", "COPD exacerbation");
        String url = "/api/ward/admissions/" + admission + "/vitals";
        Map<String, Object> onO2 = set(18, 90, true, 130, 80, 85, "ALERT", 37.0);
        JsonNode before = call(post(url), nurse, with(onO2, "takenAt", Instant.now().minus(Duration.ofMinutes(20)).toString()), status().isOk());
        assertThat(before.get("entries").get(0).get("news2").get("parts").get("spo2").asInt()).isEqualTo(3);

        String scale = "/api/ward/admissions/" + admission + "/spo2-scale";
        call(post(scale), nurse, Map.of("scale", 2, "reason", "Hypercapnic respiratory failure"), status().isForbidden());
        call(post(scale), doctor, Map.of("scale", 2, "reason", ""), status().isBadRequest());
        call(post(scale), doctor, Map.of("scale", 3, "reason", "x"), status().isBadRequest());
        JsonNode set = call(post(scale), doctor, Map.of("scale", 2, "reason", "Hypercapnic respiratory failure, target 88-92%"), status().isOk());
        assertThat(set.get("spo2Scale").asInt()).isEqualTo(2);
        call(post(scale), doctor, Map.of("scale", 2, "reason", "again"), status().isBadRequest());

        JsonNode after = call(post(url), nurse, onO2, status().isOk());
        assertThat(after.get("entries").get(0).get("spo2Scale").asInt()).isEqualTo(2);
        assertThat(after.get("entries").get(0).get("news2").get("parts").get("spo2").asInt()).isZero();
        assertThat(after.get("entries").get(0).get("news2").get("score").asInt()).isEqualTo(2);   // oxygen only
        // The earlier entry keeps the scale it was scored on
        assertThat(after.get("entries").get(1).get("spo2Scale").asInt()).isEqualTo(1);
        assertThat(after.get("entries").get(1).get("news2").get("parts").get("spo2").asInt()).isEqualTo(3);
        assertThat(after.get("scaleHistory")).hasSize(1);
        dischargeAndFreeBed(doctor, nurse, admission);
    }

    @Test
    void childrenAndIcuPatients() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        // A child: the score is shown but NEWS2 does not apply, so no alert
        String child = newPatient(reception, "Child", "MALE", "2018-06-01");
        String a1 = admit(reception, nurse, child, "Dr. Prafulla Patil", "General ward (male)", "Fever");
        JsonNode c = call(post("/api/ward/admissions/" + a1 + "/vitals"), nurse, set(30, 95, false, 100, 60, 125, "ALERT", 38.5), status().isOk());
        assertThat(c.get("news2Applies").asBoolean()).isFalse();
        assertThat(c.get("news2Note").asText()).contains("adults");
        for (JsonNode w : call(get("/api/ward/watch"), nurse, null, status().isOk())) {
            if (w.get("admissionId").asText().equals(a1)) assertThat(w.get("risk").isNull()).isTrue();
        }
        dischargeAndFreeBed(doctor, nurse, a1);

        // ICU patients are charted hourly on the ICU chart, not here
        String adult = newPatient(reception, "Icuward", "MALE", "1960-03-03");
        String a2 = admit(reception, nurse, adult, "Dr. Sharad Patil", "ICU (", "Septic shock");
        JsonNode refused = call(post("/api/ward/admissions/" + a2 + "/vitals"), nurse, set(16, 98, false, 120, 80, 80, "ALERT", 37.0),
                status().isBadRequest());
        assertThat(refused.get("message").asText()).contains("ICU chart");
        assertThat(call(get("/api/ward/admissions/" + a2 + "/vitals"), doctor, null, status().isOk()).get("canRecord").asBoolean()).isFalse();
        dischargeAndFreeBed(doctor, nurse, a2);
    }

    @Test
    void intakeAndOutputPerShiftWith24HourBalance() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Fluids", "FEMALE", "1990-09-09");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (female)", "Vomiting and loose motions");
        String url = "/api/ward/admissions/" + admission + "/fluids";
        JsonNode shifts = call(get("/api/ward/shifts"), nurse, null, status().isOk());
        String date = shifts.get("current").get("date").asText();
        String shift = shifts.get("current").get("shift").asText();

        Map<String, Object> io = new HashMap<>(Map.of("shiftDate", date, "shift", shift, "oralMl", 400, "ivMl", 1000, "otherInMl", 0,
                "urineMl", 700, "vomitMl", 150, "drainMl", 0));
        call(post(url), reception, io, status().isForbidden());
        call(post(url), nurse, with(io, "urineMl", -5), status().isBadRequest());
        call(post(url), nurse, with(io, "ivMl", 20000), status().isBadRequest());
        call(post(url), nurse, Map.of("shiftDate", date, "shift", shift, "note", "nothing"), status().isBadRequest());
        call(post(url), nurse, with(io, "shiftDate", java.time.LocalDate.parse(date).plusDays(1).toString()), status().isBadRequest());
        call(post(url), nurse, with(io, "shiftDate", java.time.LocalDate.parse(date).minusDays(5).toString()), status().isBadRequest());

        JsonNode chart = call(post(url), nurse, io, status().isOk());
        JsonNode today = chart.get("fluidDays").get(0);
        assertThat(today.get("date").asText()).isEqualTo(date);
        assertThat(today.get("totalIn").asInt()).isEqualTo(1400);
        assertThat(today.get("totalOut").asInt()).isEqualTo(850);
        assertThat(today.get("balance").asInt()).isEqualTo(550);
        String fluidId = null;
        for (JsonNode s : today.get("shifts")) if (s.get("shift").asText().equals(shift)) fluidId = s.get("entry").get("id").asText();
        assertThat(fluidId).isNotNull();

        // Once per shift; a change is a correction with a reason
        call(post(url), doctor, io, status().isConflict());
        String amend = "/api/ward/fluids/" + fluidId + "/amend";
        call(post(amend), nurse, Map.of("values", with(io, "urineMl", 900), "reason", ""), status().isBadRequest());
        call(post(amend), nurse, Map.of("values", io, "reason", "Same values"), status().isBadRequest());
        chart = call(post(amend), nurse, Map.of("values", with(io, "urineMl", 900), "reason", "Second urine bag emptied, not counted"), status().isOk());
        assertThat(chart.get("fluidDays").get(0).get("totalOut").asInt()).isEqualTo(1050);
        assertThat(chart.get("fluidDays").get(0).get("balance").asInt()).isEqualTo(350);
        JsonNode history = call(get("/api/ward/fluids/" + fluidId + "/amendments"), doctor, null, status().isOk());
        assertThat(history.get(0).get("previous").get("urine_ml").asText()).isEqualTo("700");
        call(post(amend), login("doctor@hospital-b.demo"), Map.of("values", io, "reason", "x"), status().is4xxClientError());
        dischargeAndFreeBed(doctor, nurse, admission);
    }

    @Test
    void shiftTimesAreAHospitalSetting() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        JsonNode s = call(get("/api/ward/shifts"), admin, null, status().isOk());
        assertThat(s.get("morningStart").asText()).startsWith("08:00");
        call(put("/api/ward/shifts"), nurse, Map.of("morningStart", "08:00", "eveningStart", "14:00", "nightStart", "20:00"), status().isForbidden());
        call(put("/api/ward/shifts"), admin, Map.of("morningStart", "14:00", "eveningStart", "08:00", "nightStart", "20:00"), status().isBadRequest());
        call(put("/api/ward/shifts"), admin, Map.of("morningStart", "08:00", "eveningStart", "14:00"), status().isBadRequest());
        JsonNode saved = call(put("/api/ward/shifts"), admin, Map.of("morningStart", "08:00", "eveningStart", "14:00", "nightStart", "20:00"),
                status().isOk());
        assertThat(saved.get("nightStart").asText()).startsWith("20:00");
        call(get("/api/ward/shifts"), login("reception@patilhospital.demo"), null, status().isForbidden());
    }
}
