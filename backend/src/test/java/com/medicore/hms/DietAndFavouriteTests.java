package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Diet orders (doctor orders, latest applies, history kept, kitchen list) and prescription favourites (private, shared, owner only). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class DietAndFavouriteTests extends ClinicalTestSupport {

    @Test
    void doctorsOrderDietsTheLatestAppliesAndTheHistoryIsKept() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        String admission = admit(reception, nurse, newPatient(reception, "Diet", "MALE", "1964-05-05"), "Dr. Sharad Patil",
                "General ward (male)", "Uncontrolled diabetes");
        String url = "/api/diet/admissions/" + admission;

        call(post(url), nurse, Map.of("diet", "DIABETIC"), status().isForbidden());
        call(post(url), reception, Map.of("diet", "DIABETIC"), status().isForbidden());
        call(post(url), login("doctor@hospital-b.demo"), Map.of("diet", "DIABETIC"), status().isNotFound());
        call(post(url), doctor, Map.of("diet", "KETO"), status().isBadRequest());
        call(post(url), doctor, Map.of("diet", "OTHER"), status().isBadRequest());
        call(post(url), doctor, Map.of("diet", "SOFT", "nbmFrom", Instant.now().toString()), status().isBadRequest());
        call(post(url), doctor, Map.of("diet", "NIL_BY_MOUTH", "nbmFrom", Instant.now().plus(Duration.ofDays(5)).toString()), status().isBadRequest());

        call(post(url), doctor, Map.of("diet", "NORMAL"), status().isOk());
        JsonNode d = call(post(url), doctor, Map.of("diet", "DIABETIC", "notes", "1800 kcal"), status().isOk());
        assertThat(d.get("current").get("diet").asText()).isEqualTo("DIABETIC");
        assertThat(d.get("current").get("nameEn").asText()).isEqualTo("Diabetic diet");
        assertThat(d.get("current").get("nameMr").asText()).isEqualTo("मधुमेही आहार");
        assertThat(d.get("history")).hasSize(2);
        assertThat(d.get("history").get(1).get("diet").asText()).isEqualTo("NORMAL");
        Instant midnight = Instant.now().plus(Duration.ofHours(6)).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        d = call(post(url), doctor, Map.of("diet", "NIL_BY_MOUTH", "nbmFrom", midnight.toString(), "notes", "For surgery"), status().isOk());
        assertThat(Instant.parse(d.get("current").get("nbmFrom").asText())).isEqualTo(midnight);
        assertThat(d.get("history")).hasSize(3);
        d = call(post(url), doctor, Map.of("diet", "OTHER", "otherDiet", "Semi-solid, no milk"), status().isOk());
        assertThat(d.get("current").get("otherDiet").asText()).isEqualTo("Semi-solid, no milk");
        assertThat(d.get("current").get("nbmFrom").isNull()).isTrue();
        assertThat(call(get(url), nurse, null, status().isOk()).get("canOrder").asBoolean()).isFalse();
        assertThat(call(get(url), doctor, null, status().isOk()).get("canOrder").asBoolean()).isTrue();
        call(get(url), reception, null, status().isForbidden());

        // The kitchen list: by ward and for every ward, English and Marathi names
        String ward = null;
        for (JsonNode w : call(get("/api/ward/wards"), admin, null, status().isOk())) {
            if (w.get("name").asText().equals("General ward (male)")) ward = w.get("id").asText();
        }
        JsonNode list = call(get("/api/diet/kitchen/" + ward), admin, null, status().isOk());
        assertThat(list.get("wards")).hasSize(1);
        JsonNode mine = null;
        for (JsonNode p : list.get("wards").get(0).get("patients")) if (p.get("admissionId").asText().equals(admission)) mine = p;
        assertThat(mine).isNotNull();
        assertThat(mine.get("diet").get("diet").asText()).isEqualTo("OTHER");
        assertThat(list.get("names").get("NIL_BY_MOUTH").get("mr").asText()).isEqualTo("तोंडाने काहीही देऊ नये");
        assertThat(call(get("/api/diet/kitchen"), nurse, null, status().isOk()).get("wards").size()).isGreaterThan(1);
        call(get("/api/diet/kitchen/" + ward), reception, null, status().isForbidden());
        call(get("/api/diet/kitchen/" + ward), login("doctor@hospital-b.demo"), null, status().isNotFound());

        dischargeAndFreeBed(doctor, nurse, admission);
        call(post(url), doctor, Map.of("diet", "NORMAL"), status().isBadRequest());
        // Discharged patients drop off the kitchen list
        for (JsonNode w : call(get("/api/diet/kitchen/" + ward), admin, null, status().isOk()).get("wards")) {
            for (JsonNode p : w.get("patients")) assertThat(p.get("admissionId").asText()).isNotEqualTo(admission);
        }
    }

    private String medicine(Cookie doctor, String q) throws Exception {
        return call(get("/api/medicines?q=" + q), doctor, null, status().isOk()).get(0).get("id").asText();
    }

    private String labTest(Cookie doctor, String code) throws Exception {
        for (JsonNode t : call(get("/api/lab/tests"), doctor, null, status().isOk())) if (t.get("code").asText().equals(code)) return t.get("id").asText();
        throw new AssertionError("No lab test " + code);
    }

    private static boolean has(JsonNode list, String id) {
        for (JsonNode f : list) if (f.get("id").asText().equals(id)) return true;
        return false;
    }

    @Test
    void favouritesArePrivateOrSharedAndOnlyTheOwnerChangesThem() throws Exception {
        Cookie sharad = login("doctor@patilhospital.demo");
        Cookie chandrakant = login("dr.chandrakant@patilhospital.demo");
        Cookie other = login("doctor@hospital-b.demo");
        String tag = "Zq" + ThreadLocalRandom.current().nextInt(100000, 999999);
        Map<String, Object> item = new HashMap<>(Map.of("medicineId", medicine(sharad, "Paracetamol"), "medicineName", "Paracetamol 650 mg Tablet",
                "dose", "1 tablet", "frequency", "1-1-1", "duration", "3 days", "instructions", "After food"));
        Map<String, Object> mine = new HashMap<>(Map.of("name", "Private " + tag, "diagnosis", tag + " fever", "advice", "Fluids",
                "shared", false, "items", List.of(item), "labTestIds", List.of(labTest(sharad, "CBC"))));
        Map<String, Object> pub = new HashMap<>(mine);
        pub.put("name", "Shared " + tag);
        pub.put("shared", true);

        // Doctors only
        call(get("/api/favourites"), login("nurse@patilhospital.demo"), null, status().isForbidden());
        call(post("/api/favourites"), login("reception@patilhospital.demo"), mine, status().isForbidden());
        call(get("/api/favourites"), login("admin@patilhospital.demo"), null, status().isForbidden());

        JsonNode p = call(post("/api/favourites"), sharad, mine, status().isCreated());
        JsonNode s = call(post("/api/favourites"), sharad, pub, status().isCreated());
        String privateId = p.get("id").asText(), sharedId = s.get("id").asText();
        assertThat(p.get("mine").asBoolean()).isTrue();
        assertThat(p.get("items").get(0).get("frequency").asText()).isEqualTo("1-1-1");
        assertThat(p.get("labTests").get(0).get("code").asText()).isEqualTo("CBC");
        call(post("/api/favourites"), sharad, mine, status().isConflict());

        // A colleague sees only the shared one, and cannot change it
        JsonNode theirs = call(get("/api/favourites"), chandrakant, null, status().isOk());
        assertThat(has(theirs, sharedId)).isTrue();
        assertThat(has(theirs, privateId)).isFalse();
        call(get("/api/favourites/" + privateId), chandrakant, null, status().isNotFound());
        call(put("/api/favourites/" + privateId), chandrakant, mine, status().isNotFound());
        call(put("/api/favourites/" + sharedId), chandrakant, pub, status().isForbidden());
        call(delete("/api/favourites/" + sharedId), chandrakant, null, status().isForbidden());
        call(delete("/api/favourites/" + privateId), chandrakant, null, status().isNotFound());
        JsonNode seen = call(get("/api/favourites/" + sharedId), chandrakant, null, status().isOk());
        assertThat(seen.get("mine").asBoolean()).isFalse();
        assertThat(seen.get("ownerName").asText()).isEqualTo("Dr. Sharad Patil");
        // ... but can copy it to make their own
        JsonNode copy = call(post("/api/favourites/" + sharedId + "/copy"), chandrakant, null, status().isCreated());
        assertThat(copy.get("mine").asBoolean()).isTrue();
        assertThat(copy.get("shared").asBoolean()).isFalse();
        assertThat(copy.get("items")).hasSize(1);
        call(post("/api/favourites/" + privateId + "/copy"), chandrakant, null, status().isNotFound());

        // Another hospital sees neither
        assertThat(has(call(get("/api/favourites"), other, null, status().isOk()), sharedId)).isFalse();
        call(get("/api/favourites/" + sharedId), other, null, status().isNotFound());
        call(post("/api/favourites/" + sharedId + "/used"), other, null, status().isNotFound());

        // Suggestions match the diagnosis typed (in the body, not the address), own favourites first
        JsonNode sug = call(post("/api/favourites/suggest"), sharad, Map.of("diagnosis", "Fever, " + tag.toLowerCase() + " suspected"), status().isOk());
        assertThat(sug.get(0).get("diagnosis").asText()).contains(tag);
        assertThat(has(call(post("/api/favourites/suggest"), chandrakant, Map.of("diagnosis", tag), status().isOk()), privateId)).isFalse();
        JsonNode age = call(post("/api/favourites/suggest"), sharad, Map.of("diagnosis", "Acute gastroenteritis with mild dehydration"), status().isOk());
        assertThat(age.get(0).get("name").asText()).isEqualTo("Acute gastroenteritis");
        assertThat(call(post("/api/favourites/suggest"), sharad, Map.of("diagnosis", ""), status().isOk())).isEmpty();
        call(post("/api/favourites/" + sharedId + "/used"), chandrakant, null, status().isNoContent());

        // The owner changes and removes; a removed favourite is gone from every list
        Map<String, Object> changed = new HashMap<>(mine);
        changed.put("shared", true);
        changed.put("advice", "Fluids and rest");
        JsonNode updated = call(put("/api/favourites/" + privateId), sharad, changed, status().isOk());
        assertThat(updated.get("shared").asBoolean()).isTrue();
        assertThat(has(call(get("/api/favourites"), chandrakant, null, status().isOk()), privateId)).isTrue();
        call(delete("/api/favourites/" + privateId), sharad, null, status().isNoContent());
        call(delete("/api/favourites/" + sharedId), sharad, null, status().isNoContent());
        call(delete("/api/favourites/" + copy.get("id").asText()), chandrakant, null, status().isNoContent());
        assertThat(has(call(get("/api/favourites"), sharad, null, status().isOk()), privateId)).isFalse();
        assertThat(has(call(get("/api/favourites"), chandrakant, null, status().isOk()), sharedId)).isFalse();
        call(get("/api/favourites/" + privateId), sharad, null, status().isNotFound());
    }

    @Test
    void favouritesAreCheckedLikeAPrescription() throws Exception {
        Cookie sharad = login("doctor@patilhospital.demo");
        Cookie other = login("doctor@hospital-b.demo");
        String tag = "Check" + ThreadLocalRandom.current().nextInt(100000, 999999);
        Map<String, Object> item = new HashMap<>(Map.of("medicineName", "Paracetamol 650 mg Tablet", "dose", "1 tablet", "frequency", "1-0-1"));
        call(post("/api/favourites"), sharad, Map.of("name", "", "items", List.of(item)), status().isBadRequest());
        call(post("/api/favourites"), sharad, Map.of("name", tag, "items", List.of()), status().isBadRequest());
        List<Object> withNull = new ArrayList<>();
        withNull.add(null);
        call(post("/api/favourites"), sharad, Map.of("name", tag, "items", withNull), status().isBadRequest());
        List<Object> many = new ArrayList<>();
        for (int i = 0; i < 31; i++) many.add(item);
        call(post("/api/favourites"), sharad, Map.of("name", tag, "items", many), status().isBadRequest());
        call(post("/api/favourites"), sharad, Map.of("name", tag, "items", List.of(new HashMap<>(Map.of("medicineName", "x".repeat(201))))),
                status().isBadRequest());
        // A medicine or lab test from another hospital's catalogue is refused
        String foreignMedicine = call(get("/api/medicines?q=Paracetamol"), other, null, status().isOk()).get(0).get("id").asText();
        Map<String, Object> foreign = new HashMap<>(item);
        foreign.put("medicineId", foreignMedicine);
        call(post("/api/favourites"), sharad, Map.of("name", tag, "items", List.of(foreign)), status().isBadRequest());
        call(post("/api/favourites"), sharad, Map.of("name", tag, "items", List.of(item), "labTestIds", List.of(uuid())), status().isBadRequest());
        // A medicine typed by hand (not in the catalogue) is kept as typed, like on the consultation
        JsonNode ok = call(post("/api/favourites"), sharad, Map.of("name", tag, "items", List.of(item)), status().isCreated());
        assertThat(ok.get("items").get(0).get("medicineId").isNull()).isTrue();
        call(delete("/api/favourites/" + ok.get("id").asText()), sharad, null, status().isNoContent());
    }
}
