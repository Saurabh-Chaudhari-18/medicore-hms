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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The patient's language and WhatsApp agreement, and WhatsApp messages with their log. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class PatientMessagingTests {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private Cookie login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", DemoDataSeeder.DEMO_PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("MC_SESSION");
    }

    private JsonNode call(MockHttpServletRequestBuilder request, Cookie session, Object body, ResultMatcher expected)
            throws Exception {
        request.cookie(session);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        String response = mvc.perform(request).andExpect(expected).andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? json.createObjectNode() : json.readTree(response);
    }

    private static String phone() {
        return "9" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
    }

    private Map<String, Object> form(String phone, String language, Boolean consent) {
        Map<String, Object> f = new HashMap<>();
        f.put("firstName", "Msg");
        f.put("lastName", "Test" + phone.substring(5));
        f.put("gender", "FEMALE");
        f.put("dateOfBirth", "1984-02-10");
        f.put("phone", phone);
        if (language != null) f.put("preferredLanguage", language);
        if (consent != null) f.put("whatsappConsent", consent);
        return f;
    }

    private String doctorId(Cookie session, String name) throws Exception {
        for (JsonNode d : call(get("/api/doctors"), session, null, status().isOk())) {
            if (d.get("fullName").asText().equals(name)) return d.get("id").asText();
        }
        throw new AssertionError("Doctor not found: " + name);
    }

    private JsonNode walkIn(Cookie reception, String patientId) throws Exception {
        return call(post("/api/appointments"), reception,
                Map.of("patientId", patientId, "doctorId", doctorId(reception, "Dr. Sharad Patil"), "walkIn", true),
                status().isCreated());
    }

    private int logCount(String patientId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM whatsapp_messages WHERE patient_id = ?::uuid", Integer.class, patientId);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------ 1. language and consent on the record

    @Test
    void languageAndConsentAreRecordedWithWhoAndWhen() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie otherHospital = login("admin@hospital-b.demo");

        // Older screens that send neither field: Marathi, and no WhatsApp until asked.
        JsonNode plain = call(post("/api/patients"), reception, form(phone(), null, null), status().isCreated());
        assertThat(plain.get("preferredLanguage").asText()).isEqualTo("mr");
        assertThat(plain.get("whatsappConsent").asBoolean()).isFalse();

        String number = phone();
        JsonNode p = call(post("/api/patients"), reception, form(number, "en", true), status().isCreated());
        String id = p.get("id").asText();
        assertThat(p.get("preferredLanguage").asText()).isEqualTo("en");
        assertThat(p.get("whatsappConsent").asBoolean()).isTrue();
        assertThat(p.get("whatsappConsentAt").isNull()).isFalse();
        Integer audited = jdbc.queryForObject(
                "SELECT count(*) FROM audit_events WHERE entity_id = ?::uuid AND action = 'WHATSAPP_CONSENT_GIVEN'", Integer.class, id);
        assertThat(audited).isEqualTo(1);

        // Any staff role may read the language (for printouts); only that, and only in its own hospital.
        JsonNode comm = call(get("/api/patients/" + id + "/communication"), nurse, null, status().isOk());
        assertThat(comm.get("preferredLanguage").asText()).isEqualTo("en");
        assertThat(comm.get("whatsappConsentByName").asText()).isEqualTo("Rohan Mahajan");
        assertThat(comm.has("phone")).isFalse();
        call(get("/api/patients/" + id + "/communication"), otherHospital, null, status().isNotFound());

        // A new mobile number: the earlier yes does not carry over unless reception asks again.
        Map<String, Object> edit = form(phone(), "mr", null);
        JsonNode changed = call(put("/api/patients/" + id), reception, edit, status().isOk());
        assertThat(changed.get("preferredLanguage").asText()).isEqualTo("mr");
        assertThat(changed.get("whatsappConsent").asBoolean()).isFalse();
        Integer withdrawn = jdbc.queryForObject(
                "SELECT count(*) FROM audit_events WHERE entity_id = ?::uuid AND action = 'WHATSAPP_CONSENT_WITHDRAWN'", Integer.class, id);
        assertThat(withdrawn).isEqualTo(1);

        edit.put("whatsappConsent", true);
        assertThat(call(put("/api/patients/" + id), reception, edit, status().isOk()).get("whatsappConsent").asBoolean()).isTrue();

        Map<String, Object> bad = form(phone(), "hi", false);
        JsonNode error = call(post("/api/patients"), reception, bad, status().isBadRequest());
        assertThat(error.get("fields").get("preferredLanguage").asText()).contains("Marathi");
    }

    // ------------------------------------------------------------------ 2. WhatsApp messages

    @Test
    void noMessageWithoutTheConsentOfThePatient() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        JsonNode p = call(post("/api/patients"), reception, form(phone(), "mr", false), status().isCreated());
        String id = p.get("id").asText();
        String appointment = walkIn(reception, id).get("id").asText();

        JsonNode consent = call(get("/api/whatsapp/consent?patientIds=" + id), reception, null, status().isOk());
        assertThat(consent.get(0).get("allowed").asBoolean()).isFalse();
        assertThat(consent.get(0).get("reason").asText()).contains("has not agreed");

        JsonNode preview = call(get("/api/whatsapp/preview?type=APPOINTMENT_CONFIRMATION&refId=" + appointment), reception, null, status().isOk());
        assertThat(preview.get("allowed").asBoolean()).isFalse();
        assertThat(preview.get("reason").asText()).contains("has not agreed");

        JsonNode refused = call(post("/api/whatsapp/send"), reception,
                Map.of("type", "APPOINTMENT_CONFIRMATION", "refId", appointment), status().isBadRequest());
        assertThat(refused.get("message").asText()).contains("has not agreed");
        assertThat(logCount(id)).isZero();
    }

    @Test
    void messageInThePatientsLanguageToTheirOwnNumberAndLogged() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");

        String marathiPhone = phone();
        String marathi = call(post("/api/patients"), reception, form(marathiPhone, "mr", true), status().isCreated()).get("id").asText();
        String english = call(post("/api/patients"), reception, form(phone(), "en", true), status().isCreated()).get("id").asText();
        JsonNode visitMr = walkIn(reception, marathi);
        JsonNode visitEn = walkIn(reception, english);

        JsonNode mr = call(get("/api/whatsapp/preview?type=APPOINTMENT_CONFIRMATION&refId=" + visitMr.get("id").asText()),
                reception, null, status().isOk());
        assertThat(mr.get("allowed").asBoolean()).isTrue();
        assertThat(mr.get("language").asText()).isEqualTo("mr");
        assertThat(mr.get("text").asText()).startsWith("नमस्कार").contains("टोकन क्रमांक")
                .contains("Dr. Sharad Patil").doesNotContain("{");
        JsonNode en = call(get("/api/whatsapp/preview?type=APPOINTMENT_CONFIRMATION&refId=" + visitEn.get("id").asText()),
                reception, null, status().isOk());
        assertThat(en.get("text").asText()).startsWith("Namaste").contains("Token number: " + visitEn.get("tokenNumber").asInt());

        // Sending: the link goes to the number on the record, and the message is logged.
        JsonNode sent = call(post("/api/whatsapp/send"), reception,
                Map.of("type", "APPOINTMENT_CONFIRMATION", "refId", visitMr.get("id").asText()), status().isOk());
        assertThat(sent.get("url").asText()).startsWith("https://wa.me/91" + marathiPhone + "?text=");
        assertThat(logCount(marathi)).isEqualTo(1);
        JsonNode log = call(get("/api/whatsapp/messages?patientId=" + marathi), reception, null, status().isOk());
        assertThat(log).hasSize(1);
        assertThat(log.get(0).get("type").asText()).isEqualTo("APPOINTMENT_CONFIRMATION");
        assertThat(log.get(0).get("phone").asText()).isEqualTo(marathiPhone);
        assertThat(log.get(0).get("sentByName").asText()).isEqualTo("Rohan Mahajan");
        assertThat(log.get(0).get("body").asText()).startsWith("नमस्कार");
        assertThat(call(get("/api/whatsapp/preview?type=APPOINTMENT_CONFIRMATION&refId=" + visitMr.get("id").asText()),
                reception, null, status().isOk()).get("lastSentAt").isNull()).isFalse();

        // Prescription: written by the doctor, in Marathi words for the patient.
        String consultation = call(post("/api/consultations"), doctor, Map.of("appointmentId", visitMr.get("id").asText()),
                status().isOk()).get("id").asText();
        call(post("/api/whatsapp/send"), doctor, Map.of("type", "PRESCRIPTION", "refId", consultation), status().isBadRequest());
        call(put("/api/consultations/" + consultation), doctor, Map.of("diagnosis", "Viral fever",
                "followUpDate", com.medicore.hms.common.IndiaTime.today().plusDays(5).toString(),
                "prescription", List.of(Map.of("medicineName", "Paracetamol 650 mg Tablet", "dose", "1 tablet",
                        "frequency", "1-0-1", "duration", "3 days", "instructions", "After food"))), status().isOk());
        call(post("/api/consultations/" + consultation + "/finalize"), doctor, null, status().isOk());
        JsonNode rx = call(post("/api/whatsapp/send"), doctor, Map.of("type", "PRESCRIPTION", "refId", consultation), status().isOk());
        assertThat(rx.get("text").asText()).contains("सकाळी १ गोळी, रात्री १ गोळी · जेवणानंतर · ३ दिवस").contains("पुढील तपासणी");
        JsonNode directions = call(get("/api/prescriptions/" + consultation + "/directions"), doctor, null, status().isOk());
        assertThat(directions.get("items").get(0).get("marathi").asText()).isEqualTo("सकाळी १ गोळी, रात्री १ गोळी · जेवणानंतर · ३ दिवस");
        call(get("/api/prescriptions/" + consultation + "/directions"), reception, null, status().isForbidden());

        // Reception sees in the log that a prescription went, but not what it said.
        JsonNode asReception = call(get("/api/whatsapp/messages?patientId=" + marathi), reception, null, status().isOk());
        assertThat(asReception).hasSize(2);
        assertThat(asReception.get(0).get("type").asText()).isEqualTo("PRESCRIPTION");
        assertThat(asReception.get(0).get("body").isNull()).isTrue();
        assertThat(call(get("/api/whatsapp/messages?patientId=" + marathi), doctor, null, status().isOk())
                .get(0).get("body").asText()).contains("Paracetamol");

        // Roles: each message only from the desk that handles it.
        call(post("/api/whatsapp/send"), cashier, Map.of("type", "APPOINTMENT_CONFIRMATION", "refId", visitMr.get("id").asText()),
                status().isForbidden());
        call(post("/api/whatsapp/send"), reception, Map.of("type", "PRESCRIPTION", "refId", consultation), status().isForbidden());
        call(get("/api/whatsapp/preview?type=PRESCRIPTION&refId=" + consultation), reception, null, status().isForbidden());
        call(get("/api/whatsapp/preview?type=PRESCRIPTION&refId=" + consultation), cashier, null, status().isForbidden());
        call(get("/api/whatsapp/messages?patientId=" + marathi), cashier, null, status().isForbidden());
        call(get("/api/whatsapp/messages"), reception, null, status().isForbidden());
        assertThat(logCount(marathi)).isEqualTo(2);

        // OPD receipt from the cashier.
        JsonNode invoice = call(post("/api/invoices"), cashier, Map.of("appointmentId", visitMr.get("id").asText()), status().isOk());
        JsonNode paid = call(post("/api/invoices/" + invoice.get("id").asText() + "/payments"), cashier,
                Map.of("amount", invoice.get("total").asText(), "mode", "CASH", "idempotencyKey", UUID.randomUUID().toString()),
                status().isOk());
        String paymentId = paid.get("payments").get(0).get("id").asText();
        JsonNode receipt = call(post("/api/whatsapp/send"), cashier, Map.of("type", "OPD_RECEIPT", "refId", paymentId), status().isOk());
        assertThat(receipt.get("text").asText()).contains("पावती क्रमांक").contains("बाकी ₹0");
    }

    @Test
    void anotherHospitalCannotMessageOrSeeThesePatients() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie otherAdmin = login("admin@hospital-b.demo");
        String id = call(post("/api/patients"), reception, form(phone(), "mr", true), status().isCreated()).get("id").asText();
        String appointment = walkIn(reception, id).get("id").asText();

        call(get("/api/whatsapp/preview?type=APPOINTMENT_CONFIRMATION&refId=" + appointment), otherAdmin, null, status().isNotFound());
        call(post("/api/whatsapp/send"), otherAdmin, Map.of("type", "APPOINTMENT_CONFIRMATION", "refId", appointment), status().isNotFound());
        assertThat(call(get("/api/whatsapp/consent?patientIds=" + id), otherAdmin, null, status().isOk())).isEmpty();
        assertThat(call(get("/api/whatsapp/messages?patientId=" + id), otherAdmin, null, status().isOk())).isEmpty();
        assertThat(logCount(id)).isZero();
    }

    @Test
    void adminEditsTheWordingWithKnownPlaceholdersOnly() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie otherAdmin = login("admin@hospital-b.demo");

        call(get("/api/whatsapp/templates"), reception, null, status().isForbidden());
        call(put("/api/whatsapp/templates/FOLLOW_UP_REMINDER/mr"), reception, Map.of("body", "x"), status().isForbidden());

        JsonNode bad = call(put("/api/whatsapp/templates/FOLLOW_UP_REMINDER/mr"), admin,
                Map.of("body", "नमस्कार {patient}, निदान {diagnosis}"), status().isBadRequest());
        assertThat(bad.get("message").asText()).contains("{diagnosis}").contains("{patient}");
        call(put("/api/whatsapp/templates/FOLLOW_UP_REMINDER/xx"), admin, Map.of("body", "Hi {patient}"), status().isBadRequest());

        JsonNode saved = call(put("/api/whatsapp/templates/FOLLOW_UP_REMINDER/mr"), admin,
                Map.of("body", "नमस्कार {patient}, {date} ला तपासणीला या. {hospital}"), status().isOk());
        assertThat(saved.get("customised").asBoolean()).isTrue();

        // The new wording is used for the next message, and only in this hospital.
        String id = call(post("/api/patients"), reception, form(phone(), "mr", true), status().isCreated()).get("id").asText();
        String consultation = finalizedVisit(reception, login("doctor@patilhospital.demo"), id);
        JsonNode preview = call(get("/api/whatsapp/preview?type=FOLLOW_UP_REMINDER&refId=" + consultation), reception, null, status().isOk());
        assertThat(preview.get("text").asText()).contains("तपासणीला या");
        assertThat(call(get("/api/whatsapp/templates"), otherAdmin, null, status().isOk()).toString()).doesNotContain("तपासणीला या");

        JsonNode sample = call(post("/api/whatsapp/templates/preview"), admin,
                Map.of("type", "FOLLOW_UP_REMINDER", "language", "mr", "body", "नमस्कार {patient}, {date}"), status().isOk());
        assertThat(sample.get("text").asText()).contains("सुनीता पवार");

        JsonNode reset = call(delete("/api/whatsapp/templates/FOLLOW_UP_REMINDER/mr"), admin, null, status().isOk());
        assertThat(reset.get("customised").asBoolean()).isFalse();
    }

    // ------------------------------------------------------------------ 4. follow-up desk

    @Test
    void followUpDueTomorrowIsOnTheDeskAndReceptionMarksIt() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie otherAdmin = login("admin@hospital-b.demo");
        String patient = call(post("/api/patients"), reception, form(phone(), "mr", true), status().isCreated()).get("id").asText();
        String consultation = finalizedVisit(reception, doctor, patient, 1);

        JsonNode desk = call(get("/api/follow-up-desk"), reception, null, status().isOk());
        JsonNode item = find(desk.get("followUps"), consultation);
        assertThat(item).as("follow-up due tomorrow on the desk").isNotNull();
        assertThat(item.get("overdueDays").asInt()).isEqualTo(-1);
        assertThat(item.get("whatsappAllowed").asBoolean()).isTrue();
        assertThat(item.get("messageType").asText()).isEqualTo("FOLLOW_UP_REMINDER");
        assertThat(item.toString()).doesNotContain("Hypertension");   // no diagnosis for reception

        JsonNode sent = call(post("/api/whatsapp/send"), reception, Map.of("type", "FOLLOW_UP_REMINDER", "refId", consultation), status().isOk());
        assertThat(sent.get("text").asText()).contains("पुढील तपासणीची तारीख");
        call(post("/api/follow-up-desk/marks"), reception,
                Map.of("itemType", "FOLLOW_UP", "refId", consultation, "outcome", "NOT_REACHABLE", "note", "No answer"), status().isNoContent());
        call(post("/api/follow-up-desk/marks"), reception,
                Map.of("itemType", "FOLLOW_UP", "refId", consultation, "outcome", "COLLECTED"), status().isBadRequest());
        call(post("/api/follow-up-desk/marks"), cashier,
                Map.of("itemType", "FOLLOW_UP", "refId", consultation, "outcome", "CONTACTED"), status().isForbidden());
        call(post("/api/follow-up-desk/marks"), otherAdmin,
                Map.of("itemType", "FOLLOW_UP", "refId", consultation, "outcome", "CONTACTED"), status().isNotFound());
        call(get("/api/follow-up-desk"), cashier, null, status().isForbidden());

        item = find(call(get("/api/follow-up-desk"), reception, null, status().isOk()).get("followUps"), consultation);
        assertThat(item.get("outcome").asText()).isEqualTo("NOT_REACHABLE");
        assertThat(item.get("outcomeNote").asText()).isEqualTo("No answer");
        assertThat(item.get("lastMessageAt").isNull()).isFalse();
        assertThat(find(call(get("/api/follow-up-desk"), otherAdmin, null, status().isOk()).get("followUps"), consultation)).isNull();

        // Once the patient is booked again, the follow-up leaves the desk by itself.
        call(post("/api/appointments"), reception, Map.of("patientId", patient, "doctorId", doctorId(reception, "Dr. Sharad Patil"),
                "walkIn", false, "date", com.medicore.hms.common.IndiaTime.today().plusDays(1).toString(), "time", "10:00"), status().isCreated());
        assertThat(find(call(get("/api/follow-up-desk"), reception, null, status().isOk()).get("followUps"), consultation)).isNull();
    }

    // ------------------------------------------------------------------ 5. owner's daily summary

    @Test
    void dailySummaryGoesOnlyToTheOwnersNumberAndIsLogged() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        call(get("/api/daily-summary"), reception, null, status().isForbidden());
        call(post("/api/daily-summary/send"), reception, null, status().isForbidden());
        call(put("/api/whatsapp/settings"), admin, Map.of("ownerPhone", "12345"), status().isBadRequest());
        call(put("/api/whatsapp/settings"), admin, Map.of("hospitalNameMr", "पाटील हॉस्पिटल, चोपडा",
                "ownerName", "Dr. Sharad Patil (owner)", "ownerPhone", "9800000090", "ownerLanguage", "en"), status().isOk());

        JsonNode s = call(get("/api/daily-summary"), admin, null, status().isOk());
        assertThat(s.get("bedsTotal").asInt()).isPositive();
        assertThat(s.get("collections")).hasSize(3);
        assertThat(s.get("ownerPhoneMasked").asText()).isEqualTo("XXXXXX0090");
        assertThat(s.get("message").asText()).contains("OPD:").contains("Collections:").contains("Pharmacy:");
        assertThat(s.toString()).doesNotContain("9800000090");

        Integer before = jdbc.queryForObject("SELECT count(*) FROM whatsapp_messages WHERE message_type = 'DAILY_SUMMARY'", Integer.class);
        JsonNode sent = call(post("/api/daily-summary/send"), admin, null, status().isOk());
        assertThat(sent.get("url").asText()).startsWith("https://wa.me/919800000090?text=");
        Integer after = jdbc.queryForObject("SELECT count(*) FROM whatsapp_messages WHERE message_type = 'DAILY_SUMMARY'", Integer.class);
        assertThat(after).isEqualTo(before + 1);
        // The daily summary cannot be pushed through the patient message route to some other number.
        call(post("/api/whatsapp/send"), admin, Map.of("type", "DAILY_SUMMARY", "refId", UUID.randomUUID().toString()), status().isBadRequest());
    }

    private static JsonNode find(JsonNode list, String refId) {
        for (JsonNode n : list) if (n.get("refId").asText().equals(refId)) return n;
        return null;
    }

    /** A walk-in seen by Dr. Sharad Patil, with one medicine and a follow-up in five days. */
    private String finalizedVisit(Cookie reception, Cookie doctor, String patientId) throws Exception {
        return finalizedVisit(reception, doctor, patientId, 5);
    }

    private String finalizedVisit(Cookie reception, Cookie doctor, String patientId, int followUpInDays) throws Exception {
        String appointment = walkIn(reception, patientId).get("id").asText();
        String consultation = call(post("/api/consultations"), doctor, Map.of("appointmentId", appointment),
                status().isOk()).get("id").asText();
        call(put("/api/consultations/" + consultation), doctor, Map.of("diagnosis", "Hypertension, follow-up",
                "followUpDate", com.medicore.hms.common.IndiaTime.today().plusDays(followUpInDays).toString(),
                "prescription", List.of(Map.of("medicineName", "Amlodipine 5 mg Tablet", "dose", "1 tablet",
                        "frequency", "OD", "duration", "30 days", "instructions", "Same time daily"))), status().isOk());
        call(post("/api/consultations/" + consultation + "/finalize"), doctor, null, status().isOk());
        return consultation;
    }
}
