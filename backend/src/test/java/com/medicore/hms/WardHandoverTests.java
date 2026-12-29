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
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Nurse shift handover: SBAR notes written by the outgoing nurse, received by another nurse, corrected by amendment. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class WardHandoverTests extends ClinicalTestSupport {

    private String wardId(Cookie session, String name) throws Exception {
        for (JsonNode w : call(get("/api/ward/wards"), session, null, status().isOk())) {
            if (w.get("name").asText().equals(name)) return w.get("id").asText();
        }
        throw new AssertionError("Ward not found: " + name);
    }

    private JsonNode row(JsonNode board, String admission) {
        for (JsonNode p : board.get("patients")) if (p.get("admissionId").asText().equals(admission)) return p;
        throw new AssertionError("Patient not on the handover board");
    }

    private String medicine(Cookie doctor, String q) throws Exception {
        return call(get("/api/medicines?q=" + q), doctor, null, status().isOk()).get(0).get("id").asText();
    }

    @Test
    void outgoingNurseWritesIncomingNurseReceives() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie nurse2 = login("nurse2@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String patient = newPatient(reception, "Handover", "FEMALE", "1975-12-12");
        String admission = admit(reception, nurse, patient, "Dr. Sharad Patil", "General ward (female)", "Dengue fever");
        String ward = wardId(nurse, "General ward (female)");

        // What the board brings together: vitals with NEWS2, medicines this shift, diet, tasks
        call(post("/api/ward/admissions/" + admission + "/vitals"), nurse, WardChartTests.set(22, 95, false, 105, 70, 95, "ALERT", 38.4),
                status().isOk());
        Map<String, Object> order = new HashMap<>(Map.of("medicineId", medicine(doctor, "Paracetamol"), "dose", "650 mg", "route", "PO",
                "frequency", "Q4H", "startAt", Instant.now().minus(Duration.ofMinutes(10)).toString(), "days", 3));
        call(post("/api/medication/admissions/" + admission + "/orders"), doctor, order, status().isOk());
        call(post("/api/diet/admissions/" + admission), doctor, Map.of("diet", "SOFT", "notes", "Plenty of fluids"), status().isOk());
        JsonNode task = call(post("/api/ward/admissions/" + admission + "/tasks"), nurse,
                Map.of("description", "CBC sample at 6 am", "dueAt", Instant.now().plus(Duration.ofHours(5)).toString()), status().isOk());
        call(post("/api/ward/admissions/" + admission + "/tasks"), reception, Map.of("description", "x"), status().isForbidden());
        call(post("/api/ward/admissions/" + admission + "/tasks"), nurse, Map.of("description", ""), status().isBadRequest());

        JsonNode board = call(get("/api/ward/wards/" + ward + "/handover"), nurse, null, status().isOk());
        assertThat(board.get("canWrite").asBoolean()).isTrue();
        JsonNode p = row(board, admission);
        assertThat(p.get("latest").get("news2").get("score").asInt()).isEqualTo(6);
        assertThat(p.get("latest").get("news2").get("risk").asText()).isEqualTo("MEDIUM");
        assertThat(p.get("diet").get("diet").asText()).isEqualTo("SOFT");
        assertThat(p.get("diet").get("nameMr").asText()).isNotBlank();
        assertThat(p.get("tasks").get(0).get("description").asText()).isEqualTo("CBC sample at 6 am");
        assertThat(p.get("medicines").size() + p.get("dosesNextShift").asInt()).isPositive();
        assertThat(p.get("note").isNull()).isTrue();
        call(get("/api/ward/wards/" + ward + "/handover"), reception, null, status().isForbidden());
        call(get("/api/ward/wards/" + ward + "/handover"), login("doctor@hospital-b.demo"), null, status().isNotFound());

        // Tasks are ticked off once, never deleted
        JsonNode done = call(post("/api/ward/tasks/" + task.get("id").asText() + "/done"), nurse2, null, status().isOk());
        assertThat(done.get("doneByName").asText()).isEqualTo("Kavita Sonawane");
        call(post("/api/ward/tasks/" + task.get("id").asText() + "/done"), nurse, null, status().isConflict());

        // Writing: nurses only, one note per patient per shift, the situation is required
        String notes = "/api/ward/admissions/" + admission + "/handovers";
        Map<String, Object> sbar = Map.of("situation", "Fever 38.4, pulse 95. NEWS2 6.", "background", "Day 1, dengue, platelets 80,000.",
                "assessment", "Medium risk, needs closer watch.", "recommendation", "Hourly vitals. CBC at 6 am. Call doctor if BP below 100.");
        call(post(notes), doctor, sbar, status().isForbidden());
        call(post(notes), nurse, Map.of("situation", " "), status().isBadRequest());
        JsonNode written = call(post(notes), nurse, sbar, status().isOk());
        String noteId = written.get("id").asText();
        assertThat(written.get("writtenByName").asText()).isEqualTo("Rekha Patil");
        assertThat(written.get("receivedAt").isNull()).isTrue();
        assertThat(written.get("canReceive").asBoolean()).isFalse();
        call(post(notes), nurse2, sbar, status().isConflict());
        // Not for a shift two shifts ago, nor one that has not started
        JsonNode shifts = call(get("/api/ward/shifts"), nurse, null, status().isOk());
        LocalDate today = LocalDate.parse(shifts.get("current").get("date").asText());
        call(post(notes), nurse, with(sbar, "shiftDate", today.minusDays(1).toString(), "shift", shifts.get("current").get("shift").asText()),
                status().isBadRequest());
        call(post(notes), nurse, with(sbar, "shiftDate", today.plusDays(1).toString(), "shift", "MORNING"), status().isBadRequest());

        // Receiving: another nurse, once
        call(post("/api/ward/handovers/" + noteId + "/receive"), nurse, null, status().isBadRequest());
        call(post("/api/ward/handovers/" + noteId + "/receive"), doctor, null, status().isForbidden());
        call(post("/api/ward/handovers/" + noteId + "/receive"), login("doctor@hospital-b.demo"), null, status().isForbidden());
        JsonNode received = call(post("/api/ward/handovers/" + noteId + "/receive"), nurse2, null, status().isOk());
        assertThat(received.get("receivedByName").asText()).isEqualTo("Kavita Sonawane");
        assertThat(received.get("receivedAt").isNull()).isFalse();
        call(post("/api/ward/handovers/" + noteId + "/receive"), nurse2, null, status().isConflict());

        // Corrected only by amendment with a reason; the earlier text is kept
        String amend = "/api/ward/handovers/" + noteId + "/amend";
        Map<String, Object> corrected = with(sbar, "situation", "Fever 38.4, pulse 95, BP 105/70. NEWS2 6.", "reason", "");
        call(post(amend), nurse, corrected, status().isBadRequest());
        call(post(amend), nurse, with(sbar, "reason", "Same text"), status().isBadRequest());
        call(post(amend), doctor, with(corrected, "reason", "BP left out"), status().isForbidden());
        JsonNode amended = call(post(amend), nurse, with(corrected, "reason", "BP left out"), status().isOk());
        assertThat(amended.get("situation").asText()).contains("BP 105/70");
        assertThat(amended.get("amendmentCount").asInt()).isEqualTo(1);
        assertThat(amended.get("receivedByName").asText()).isEqualTo("Kavita Sonawane");
        JsonNode history = call(get("/api/ward/handovers/" + noteId + "/amendments"), doctor, null, status().isOk());
        assertThat(history.get(0).get("previous").get("situation").asText()).isEqualTo("Fever 38.4, pulse 95. NEWS2 6.");
        assertThat(history.get(0).get("reason").asText()).isEqualTo("BP left out");

        // History per patient, readable by doctors, not by another hospital
        JsonNode all = call(get(notes), doctor, null, status().isOk());
        assertThat(all).hasSize(1);
        assertThat(all.get(0).get("id").asText()).isEqualTo(noteId);
        call(get(notes), login("doctor@hospital-b.demo"), null, status().isNotFound());
        call(get("/api/ward/handovers/" + noteId + "/amendments"), login("doctor@hospital-b.demo"), null, status().isNotFound());

        board = call(get("/api/ward/wards/" + ward + "/handover"), nurse2, null, status().isOk());
        assertThat(row(board, admission).get("note").get("id").asText()).isEqualTo(noteId);
        assertThat(board.get("received").asInt()).isPositive();
        dischargeAndFreeBed(doctor, nurse, admission);
    }

    @Test
    void theIncomingNurseCanReceiveTheWholeWard() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie nurse2 = login("nurse2@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String a1 = admit(reception, nurse, newPatient(reception, "Wardone", "MALE", "1970-01-01"), "Dr. Sharad Patil", "Semi-special", "Fever");
        String a2 = admit(reception, nurse, newPatient(reception, "Wardtwo", "MALE", "1971-01-01"), "Dr. Sharad Patil", "Semi-special", "Fever");
        String ward = wardId(nurse, "Semi-special rooms");
        call(post("/api/ward/admissions/" + a1 + "/handovers"), nurse, Map.of("situation", "Stable."), status().isOk());
        call(post("/api/ward/admissions/" + a2 + "/handovers"), nurse, Map.of("situation", "Stable too."), status().isOk());
        JsonNode shifts = call(get("/api/ward/shifts"), nurse, null, status().isOk());
        Map<String, Object> slot = Map.of("shiftDate", shifts.get("current").get("date").asText(), "shift", shifts.get("current").get("shift").asText());
        // The writer's own notes are not counted as received
        assertThat(call(post("/api/ward/wards/" + ward + "/handover/receive-all"), nurse, slot, status().isOk()).get("received").asInt()).isZero();
        call(post("/api/ward/wards/" + ward + "/handover/receive-all"), doctor, slot, status().isForbidden());
        assertThat(call(post("/api/ward/wards/" + ward + "/handover/receive-all"), nurse2, slot, status().isOk()).get("received").asInt())
                .isGreaterThanOrEqualTo(2);
        JsonNode board = call(get("/api/ward/wards/" + ward + "/handover"), nurse2, null, status().isOk());
        assertThat(row(board, a1).get("note").get("receivedByName").asText()).isEqualTo("Kavita Sonawane");
        assertThat(row(board, a2).get("note").get("receivedByName").asText()).isEqualTo("Kavita Sonawane");
        dischargeAndFreeBed(doctor, nurse, a1);
        dischargeAndFreeBed(doctor, nurse, a2);
    }

    private static Map<String, Object> with(Map<String, Object> base, Object... kv) {
        Map<String, Object> m = new HashMap<>(base);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
