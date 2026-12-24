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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Antenatal record, visits with danger signs, the delivery, the baby's UHID and the birth register. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class MaternityTests extends ClinicalTestSupport {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    private Map<String, Object> booking(String patientId, LocalDate lmp) {
        return new HashMap<>(Map.of("patientId", patientId, "lmp", lmp.toString(), "gravida", 2, "para", 1, "abortions", 0,
                "living", 1, "riskFactors", "Previous LSCS"));
    }

    @Test
    void antenatalRecordWithVisits() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("dr.pratibha@patilhospital.demo");
        String mother = newPatient(reception, "Savita", "FEMALE", "1996-04-12");
        String man = newPatient(reception, "Ravi", "MALE", "1990-04-12");
        LocalDate lmp = TODAY.minusWeeks(30);

        call(post("/api/maternity/pregnancies"), nurse, booking(man, lmp), status().isBadRequest());
        call(post("/api/maternity/pregnancies"), nurse, booking(mother, TODAY.plusDays(1)), status().isBadRequest());
        Map<String, Object> bad = booking(mother, lmp);
        bad.put("para", 2);
        call(post("/api/maternity/pregnancies"), nurse, bad, status().isBadRequest());
        call(post("/api/maternity/pregnancies"), reception, booking(mother, lmp), status().isForbidden());

        JsonNode p = call(post("/api/maternity/pregnancies"), nurse, booking(mother, lmp), status().isCreated());
        String id = p.get("pregnancy").get("id").asText();
        assertThat(p.get("pregnancy").get("edd").asText()).isEqualTo(lmp.plusYears(1).minusMonths(3).plusDays(7).toString());
        assertThat(p.get("pregnancy").get("gaDays").asInt()).isEqualTo(210);
        assertThat(p.get("pregnancy").get("gaLabel").asText()).isEqualTo("30 weeks");
        assertThat(p.get("pregnancy").get("obstetricScore").asText()).isEqualTo("G2 P1 A0 L1");
        assertThat(p.get("pregnancy").get("riskReasons").toString()).contains("Previous LSCS");
        call(post("/api/maternity/pregnancies"), doctor, booking(mother, lmp), status().isConflict());

        // Another hospital, and reception, cannot read it
        call(get("/api/maternity/pregnancies/" + id), login("doctor@hospital-b.demo"), null, status().isNotFound());
        call(get("/api/maternity/pregnancies/" + id), reception, null, status().isForbidden());

        // A visit two weeks ago: BP and Hb flags, gestational age worked out for that day
        Map<String, Object> visit = new HashMap<>(Map.of("visitDate", TODAY.minusWeeks(2).toString(), "weightKg", 61.5,
                "bpSystolic", 150, "bpDiastolic", 96, "haemoglobin", 9.2, "fundalHeightCm", 28, "fetalHeartRate", 144,
                "urineAlbumin", "NIL", "nextVisitDate", TODAY.toString()));
        JsonNode afterVisit = call(post("/api/maternity/pregnancies/" + id + "/visits"), nurse, visit, status().isOk());
        JsonNode v = afterVisit.get("visits").get(0);
        assertThat(v.get("gaDays").asInt()).isEqualTo(196);
        assertThat(v.get("gaLabel").asText()).isEqualTo("28 weeks");
        assertThat(v.get("flags").toString()).contains("BP_HIGH").contains("ANAEMIA").doesNotContain("FHR");
        assertThat(afterVisit.get("pregnancy").get("highRisk").asBoolean()).isTrue();
        Map<String, Object> future = new HashMap<>(visit);
        future.put("visitDate", TODAY.plusDays(2).toString());
        call(post("/api/maternity/pregnancies/" + id + "/visits"), nurse, future, status().isBadRequest());

        // A recorded visit is corrected with a reason, never silently
        String visitId = v.get("id").asText();
        visit.put("bpSystolic", 130);
        visit.put("bpDiastolic", 84);
        call(put("/api/maternity/visits/" + visitId), nurse, visit, status().isBadRequest());
        visit.put("correctionReason", "BP rechecked after 15 minutes rest");
        JsonNode corrected = call(put("/api/maternity/visits/" + visitId), nurse, visit, status().isOk());
        assertThat(corrected.get("visits").get(0).get("flags").toString()).doesNotContain("BP_HIGH");
        assertThat(corrected.get("visits").get(0).get("amendmentCount").asInt()).isEqualTo(1);
        JsonNode history = call(get("/api/maternity/visits/" + visitId + "/amendments"), doctor, null, status().isOk());
        assertThat(history.get(0).get("previous").get("bp_systolic").asText()).isEqualTo("150");

        // A dating scan moves the EDD: a correction, so it needs a reason; GA follows the scan
        Map<String, Object> scan = booking(mother, lmp);
        LocalDate usgEdd = lmp.plusYears(1).minusMonths(3).plusDays(7).plusDays(7);
        scan.put("eddByUsg", usgEdd.toString());
        scan.put("usgDate", TODAY.minusWeeks(18).toString());
        call(put("/api/maternity/pregnancies/" + id), doctor, scan, status().isBadRequest());
        scan.put("correctionReason", "Dating scan at 12 weeks");
        JsonNode dated = call(put("/api/maternity/pregnancies/" + id), doctor, scan, status().isOk());
        assertThat(dated.get("pregnancy").get("edd").asText()).isEqualTo(usgEdd.toString());
        int expectedGa = 280 - (int) java.time.temporal.ChronoUnit.DAYS.between(TODAY, usgEdd);
        assertThat(dated.get("pregnancy").get("gaDays").asInt()).isEqualTo(expectedGa);
    }

    @Test
    void deliveryBabyAndBirthRegister() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("dr.pratibha@patilhospital.demo");
        String mother = newPatient(reception, "Jyoti", "FEMALE", "1998-02-20");
        LocalDate lmp = TODAY.minusWeeks(39).minusDays(2);
        String pregnancyId = call(post("/api/maternity/pregnancies"), nurse, booking(mother, lmp), status().isCreated())
                .get("pregnancy").get("id").asText();
        String admissionId = admit(reception, nurse, mother, "Dr. Pratibha Patil", "Maternity", "Labour pains at term");

        Map<String, Object> baby = new HashMap<>(Map.of("sex", "FEMALE", "weightGrams", 2950, "apgar1", 8, "apgar5", 9,
                "birthStatus", "LIVE", "resuscitation", "NONE"));
        Map<String, Object> delivery = new HashMap<>();
        delivery.putAll(Map.of("admissionId", admissionId, "labourOnset", "SPONTANEOUS",
                "labourOnsetAt", Instant.now().minusSeconds(8 * 3600).toString(), "deliveredAt", Instant.now().minusSeconds(600).toString(),
                "mode", "NORMAL", "perineum", "EPISIOTOMY", "bloodLossMl", 300, "attendantDoctorId", doctorId(nurse, "Dr. Pratibha Patil")));
        delivery.putAll(Map.of("fatherName", "Mahesh Patil", "religion", "Hindu", "informantName", "Mahesh Patil (father)",
                "babies", List.of(baby)));

        // Rules: a stillbirth has APGAR 0; a caesarean needs its indication; nothing in the future
        Map<String, Object> still = new HashMap<>(baby);
        still.put("birthStatus", "STILLBIRTH");
        Map<String, Object> bad = new HashMap<>(delivery);
        bad.put("babies", List.of(still));
        call(post("/api/maternity/deliveries"), nurse, bad, status().isBadRequest());
        bad = new HashMap<>(delivery);
        bad.put("mode", "LSCS");
        call(post("/api/maternity/deliveries"), nurse, bad, status().isBadRequest());
        bad = new HashMap<>(delivery);
        bad.put("deliveredAt", Instant.now().plusSeconds(7200).toString());
        call(post("/api/maternity/deliveries"), nurse, bad, status().isBadRequest());
        call(post("/api/maternity/deliveries"), reception, delivery, status().isForbidden());

        JsonNode d = call(post("/api/maternity/deliveries"), nurse, delivery, status().isCreated());
        String deliveryId = d.get("id").asText();
        assertThat(d.get("pregnancyId").asText()).isEqualTo(pregnancyId);
        assertThat(d.get("gaWeeks").asInt()).isEqualTo(39);
        assertThat(d.get("attendantName").asText()).isEqualTo("Dr. Pratibha Patil");
        JsonNode newborn = d.get("babies").get(0);
        assertThat(newborn.get("registerNumber").asText()).startsWith("BR/" + TODAY.getYear() + "/");
        assertThat(call(get("/api/maternity/pregnancies/" + pregnancyId), nurse, null, status().isOk())
                .get("pregnancy").get("status").asText()).isEqualTo("DELIVERED");
        // The same pregnancy cannot be delivered twice
        Map<String, Object> twice = new HashMap<>(delivery);
        twice.put("pregnancyId", pregnancyId);
        call(post("/api/maternity/deliveries"), nurse, twice, status().isConflict());

        // Reception sees the birth register and the birth report, and gives the baby a UHID, once
        JsonNode register = call(get("/api/maternity/births?from=" + TODAY.minusDays(1) + "&to=" + TODAY), reception, null, status().isOk());
        assertThat(register.toString()).contains(newborn.get("registerNumber").asText());
        JsonNode report = call(get("/api/maternity/newborns/" + newborn.get("id").asText() + "/birth-report"), reception, null, status().isOk());
        assertThat(report.get("delivery").get("fatherName").asText()).isEqualTo("Mahesh Patil");
        assertThat(report.get("liveChildrenIncludingThis").asInt()).isEqualTo(2);
        call(get("/api/maternity/newborns/" + newborn.get("id").asText() + "/birth-report"), login("admin@hospital-b.demo"), null, status().isNotFound());
        call(post("/api/maternity/newborns/" + newborn.get("id").asText() + "/register"), login("cashier@patilhospital.demo"), null, status().isForbidden());
        JsonNode registered = call(post("/api/maternity/newborns/" + newborn.get("id").asText() + "/register"), reception, null, status().isOk());
        String babyUhid = registered.get("babies").get(0).get("babyUhid").asText();
        assertThat(babyUhid).startsWith("PHC-");
        call(post("/api/maternity/newborns/" + newborn.get("id").asText() + "/register"), reception, null, status().isConflict());
        JsonNode found = call(get("/api/patients?q=" + babyUhid), reception, null, status().isOk());
        assertThat(found.get(0).get("fullName").asText()).startsWith("Baby of Jyoti");
        assertThat(found.get(0).get("gender").asText()).isEqualTo("FEMALE");

        // The delivery record is corrected with a reason, and the old version is kept
        Map<String, Object> fix = new HashMap<>(delivery);
        fix.put("bloodLossMl", 550);
        call(put("/api/maternity/deliveries/" + deliveryId), doctor, fix, status().isBadRequest());
        fix.put("correctionReason", "Pads weighed: blood loss 550 ml");
        JsonNode fixed = call(put("/api/maternity/deliveries/" + deliveryId), doctor, fix, status().isOk());
        assertThat(fixed.get("pph").asBoolean()).isTrue();
        assertThat(fixed.get("amendmentCount").asInt()).isEqualTo(1);
        assertThat(call(get("/api/maternity/deliveries/" + deliveryId + "/amendments"), doctor, null, status().isOk())).hasSize(1);

        dischargeAndFreeBed(doctor, nurse, admissionId);
    }
}
