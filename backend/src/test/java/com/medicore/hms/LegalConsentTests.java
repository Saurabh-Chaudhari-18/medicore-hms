package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Consent forms: template versions, consents keeping their own text, the lock after signing, withdrawal, roles,
 * hospital separation, and the operation theatre's consent gate with the surgeon's emergency override.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class LegalConsentTests extends ClinicalTestSupport {

    @Autowired JdbcTemplate jdbc;

    private boolean audited(Cookie admin, String action, String entityId) throws Exception {
        for (JsonNode e : call(get("/api/audit?action=" + action), admin, null, status().isOk())) {
            if (entityId.equals(e.get("entityId").asText())) return true;
        }
        return false;
    }

    private JsonNode template(Cookie who, String kind) throws Exception {
        for (JsonNode t : call(get("/api/consent-templates"), who, null, status().isOk())) {
            if (t.get("kind").asText().equals(kind)) return t;
        }
        throw new AssertionError(kind);
    }

    private String witness(Cookie who) throws Exception {
        return call(get("/api/consents/witnesses"), who, null, status().isOk()).get(0).get("id").asText();
    }

    private Map<String, Object> signedBody(String witness) {
        return new HashMap<>(Map.of("signerName", "Kailas Patil", "signerRelationship", "Son", "witnessUserId", witness,
                "signedAt", Instant.now().toString()));
    }

    @Test
    void templatesAreVersionedAndConsentsKeepTheirText() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        String patientId = newPatient(reception, "Version", "FEMALE", "1985-06-06");

        JsonNode templates = call(get("/api/consent-templates"), nurse, null, status().isOk());
        assertThat(templates).hasSize(7);
        for (JsonNode t : templates) {
            assertThat(t.get("bodyMr").asText()).matches("(?s).*[\\u0900-\\u097F].*");
            assertThat(t.get("blanks").toString()).contains("guardianName");
        }
        JsonNode general = template(admin, "GENERAL");
        int version = general.get("version").asInt();

        // Reception makes the general consent before the change
        JsonNode before = call(post("/api/consents"), reception, Map.of("patientId", patientId, "kind", "GENERAL",
                "language", "en", "fields", Map.of("guardianName", "Self signer")), status().isCreated());
        String beforeId = before.get("consent").get("id").asText();
        assertThat(before.get("consent").get("templateVersion").asInt()).isEqualTo(version);
        assertThat(before.get("body").asText()).contains("Self signer").contains("UHID PHC-").contains("____");

        // Only the admin changes the wording; unknown blanks and unchanged text are refused
        String marker = "Mobile phones are to be kept silent in the wards " + ThreadLocalRandom.current().nextInt(1_000_000) + ".";
        Map<String, Object> edit = new HashMap<>(Map.of("titleEn", general.get("titleEn").asText(), "titleMr", general.get("titleMr").asText(),
                "bodyEn", general.get("bodyEn").asText() + "\n\n" + marker, "bodyMr", general.get("bodyMr").asText() + "\n\nवॉर्डमध्ये मोबाइल फोन सायलेंट ठेवावेत.",
                "changeNote", "Mobile phone rule"));
        call(put("/api/consent-templates/GENERAL"), nurse, edit, status().isForbidden());
        call(put("/api/consent-templates/GENERAL"), reception, edit, status().isForbidden());
        Map<String, Object> bad = new HashMap<>(edit);
        bad.put("bodyEn", edit.get("bodyEn") + " {{shoeSize}}");
        call(put("/api/consent-templates/GENERAL"), admin, bad, status().isBadRequest());
        JsonNode saved = call(put("/api/consent-templates/GENERAL"), admin, edit, status().isOk());
        assertThat(saved.get("version").asInt()).isEqualTo(version + 1);
        call(put("/api/consent-templates/GENERAL"), admin, edit, status().isBadRequest());
        JsonNode versions = call(get("/api/consent-templates/GENERAL/versions"), admin, null, status().isOk());
        assertThat(versions.get(0).get("version").asInt()).isEqualTo(version + 1);
        assertThat(versions.get(1).get("consentsMade").asInt()).isGreaterThan(0);
        call(get("/api/consent-templates/GENERAL/versions"), nurse, null, status().isForbidden());
        assertThat(audited(admin, "CONSENT_TEMPLATE_UPDATED", saved.get("id").asText())).isTrue();
        // Versions are never rewritten
        assertThatThrownBy(() -> jdbc.update("UPDATE consent_templates SET body_en = 'x' WHERE id = ?::uuid", saved.get("id").asText()))
                .isInstanceOf(Exception.class);

        // The consent made earlier keeps its text, even when its blanks are changed; a new one gets the new text
        JsonNode reread = call(get("/api/consents/" + beforeId), reception, null, status().isOk());
        assertThat(reread.get("body").asText()).doesNotContain(marker);
        JsonNode edited = call(put("/api/consents/" + beforeId), reception, Map.of("language", "en",
                "fields", Map.of("guardianName", "Self signer", "diagnosis", "Viral fever")), status().isOk());
        assertThat(edited.get("body").asText()).contains("Viral fever").doesNotContain(marker);
        assertThat(edited.get("consent").get("templateVersion").asInt()).isEqualTo(version);
        JsonNode after = call(post("/api/consents"), reception, Map.of("patientId", patientId, "kind", "GENERAL",
                "language", "en", "fields", Map.of()), status().isCreated());
        assertThat(after.get("body").asText()).contains(marker);
        assertThat(after.get("consent").get("templateVersion").asInt()).isEqualTo(version + 1);
        assertThat(after.get("consent").get("consentNumber").asText()).matches("CF/\\d{4}-\\d{2}/\\d{5}");
    }

    @Test
    void signedConsentIsLockedAndOnlyWithdrawn() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        Cookie lab = login("lab@patilhospital.demo");
        String patientId = newPatient(reception, "Locked", "MALE", "1960-02-02");

        // Clinical consents are made by doctors and nurses; reception makes the general one
        Map<String, Object> blood = Map.of("patientId", patientId, "kind", "BLOOD_TRANSFUSION", "language", "en",
                "fields", Map.of("procedure", "Two units of packed red cells", "doctorName", "Dr. Sharad Patil"));
        call(post("/api/consents"), reception, blood, status().isForbidden());
        call(post("/api/consents"), admin, blood, status().isForbidden());
        call(post("/api/consents"), cashier, blood, status().isForbidden());
        call(get("/api/consents?patientId=" + patientId), cashier, null, status().isForbidden());
        call(get("/api/consents?patientId=" + patientId), lab, null, status().isForbidden());
        call(post("/api/consents"), nurse, Map.of("patientId", patientId, "kind", "BLOOD_TRANSFUSION", "language", "en",
                "fields", Map.of("shoeSize", "9")), status().isBadRequest());
        JsonNode c = call(post("/api/consents"), doctor, blood, status().isCreated());
        String id = c.get("consent").get("id").asText();
        assertThat(c.get("consent").get("status").asText()).isEqualTo("PREPARED");
        // English form for a patient who reads Marathi: the interpreter block is needed
        assertThat(c.get("interpreterNeeded").asBoolean()).isTrue();
        assertThat(audited(admin, "CONSENT_PREPARED", id)).isTrue();

        // Signed on paper: it must be printed first, then signed with a staff witness and the interpreter
        String w = witness(nurse);
        call(post("/api/consents/" + id + "/signed"), nurse, signedBody(w), status().isBadRequest());
        JsonNode printed = call(post("/api/consents/" + id + "/print"), nurse, null, status().isOk());
        assertThat(printed.get("consent").get("printCount").asInt()).isEqualTo(1);
        assertThat(audited(admin, "CONSENT_PRINTED", id)).isTrue();
        call(post("/api/consents/" + id + "/signed"), reception, signedBody(w), status().isForbidden());
        call(post("/api/consents/" + id + "/signed"), nurse, signedBody(w), status().isBadRequest());
        Map<String, Object> future = signedBody(w);
        future.put("interpreterName", "Rekha Patil");
        future.put("signedAt", Instant.now().plusSeconds(3600).toString());
        call(post("/api/consents/" + id + "/signed"), nurse, future, status().isBadRequest());
        Map<String, Object> outsider = signedBody(jdbc.queryForObject(
                "SELECT u.id::text FROM user_accounts u JOIN hospitals h ON h.id = u.hospital_id WHERE h.code <> 'PHC' LIMIT 1", String.class));
        outsider.put("interpreterName", "Rekha Patil");
        call(post("/api/consents/" + id + "/signed"), nurse, outsider, status().isBadRequest());
        Map<String, Object> ok = signedBody(w);
        ok.put("interpreterName", "Rekha Patil (staff nurse), explained in Marathi");
        JsonNode signed = call(post("/api/consents/" + id + "/signed"), nurse, ok, status().isOk());
        assertThat(signed.get("consent").get("status").asText()).isEqualTo("SIGNED");
        assertThat(signed.get("witnessName").asText()).isNotBlank();
        assertThat(audited(admin, "CONSENT_SIGNED_RECORDED", id)).isTrue();

        // Locked: no changes, no second signing; the database refuses it too
        call(put("/api/consents/" + id), doctor, Map.of("language", "en", "fields", Map.of("procedure", "Three units")), status().isConflict());
        call(post("/api/consents/" + id + "/signed"), nurse, ok, status().isConflict());
        assertThatThrownBy(() -> jdbc.update("UPDATE patient_consents SET body = 'changed' WHERE id = ?::uuid", id)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM patient_consents WHERE id = ?::uuid", id)).isInstanceOf(Exception.class);

        // Withdrawn only with a reason, by a doctor, nurse or the admin; once
        call(post("/api/consents/" + id + "/withdraw"), nurse, Map.of("reason", ""), status().isBadRequest());
        call(post("/api/consents/" + id + "/withdraw"), reception, Map.of("reason", "Family changed their mind"), status().isForbidden());
        JsonNode withdrawn = call(post("/api/consents/" + id + "/withdraw"), nurse, Map.of("reason", "Family changed their mind"), status().isOk());
        assertThat(withdrawn.get("consent").get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(withdrawn.get("consent").get("signerName").asText()).isEqualTo("Kailas Patil");
        call(post("/api/consents/" + id + "/withdraw"), nurse, Map.of("reason", "Again"), status().isConflict());
        assertThat(audited(admin, "CONSENT_WITHDRAWN", id)).isTrue();

        // Hospital B sees none of it
        Cookie adminB = login("admin@hospital-b.demo");
        call(get("/api/consents/" + id), adminB, null, status().isNotFound());
        call(post("/api/consents/" + id + "/print"), adminB, null, status().isNotFound());
        call(post("/api/consents/" + id + "/withdraw"), adminB, Map.of("reason", "x"), status().isNotFound());
        assertThat(call(get("/api/consents?patientId=" + patientId), adminB, null, status().isOk())).isEmpty();
        call(post("/api/consents"), adminB, Map.of("patientId", patientId, "kind", "GENERAL", "language", "en"), status().isNotFound());
        call(get("/api/consents/prefill?patientId=" + patientId + "&kind=GENERAL"), adminB, null, status().isNotFound());
        assertThat(call(get("/api/consents/witnesses"), adminB, null, status().isOk()).toString()).doesNotContain("Rekha Patil");
    }

    // ------------------------------------------------------------------ operation theatre gate

    private String book(Cookie who, String patientId, String priority) throws Exception {
        String room = null;
        for (JsonNode r : call(get("/api/ot/rooms"), who, null, status().isOk())) if (r.get("name").asText().startsWith("OT-2")) room = r.get("id").asText();
        String proc = null;
        for (JsonNode p : call(get("/api/ot/procedures"), who, null, status().isOk())) if (p.get("name").asText().startsWith("Excision of lipoma")) proc = p.get("id").asText();
        int minutes = ThreadLocalRandom.current().nextInt(0, 5 * 60);
        String today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();
        Map<String, Object> booking = new HashMap<>(Map.of("patientId", patientId, "otRoomId", room, "procedureId", proc,
                "scheduledDate", today, "startTime", String.format("%02d:%02d", minutes / 60, minutes % 60), "expectedMinutes", 20,
                "surgeonId", doctorId(who, "Dr. Bhushan Somani"), "anaesthetistName", "Dr. Kiran Joshi",
                "anaesthesiaType", "LOCAL", "priority", priority));
        for (int attempt = 0; attempt < 5; attempt++) {
            var res = mvc.perform(post("/api/ot/surgeries").cookie(who).contentType("application/json").content(json.writeValueAsString(booking)))
                    .andReturn().getResponse();
            if (res.getStatus() == 201) return json.readTree(res.getContentAsString()).get("surgery").get("id").asText();
            int m = ThreadLocalRandom.current().nextInt(0, 5 * 60);
            booking.put("startTime", String.format("%02d:%02d", m / 60, m % 60));
        }
        throw new AssertionError("Could not book a test surgery");
    }

    @Test
    void theatreNeedsSignedConsentsOrTheSurgeonsEmergencyOverride() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie surgeon = login("dr.somani@patilhospital.demo");
        Cookie otherDoctor = login("doctor@patilhospital.demo");

        // Planned case: both signed consents are needed; the old consent note alone is not enough
        String p1 = newPatient(reception, "Gate", "MALE", "1975-07-07");
        String s1 = book(nurse, p1, "ELECTIVE");
        call(post("/api/ot/surgeries/" + s1 + "/consent"), nurse, Map.of("givenBy", "Patient himself", "relationship", "Self",
                "consentAt", Instant.now().minusSeconds(600).toString(), "witness", "Rekha Patil"), status().isOk());
        call(post("/api/ot/surgeries/" + s1 + "/start"), nurse, null, status().isBadRequest());
        signedConsent(nurse, p1, s1, "SURGERY");
        JsonNode half = call(get("/api/ot/surgeries/" + s1), nurse, null, status().isOk());
        assertThat(half.get("consentForms").get("ready").asBoolean()).isFalse();
        assertThat(half.get("surgery").get("consentRecorded").asBoolean()).isFalse();
        String msg = mvc.perform(post("/api/ot/surgeries/" + s1 + "/start").cookie(nurse)).andReturn().getResponse().getContentAsString();
        assertThat(msg).contains("anaesthesia").doesNotContain("the operation");
        // A consent that is only prepared, not signed, does not count
        JsonNode prepared = call(post("/api/consents"), nurse, Map.of("patientId", p1, "surgeryId", s1, "kind", "ANAESTHESIA",
                "language", "mr"), status().isCreated());
        call(post("/api/ot/surgeries/" + s1 + "/start"), nurse, null, status().isBadRequest());
        call(post("/api/consents/" + prepared.get("consent").get("id").asText() + "/withdraw"), nurse, Map.of("reason", "Made twice"), status().isOk());
        // A signed consent withdrawn before theatre stops the start again
        String anaesthesia = signedConsent(nurse, p1, s1, "ANAESTHESIA");
        call(post("/api/consents/" + anaesthesia + "/withdraw"), nurse, Map.of("reason", "Patient wants to talk to family first"), status().isOk());
        call(post("/api/ot/surgeries/" + s1 + "/start"), nurse, null, status().isBadRequest());
        // An elective case is not started on an override, and only the surgeon may override
        call(post("/api/ot/surgeries/" + s1 + "/start"), surgeon, Map.of("emergencyOverrideReason", "Surgeon is in a hurry today"), status().isBadRequest());
        call(post("/api/ot/surgeries/" + s1 + "/start"), nurse, Map.of("emergencyOverrideReason", "Bleeding, cannot wait for family"), status().isForbidden());
        // Signed again: in it goes, with the consents named in the audit
        anaesthesia = signedConsent(nurse, p1, s1, "ANAESTHESIA");
        JsonNode ready = call(get("/api/ot/surgeries/" + s1), nurse, null, status().isOk());
        assertThat(ready.get("consentForms").get("ready").asBoolean()).isTrue();
        assertThat(ready.get("surgery").get("consentRecorded").asBoolean()).isTrue();
        JsonNode started = call(post("/api/ot/surgeries/" + s1 + "/start"), nurse, null, status().isOk());
        assertThat(started.get("surgery").get("status").asText()).isEqualTo("IN_THEATRE");
        assertThat(started.get("consentOverride").isNull()).isTrue();
        // Once in theatre the consent stays on record
        call(post("/api/consents/" + anaesthesia + "/withdraw"), nurse, Map.of("reason", "Too late"), status().isBadRequest());
        // Consents for the surgery are listed with it; only theatre kinds belong to a surgery
        assertThat(call(get("/api/consents?surgeryId=" + s1), nurse, null, status().isOk()).size()).isGreaterThanOrEqualTo(4);
        call(post("/api/consents"), nurse, Map.of("patientId", p1, "surgeryId", s1, "kind", "DAMA", "language", "mr"), status().isBadRequest());
        String p3 = newPatient(reception, "Stranger", "FEMALE", "1999-09-09");
        call(post("/api/consents"), nurse, Map.of("patientId", p3, "surgeryId", s1, "kind", "SURGERY", "language", "mr"), status().isBadRequest());
        call(post("/api/ot/surgeries/" + s1 + "/cancel"), nurse, Map.of("reason", "Test surgery"), status().isOk());

        // Emergency: the operating surgeon may go ahead without signed consent, with a reason, and it is audited
        String p2 = newPatient(reception, "Emergency", "MALE", "1988-08-08");
        String s2 = book(nurse, p2, "EMERGENCY");
        JsonNode e = call(get("/api/ot/surgeries/" + s2), surgeon, null, status().isOk());
        assertThat(e.get("canOverrideConsent").asBoolean()).isTrue();
        assertThat(call(get("/api/ot/surgeries/" + s2), nurse, null, status().isOk()).get("canOverrideConsent").asBoolean()).isFalse();
        call(post("/api/ot/surgeries/" + s2 + "/start"), surgeon, null, status().isBadRequest());
        call(post("/api/ot/surgeries/" + s2 + "/start"), otherDoctor, Map.of("emergencyOverrideReason", "Ruptured, unconscious, no relative here"), status().isForbidden());
        call(post("/api/ot/surgeries/" + s2 + "/start"), surgeon, Map.of("emergencyOverrideReason", "Urgent"), status().isBadRequest());
        JsonNode overridden = call(post("/api/ot/surgeries/" + s2 + "/start"), surgeon,
                Map.of("emergencyOverrideReason", "Unconscious after the accident, no relative reachable; operation cannot wait"), status().isOk());
        assertThat(overridden.get("surgery").get("status").asText()).isEqualTo("IN_THEATRE");
        assertThat(overridden.get("consentOverride").get("reason").asText()).contains("no relative reachable");
        assertThat(overridden.get("consentOverride").get("byName").asText()).isEqualTo("Dr. Bhushan Somani");
        assertThat(audited(admin, "SURGERY_CONSENT_OVERRIDE", s2)).isTrue();
        // Consent taken afterwards from the family is still recorded against the surgery
        signedConsent(nurse, p2, s2, "SURGERY");
        call(post("/api/ot/surgeries/" + s2 + "/cancel"), surgeon, Map.of("reason", "Test surgery"), status().isOk());

        // Another hospital cannot start or read it
        Cookie doctorB = login("doctor@hospital-b.demo");
        call(post("/api/ot/surgeries/" + s2 + "/start"), doctorB, Map.of("emergencyOverrideReason", "Attack from another hospital"), status().isNotFound());
        assertThat(call(get("/api/consents?surgeryId=" + s2), doctorB, null, status().isOk())).isEmpty();
        assertThat(List.of(s1, s2)).doesNotHaveDuplicates();
    }
}
