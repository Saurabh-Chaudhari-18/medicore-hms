package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ABHA number and address on the patient record: shape checks, one patient per ABHA, search, edit, hospital separation. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class AbhaTests extends ClinicalTestSupport {

    private static String randomAbha() {
        return "91" + String.format("%012d", ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
    }

    private static String dashed(String digits) {
        return digits.substring(0, 2) + "-" + digits.substring(2, 6) + "-" + digits.substring(6, 10) + "-" + digits.substring(10);
    }

    private Map<String, Object> patient(String first, String abha, String address) {
        String phone = "8" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
        Map<String, Object> p = new HashMap<>(Map.of("firstName", first, "lastName", "Abha" + phone.substring(6), "gender", "FEMALE",
                "dateOfBirth", "1992-04-04", "phone", phone, "city", "Chopda"));
        if (abha != null) p.put("abhaNumber", abha);
        if (address != null) p.put("abhaAddress", address);
        return p;
    }

    @Test
    void abhaIsCheckedStoredAndSearchable() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        String number = randomAbha();
        String address = "sunita" + ThreadLocalRandom.current().nextInt(100000, 999999) + "@sbx";

        // Shape checks, with the field named
        JsonNode bad = call(post("/api/patients"), reception, patient("Bad", "91-2345-6789-012", null), status().isBadRequest());
        assertThat(bad.get("fields").has("abhaNumber")).isTrue();
        call(post("/api/patients"), reception, patient("Bad", "91-2345-6789-01AB", null), status().isBadRequest());
        call(post("/api/patients"), reception, patient("Bad", "912345678901234", null), status().isBadRequest());
        JsonNode badAddress = call(post("/api/patients"), reception, patient("Bad", null, "ab@abdm"), status().isBadRequest());
        assertThat(badAddress.get("fields").has("abhaAddress")).isTrue();
        call(post("/api/patients"), reception, patient("Bad", null, "sunita.patil@gmail.com"), status().isBadRequest());
        call(post("/api/patients"), reception, patient("Bad", null, "sunita.p.patil@abdm"), status().isBadRequest());
        call(post("/api/patients"), reception, patient("Bad", null, ".sunitapatil@abdm"), status().isBadRequest());

        // Saved as digits, shown as XX-XXXX-XXXX-XXXX; the address in lower case
        JsonNode created = call(post("/api/patients"), reception, patient("Sunita", dashed(number), address.toUpperCase()), status().isCreated());
        String id = created.get("id").asText();
        assertThat(created.get("abhaNumber").asText()).isEqualTo(dashed(number));
        assertThat(created.get("abhaAddress").asText()).isEqualTo(address);
        assertThat(call(get("/api/patients/" + id), doctor, null, status().isOk()).get("abhaNumber").asText()).isEqualTo(dashed(number));
        boolean auditedAbha = false;
        for (JsonNode e : call(get("/api/audit?action=ABHA_NUMBER_RECORDED"), admin, null, status().isOk())) {
            if (e.get("entityId").asText().equals(id)) {
                auditedAbha = true;
                assertThat(e.get("detail").asText()).doesNotContain(number);
            }
        }
        assertThat(auditedAbha).isTrue();

        // Found by the number, with or without dashes, and by the address
        assertThat(call(get("/api/patients?q=" + number), reception, null, status().isOk()).toString()).contains(id);
        assertThat(call(get("/api/patients?q=" + dashed(number)), doctor, null, status().isOk()).toString()).contains(id);
        assertThat(call(get("/api/patients?q=" + address), reception, null, status().isOk()).toString()).contains(id);

        // One ABHA, one patient
        call(post("/api/patients?confirmDuplicate=true"), reception, patient("Other", number, null), status().isConflict());
        String otherId = call(post("/api/patients"), reception, patient("Other", null, null), status().isCreated()).get("id").asText();
        Map<String, Object> steal = patient("Other", number, null);
        call(put("/api/patients/" + otherId), reception, steal, status().isConflict());
        call(put("/api/patients/" + otherId), reception, patient("Other", null, address), status().isConflict());

        // An edit that leaves the fields out keeps them; an empty value removes them
        Map<String, Object> edit = patient("Sunita", null, null);
        edit.put("lastName", "Patil");
        JsonNode kept = call(put("/api/patients/" + id), reception, edit, status().isOk());
        assertThat(kept.get("abhaNumber").asText()).isEqualTo(dashed(number));
        edit.put("abhaNumber", "");
        edit.put("abhaAddress", "");
        JsonNode removed = call(put("/api/patients/" + id), reception, edit, status().isOk());
        assertThat(removed.get("abhaNumber").isNull()).isTrue();
        assertThat(removed.get("abhaAddress").isNull()).isTrue();
        // Now free for the right person
        assertThat(call(put("/api/patients/" + otherId), reception, steal, status().isOk()).get("abhaNumber").asText()).isEqualTo(dashed(number));

        // Another hospital does not find it, and may hold the same number for its own patient
        Cookie adminB = login("admin@hospital-b.demo");
        assertThat(call(get("/api/patients?q=" + number), adminB, null, status().isOk())).isEmpty();
        call(post("/api/patients"), adminB, patient("Bee", number, null), status().isCreated());
    }
}
