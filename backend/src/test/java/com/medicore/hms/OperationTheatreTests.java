package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Operation theatre: booking, clashes, consent, the WHO checklist gate, the operation note and the theatre charge. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class OperationTheatreTests extends ClinicalTestSupport {

    private static final String TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();

    private String id(JsonNode list, String field, String value) {
        for (JsonNode n : list) if (n.get(field).asText().startsWith(value)) return n.get("id").asText();
        throw new AssertionError(value + " not found");
    }

    /** A night-time slot, so test runs never clash with the demo day list or each other. */
    private String nightSlot() {
        int minutes = ThreadLocalRandom.current().nextInt(0, 5 * 60);
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }

    private Map<String, String> answers(JsonNode phase) {
        Map<String, String> a = new LinkedHashMap<>();
        for (JsonNode item : phase.get("items")) a.put(item.get("key").asText(), item.get("options").get(0).asText());
        return a;
    }

    @Test
    void surgeryFromBookingToBill() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie surgeon = login("dr.somani@patilhospital.demo");
        Cookie otherDoctor = login("doctor@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie otherHospital = login("admin@hospital-b.demo");

        String patientId = newPatient(reception, "Hernia", "MALE", "1970-02-11");
        String admissionId = admit(reception, nurse, patientId, "Dr. Bhushan Somani", "General ward (male)", "Right inguinal hernia, planned surgery");

        JsonNode rooms = call(get("/api/ot/rooms"), nurse, null, status().isOk());
        String minorOt = id(rooms, "name", "OT-2");
        JsonNode procedures = call(get("/api/ot/procedures"), nurse, null, status().isOk());
        String hernia = id(procedures, "name", "Inguinal hernia repair");
        String slot = nightSlot();

        Map<String, Object> booking = new HashMap<>(Map.of("patientId", patientId, "otRoomId", minorOt, "procedureId", hernia,
                "scheduledDate", TODAY, "startTime", slot, "expectedMinutes", 30,
                "surgeonId", doctorId(nurse, "Dr. Bhushan Somani"), "anaesthetistName", "Dr. Kiran Joshi",
                "anaesthesiaType", "SPINAL", "priority", "ELECTIVE"));
        // Reception sees the board but cannot book; the cashier has no business in theatre
        call(post("/api/ot/surgeries"), reception, booking, status().isForbidden());
        call(get("/api/ot/schedule"), cashier, null, status().isForbidden());

        JsonNode booked = call(post("/api/ot/surgeries"), nurse, booking, status().isCreated());
        String id = booked.get("surgery").get("id").asText();
        assertThat(booked.get("surgery").get("surgeryNumber").asText()).startsWith("OT/");
        assertThat(booked.get("surgery").get("status").asText()).isEqualTo("SCHEDULED");
        // The inpatient's current stay is linked by itself, so the charge can reach the bill
        assertThat(booked.get("surgery").get("admissionId").asText()).isEqualTo(admissionId);
        assertThat(booked.get("surgery").get("chargeAmount").decimalValue()).isEqualByComparingTo("22000");

        // The same theatre at the same time is refused
        Map<String, Object> clash = new HashMap<>(booking);
        clash.put("patientId", newPatient(reception, "Clash", "MALE", "1980-01-01"));
        clash.put("surgeonId", doctorId(nurse, "Dr. Bharat Patil"));
        call(post("/api/ot/surgeries"), nurse, clash, status().isConflict());

        // Reception and the admin see it on the day's board; another hospital does not
        JsonNode board = call(get("/api/ot/schedule?date=" + TODAY), reception, null, status().isOk());
        assertThat(board.toString()).contains(id);
        assertThat(call(get("/api/ot/schedule?date=" + TODAY), otherHospital, null, status().isOk()).toString()).doesNotContain(id);
        call(get("/api/ot/surgeries/" + id), login("doctor@hospital-b.demo"), null, status().isNotFound());
        call(get("/api/ot/surgeries/" + id), reception, null, status().isForbidden());

        // No theatre without consent
        call(post("/api/ot/surgeries/" + id + "/start"), nurse, null, status().isBadRequest());
        call(post("/api/ot/surgeries/" + id + "/consent"), nurse, Map.of("givenBy", "Patient himself", "relationship", "Self",
                "consentAt", Instant.now().minusSeconds(3600).toString(), "witness", "Rekha Patil"), status().isOk());
        // A recorded consent is not silently replaced
        call(post("/api/ot/surgeries/" + id + "/consent"), nurse, Map.of("givenBy", "Someone", "relationship", "Son",
                "consentAt", Instant.now().minusSeconds(3600).toString(), "witness", "Rekha Patil"), status().isBadRequest());
        // The theatre also needs the signed consent forms for the operation and for anaesthesia
        call(post("/api/ot/surgeries/" + id + "/start"), nurse, null, status().isBadRequest());
        signedConsent(nurse, patientId, id, "SURGERY");
        signedConsent(nurse, patientId, id, "ANAESTHESIA");
        JsonNode inTheatre = call(post("/api/ot/surgeries/" + id + "/start"), nurse, null, status().isOk());
        assertThat(inTheatre.get("surgery").get("status").asText()).isEqualTo("IN_THEATRE");

        // The checklist gates completion, in order, every item ticked
        call(post("/api/ot/surgeries/" + id + "/complete"), nurse, null, status().isBadRequest());
        JsonNode checklist = inTheatre.get("checklist");
        call(post("/api/ot/surgeries/" + id + "/checklist/TIME_OUT"), nurse,
                Map.of("answers", answers(checklist.get(1))), status().isBadRequest());
        Map<String, String> partial = answers(checklist.get(0));
        partial.remove("pulse_oximeter");
        call(post("/api/ot/surgeries/" + id + "/checklist/SIGN_IN"), nurse, Map.of("answers", partial), status().isBadRequest());
        Map<String, String> allergy = answers(checklist.get(0));
        allergy.put("allergy", "YES");
        call(post("/api/ot/surgeries/" + id + "/checklist/SIGN_IN"), nurse, Map.of("answers", allergy), status().isBadRequest());
        call(post("/api/ot/surgeries/" + id + "/checklist/SIGN_IN"), nurse, Map.of("answers", answers(checklist.get(0))), status().isOk());
        call(post("/api/ot/surgeries/" + id + "/checklist/SIGN_IN"), nurse, Map.of("answers", answers(checklist.get(0))), status().isConflict());
        call(post("/api/ot/surgeries/" + id + "/checklist/TIME_OUT"), surgeon, Map.of("answers", answers(checklist.get(1))), status().isOk());
        call(post("/api/ot/surgeries/" + id + "/complete"), nurse, null, status().isBadRequest());

        // Only the operating surgeon writes the note
        Map<String, Object> note = new HashMap<>(Map.of("procedureDone", "Right Lichtenstein mesh hernioplasty",
                "findings", "Indirect inguinal hernia, sac reduced", "implants", "Polypropylene mesh 15 x 7.5 cm",
                "bloodLossMl", 50, "postOpInstructions", "Nil by mouth for 4 hours, then liquids. Walk in the evening."));
        call(put("/api/ot/surgeries/" + id + "/note"), otherDoctor, note, status().isForbidden());
        call(put("/api/ot/surgeries/" + id + "/note"), nurse, note, status().isForbidden());
        call(put("/api/ot/surgeries/" + id + "/note"), surgeon, note, status().isOk());

        call(post("/api/ot/surgeries/" + id + "/checklist/SIGN_OUT"), nurse, Map.of("answers", answers(checklist.get(2))), status().isOk());
        JsonNode done = call(post("/api/ot/surgeries/" + id + "/complete"), nurse, null, status().isOk());
        assertThat(done.get("surgery").get("status").asText()).isEqualTo("COMPLETED");
        assertThat(done.get("chargePosted").asBoolean()).isTrue();

        // The charge is on the bill once, and stays once
        call(post("/api/ot/surgeries/" + id + "/complete"), nurse, null, status().isConflict());
        JsonNode bill = call(get("/api/ipd/admissions/" + admissionId), cashier, null, status().isOk()).get("bill");
        int otCharges = 0;
        for (JsonNode c : bill.get("charges")) {
            if (c.get("category").asText().equals("OT")) {
                otCharges++;
                assertThat(c.get("amount").decimalValue()).isEqualByComparingTo("22000");
            }
        }
        assertThat(otCharges).isEqualTo(1);
        assertThat(bill.get("byCategory").get("OT").decimalValue()).isEqualByComparingTo("22000");
        call(put("/api/ot/surgeries/" + id + "/charge"), admin, Map.of("chargeAmount", 1000), status().isBadRequest());

        // Signed operation note: a change needs a reason and keeps the old version
        call(post("/api/ot/surgeries/" + id + "/note/sign"), surgeon, null, status().isOk());
        note.put("bloodLossMl", 80);
        call(put("/api/ot/surgeries/" + id + "/note"), surgeon, note, status().isBadRequest());
        note.put("amendmentReason", "Swab weight recounted");
        JsonNode amended = call(put("/api/ot/surgeries/" + id + "/note"), surgeon, note, status().isOk());
        assertThat(amended.get("note").get("bloodLossMl").asInt()).isEqualTo(80);
        assertThat(amended.get("note").get("amendmentCount").asInt()).isEqualTo(1);
        JsonNode history = call(get("/api/ot/surgeries/" + id + "/amendments"), nurse, null, status().isOk());
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("previous").get("bloodLossMl").asInt()).isEqualTo(50);

        dischargeAndFreeBed(surgeon, nurse, admissionId);
    }

    @Test
    void cancellingFreesTheSlotAndNeedsAReason() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("dr.pratibha@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        String patientId = newPatient(reception, "Daycare", "FEMALE", "1990-08-08");
        String room = id(call(get("/api/ot/rooms"), doctor, null, status().isOk()), "name", "OT-2");
        String dc = id(call(get("/api/ot/procedures"), doctor, null, status().isOk()), "name", "Dilatation and curettage");
        String tomorrow = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(1).toString();
        Map<String, Object> booking = new HashMap<>(Map.of("patientId", patientId, "otRoomId", room, "procedureId", dc,
                "scheduledDate", tomorrow, "startTime", nightSlot(), "surgeonId", doctorId(doctor, "Dr. Pratibha Patil"),
                "anaesthesiaType", "SEDATION", "priority", "ELECTIVE"));
        JsonNode booked = call(post("/api/ot/surgeries"), doctor, booking, status().isCreated());
        String id = booked.get("surgery").get("id").asText();
        assertThat(booked.get("surgery").get("admissionId").isNull()).isTrue();
        assertThat(booked.get("surgery").get("expectedMinutes").asInt()).isEqualTo(30);

        // A past date is refused; the admin may agree a different charge before the surgery
        Map<String, Object> past = new HashMap<>(booking);
        past.put("scheduledDate", "2020-01-01");
        call(post("/api/ot/surgeries"), doctor, past, status().isBadRequest());
        call(put("/api/ot/surgeries/" + id + "/charge"), doctor, Map.of("chargeAmount", 5000), status().isForbidden());
        JsonNode charged = call(put("/api/ot/surgeries/" + id + "/charge"), admin, Map.of("chargeAmount", 5000), status().isOk());
        assertThat(charged.get("chargeAmount").decimalValue()).isEqualByComparingTo("5000");

        // Tomorrow's surgery cannot go into theatre today
        call(post("/api/ot/surgeries/" + id + "/consent"), doctor, Map.of("givenBy", "Patient herself", "relationship", "Self",
                "consentAt", Instant.now().toString(), "witness", "Rekha Patil"), status().isOk());
        signedConsent(doctor, patientId, id, "SURGERY");
        signedConsent(doctor, patientId, id, "ANAESTHESIA");
        call(post("/api/ot/surgeries/" + id + "/start"), doctor, null, status().isBadRequest());

        call(post("/api/ot/surgeries/" + id + "/cancel"), doctor, Map.of("reason", ""), status().isBadRequest());
        JsonNode cancelled = call(post("/api/ot/surgeries/" + id + "/cancel"), doctor,
                Map.of("reason", "Patient has fever, postponed"), status().isOk());
        assertThat(cancelled.get("surgery").get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("surgery").get("cancelReason").asText()).isEqualTo("Patient has fever, postponed");
        call(post("/api/ot/surgeries/" + id + "/start"), doctor, null, status().isBadRequest());

        // The same slot can now be booked again
        String again = call(post("/api/ot/surgeries"), doctor, booking, status().isCreated()).get("surgery").get("id").asText();
        call(post("/api/ot/surgeries/" + again + "/cancel"), doctor, Map.of("reason", "Test booking"), status().isOk());
    }

    @Test
    void onlyTheAdminKeepsTheProcedureList() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String name = "Test procedure " + ThreadLocalRandom.current().nextInt(1_000_000);
        Map<String, Object> proc = Map.of("name", name, "speciality", "General Surgery", "typicalMinutes", 40, "defaultCharge", 7500);
        call(post("/api/ot/procedures"), doctor, proc, status().isForbidden());
        JsonNode created = call(post("/api/ot/procedures"), admin, proc, status().isCreated());
        call(post("/api/ot/procedures"), admin, proc, status().isConflict());
        call(put("/api/ot/procedures/" + created.get("id").asText()), admin,
                Map.of("name", name, "speciality", "General Surgery", "typicalMinutes", 40, "defaultCharge", 8000, "active", false),
                status().isOk());
        assertThat(call(get("/api/ot/procedures"), doctor, null, status().isOk()).toString()).doesNotContain(name);
        assertThat(call(get("/api/ot/procedures?all=true"), admin, null, status().isOk()).toString()).contains(name);
        // Another hospital cannot change it
        call(put("/api/ot/procedures/" + created.get("id").asText()), login("admin@hospital-b.demo"), proc, status().isNotFound());
    }
}
