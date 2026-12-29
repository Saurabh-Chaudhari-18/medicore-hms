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
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The MLC register: numbering, who may do what, signing, amendments, the audit trail and hospital separation. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class LegalMlcTests extends ClinicalTestSupport {

    @Autowired JdbcTemplate jdbc;

    private Map<String, Object> mlc(String patientId, String type) {
        Map<String, Object> m = new HashMap<>();
        m.put("patientId", patientId);
        m.put("arrivedAt", Instant.now().minusSeconds(3600).toString());
        m.put("broughtBy", "AMBULANCE_108");
        m.put("broughtByName", "108 ambulance");
        m.put("caseType", type);
        m.put("history", "Motorcycle skidded near Lasur.");
        m.put("policeStation", "Chopda Rural Police Station");
        m.put("intimationMode", "PHONE");
        m.put("intimatedAt", Instant.now().minusSeconds(1800).toString());
        m.put("policeOfficerName", "HC Test Officer");
        m.put("policeBuckleNumber", "1187");
        return m;
    }

    private boolean audited(Cookie admin, String action, String entityId) throws Exception {
        for (JsonNode e : call(get("/api/audit?action=" + action), admin, null, status().isOk())) {
            if (entityId == null || entityId.equals(e.get("entityId").asText())) return true;
        }
        return false;
    }

    private String fy() {
        var today = java.time.LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(0);
        int start = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
        return start + "-" + String.format("%02d", (start + 1) % 100);
    }

    @Test
    void registerSignAmendAndAudit() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie casualty = login("dr.chandrakant@patilhospital.demo");
        Cookie otherDoctor = login("doctor@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie cashier = login("cashier@patilhospital.demo");
        String patientId = newPatient(reception, "Accident", "MALE", "1994-05-05");

        // Reception registers it; findings sent by reception are not taken (only a doctor writes them)
        Map<String, Object> req = mlc(patientId, "ROAD_ACCIDENT");
        req.put("findings", "Typed at the desk");
        req.put("examiningDoctorId", doctorId(reception, "Dr. Chandrakant Barela"));
        JsonNode created = call(post("/api/mlc"), reception, req, status().isCreated());
        String id = created.get("id").asText();
        String number = created.get("mlcNumber").asText();
        assertThat(number).matches("MLC/" + fy() + "/\\d{4}");
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
        assertThat(created.get("clinicalHidden").asBoolean()).isTrue();
        assertThat(audited(admin, "MLC_CREATED", id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT findings FROM medico_legal_cases WHERE id = ?::uuid", String.class, id)).isNull();

        // Consecutive numbers in the year
        JsonNode next = call(post("/api/mlc"), reception, mlc(patientId, "ASSAULT"), status().isCreated());
        int a = Integer.parseInt(number.substring(number.lastIndexOf('/') + 1));
        int b = Integer.parseInt(next.get("mlcNumber").asText().substring(next.get("mlcNumber").asText().lastIndexOf('/') + 1));
        assertThat(b).isGreaterThan(a);

        // Nurses and the cashier do not create or read the register; the nurse sees the badge only
        call(post("/api/mlc"), nurse, mlc(patientId, "FALL"), status().isForbidden());
        call(post("/api/mlc"), cashier, mlc(patientId, "FALL"), status().isForbidden());
        call(get("/api/mlc/" + id), nurse, null, status().isForbidden());
        call(get("/api/mlc"), nurse, null, status().isForbidden());
        JsonNode flags = call(get("/api/mlc/flags?patientId=" + patientId), nurse, null, status().isOk());
        assertThat(flags.toString()).contains(number);
        assertThat(flags.get(0).has("findings")).isFalse();
        call(get("/api/mlc/flags?patientId=" + patientId), cashier, null, status().isForbidden());

        // The casualty doctor writes the findings on the draft
        Map<String, Object> exam = new HashMap<>(req);
        exam.put("findings", "Conscious, GCS 15/15. No smell of alcohol.");
        exam.put("injuries", List.of(Map.of("site", "Right forehead", "size", "3 x 1 cm", "nature", "LACERATION", "notes", "Sutured"),
                Map.of("site", "Right elbow", "size", "4 x 3 cm", "nature", "ABRASION")));
        JsonNode draft = call(put("/api/mlc/" + id), casualty, exam, status().isOk());
        assertThat(draft.get("injuries")).hasSize(2);
        assertThat(draft.get("amendmentCount").asInt()).isZero();
        // Reception still does not see the findings
        JsonNode seenByDesk = call(get("/api/mlc/" + id), reception, null, status().isOk());
        assertThat(seenByDesk.get("findings").isNull()).isTrue();
        assertThat(seenByDesk.get("injuries")).isEmpty();
        assertThat(audited(admin, "MLC_VIEWED", id)).isTrue();

        // Only the examining doctor signs
        call(post("/api/mlc/" + id + "/sign"), otherDoctor, null, status().isForbidden());
        call(post("/api/mlc/" + id + "/sign"), reception, null, status().isForbidden());
        call(post("/api/mlc/" + id + "/sign"), nurse, null, status().isForbidden());
        JsonNode signed = call(post("/api/mlc/" + id + "/sign"), casualty, null, status().isOk());
        assertThat(signed.get("status").asText()).isEqualTo("SIGNED");
        assertThat(signed.get("signedByName").asText()).isEqualTo("Dr. Chandrakant Barela");
        call(post("/api/mlc/" + id + "/sign"), casualty, null, status().isBadRequest());
        assertThat(audited(admin, "MLC_SIGNED", id)).isTrue();

        // A signed MLC is changed only with a reason, and the old version is kept
        Map<String, Object> change = new HashMap<>(exam);
        change.put("findings", "Conscious, GCS 15/15. No smell of alcohol. Tenderness over the right wrist.");
        call(put("/api/mlc/" + id), casualty, change, status().isBadRequest());
        change.put("amendmentReason", "Wrist tenderness found on review");
        JsonNode amended = call(put("/api/mlc/" + id), casualty, change, status().isOk());
        assertThat(amended.get("amendmentCount").asInt()).isEqualTo(1);
        assertThat(amended.get("findings").asText()).contains("wrist");
        JsonNode history = call(get("/api/mlc/" + id + "/amendments"), admin, null, status().isOk());
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("previous").get("findings").asText()).doesNotContain("wrist");
        assertThat(audited(admin, "MLC_AMENDED", id)).isTrue();
        call(get("/api/mlc/" + id + "/amendments"), reception, null, status().isForbidden());

        // Reception corrects the police details with a reason; the doctor's findings stay as they were
        Map<String, Object> desk = new HashMap<>(req);
        desk.put("policeBuckleNumber", "1178");
        desk.put("findings", null);
        desk.put("amendmentReason", "Buckle number read again from the identity card");
        call(put("/api/mlc/" + id), reception, desk, status().isOk());
        JsonNode afterDesk = call(get("/api/mlc/" + id), casualty, null, status().isOk());
        assertThat(afterDesk.get("policeBuckleNumber").asText()).isEqualTo("1178");
        assertThat(afterDesk.get("findings").asText()).contains("wrist");
        assertThat(afterDesk.get("injuries")).hasSize(2);
        assertThat(afterDesk.get("amendmentCount").asInt()).isEqualTo(2);
        // Nothing changed is not an amendment
        call(put("/api/mlc/" + id), reception, desk, status().isBadRequest());

        // Never deleted: there is no way through the API, and the database refuses an edit without an amendment
        assertThat(mvc.perform(delete("/api/mlc/" + id).cookie(admin)).andReturn().getResponse().getStatus()).isGreaterThanOrEqualTo(400);
        assertThatThrownBy(() -> jdbc.update("UPDATE medico_legal_cases SET findings = 'x' WHERE id = ?::uuid", id)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM medico_legal_cases WHERE id = ?::uuid", id)).isInstanceOf(Exception.class);

        // Prints: the police letter by reception; the full record by a doctor or the admin only. Each is audited.
        call(get("/api/mlc/" + id + "/print?document=POLICE_LETTER"), reception, null, status().isOk());
        call(get("/api/mlc/" + id + "/print?document=RECORD"), reception, null, status().isForbidden());
        call(get("/api/mlc/" + id + "/print?document=RECORD"), casualty, null, status().isOk());
        assertThat(audited(admin, "MLC_PRINTED", id)).isTrue();

        // The register: month and type filters, the monthly print is audited
        String month = YearMonth.now(ZoneId.of("Asia/Kolkata")).toString();
        Instant arrived = Instant.parse((String) req.get("arrivedAt"));
        String arrivedMonth = YearMonth.from(arrived.atZone(ZoneId.of("Asia/Kolkata"))).toString();
        assertThat(call(get("/api/mlc?month=" + arrivedMonth + "&type=ROAD_ACCIDENT"), reception, null, status().isOk()).toString()).contains(id);
        assertThat(call(get("/api/mlc?month=" + arrivedMonth + "&type=DOG_BITE"), reception, null, status().isOk()).toString()).doesNotContain(id);
        assertThat(call(get("/api/mlc?month=" + arrivedMonth + "&status=DRAFT"), reception, null, status().isOk()).toString()).doesNotContain(id);
        assertThat(call(get("/api/mlc?month=" + arrivedMonth + "&status=SIGNED"), reception, null, status().isOk()).toString()).contains(id);
        call(get("/api/mlc/register-print?month=" + month), admin, null, status().isOk());
        assertThat(audited(admin, "MLC_REGISTER_PRINTED", null)).isTrue();
        call(get("/api/mlc?type=NOT_A_TYPE"), reception, null, status().isBadRequest());
    }

    @Test
    void unknownPatientsAndInputRules() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("dr.sharvari@patilhospital.demo");
        String patientId = newPatient(reception, "Rules", "FEMALE", "1990-01-01");

        Map<String, Object> unknown = mlc(null, "UNKNOWN_UNCONSCIOUS");
        unknown.remove("patientId");
        unknown.put("unknownPatient", Map.of("gender", "MALE", "approximateAge", 45, "description", "Black thread on right wrist"));
        JsonNode u = call(post("/api/mlc"), doctor, unknown, status().isCreated());
        assertThat(u.get("unknownPatient").asBoolean()).isTrue();
        assertThat(u.get("patientName").asText()).startsWith("Unknown male (" + u.get("mlcNumber").asText());
        assertThat(u.get("uhid").asText()).startsWith("PHC-");
        // The doctor who registered it is the examining doctor
        assertThat(u.get("examiningDoctorName").asText()).isEqualTo("Dr. Sharvari Patil");

        // Both, or neither, is refused
        Map<String, Object> both = new HashMap<>(unknown);
        both.put("patientId", patientId);
        call(post("/api/mlc"), reception, both, status().isBadRequest());
        Map<String, Object> neither = new HashMap<>(unknown);
        neither.remove("unknownPatient");
        call(post("/api/mlc"), reception, neither, status().isBadRequest());

        Map<String, Object> future = mlc(patientId, "FALL");
        future.put("arrivedAt", Instant.now().plusSeconds(7200).toString());
        call(post("/api/mlc"), reception, future, status().isBadRequest());
        call(post("/api/mlc"), reception, mlc(patientId, "OTHER"), status().isBadRequest());
        Map<String, Object> other = mlc(patientId, "OTHER");
        other.put("caseTypeOther", "Bull gore injury");
        call(post("/api/mlc"), reception, other, status().isCreated());
        Map<String, Object> badType = mlc(patientId, "WITCHCRAFT");
        call(post("/api/mlc"), reception, badType, status().isBadRequest());
        Map<String, Object> referred = mlc(patientId, "FALL");
        referred.put("outcome", "REFERRED");
        call(post("/api/mlc"), reception, referred, status().isBadRequest());
        Map<String, Object> noStation = mlc(patientId, "FALL");
        noStation.put("policeStation", "");
        call(post("/api/mlc"), reception, noStation, status().isBadRequest());

        // A sign needs findings or injuries; an MLC cannot be pointed at another patient's admission
        JsonNode bare = call(post("/api/mlc"), doctor, mlc(patientId, "DOG_BITE"), status().isCreated());
        call(post("/api/mlc/" + bare.get("id").asText() + "/sign"), doctor, null, status().isBadRequest());
        String otherAdmission = jdbc.queryForList("SELECT id FROM admissions WHERE patient_id <> ?::uuid AND hospital_id = "
                + "(SELECT hospital_id FROM patients WHERE id = ?::uuid) LIMIT 1", String.class, patientId, patientId).get(0);
        Map<String, Object> wrongStay = mlc(patientId, "ASSAULT");
        wrongStay.put("admissionId", otherAdmission);
        call(post("/api/mlc"), reception, wrongStay, status().isBadRequest());
    }

    @Test
    void anotherHospitalSeesNothing() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie adminB = login("admin@hospital-b.demo");
        Cookie doctorB = login("doctor@hospital-b.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        String patientId = newPatient(reception, "Separate", "MALE", "1980-03-03");
        String admissionId = admit(reception, nurse, patientId, "Dr. Sharad Patil", null, "Assault, head injury");
        Map<String, Object> req = mlc(patientId, "ASSAULT");
        req.put("admissionId", admissionId);
        JsonNode m = call(post("/api/mlc"), reception, req, status().isCreated());
        String id = m.get("id").asText();

        // The badge shows on the admission, for the nurse too
        assertThat(call(get("/api/mlc/flags?admissionId=" + admissionId), nurse, null, status().isOk()).toString()).contains(id);

        for (Cookie b : List.of(adminB, doctorB)) {
            call(get("/api/mlc/" + id), b, null, status().isNotFound());
            call(put("/api/mlc/" + id), b, req, status().isNotFound());
            call(get("/api/mlc/" + id + "/print?document=POLICE_LETTER"), b, null, status().isNotFound());
            call(get("/api/mlc/" + id + "/amendments"), b, null, status().isNotFound());
            assertThat(call(get("/api/mlc/flags?patientId=" + patientId), b, null, status().isOk())).isEmpty();
            assertThat(call(get("/api/mlc/flags?admissionId=" + admissionId), b, null, status().isOk())).isEmpty();
            assertThat(call(get("/api/mlc"), b, null, status().isOk()).toString()).doesNotContain(id).doesNotContain("PHC-");
        }
        call(post("/api/mlc/" + id + "/sign"), doctorB, null, status().isNotFound());
        // Hospital B cannot open an MLC on a Patil patient
        call(post("/api/mlc"), adminB, mlc(patientId, "FALL"), status().isNotFound());
        assertThat(UUID.fromString(id)).isNotNull();
        dischargeAndFreeBed(login("doctor@patilhospital.demo"), nurse, admissionId);
    }
}
