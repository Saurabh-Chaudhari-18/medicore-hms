package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * sec-auth: what happens to a session after the account changes, and how sign-in stands up to guessing.
 * Each test asserts the SAFE behaviour, so a failing test is a confirmed finding.
 * Every test uses a throw-away account, so no demo account is changed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecAuthSessionTests extends SecAuthTestSupport {

    /** Finding: changing your password (for example after a colleague saw it) leaves every other session working. */
    @Test
    void changingThePasswordEndsTheOtherSessions() throws Exception {
        Cookie admin = demo("admin@patilhospital.demo");
        String[] nurse = newStaff(admin, "NURSE");
        Cookie stolen = session(nurse[1], TEMP_PASSWORD);   // e.g. left open on the ward PC, or copied
        Cookie own = session(nurse[1], TEMP_PASSWORD);
        Answer change = call(post("/api/auth/password"), own,
                Map.of("currentPassword", TEMP_PASSWORD, "newPassword", "Changed-2026x"));
        assertThat(change.status()).isEqualTo(200);

        Answer after = call(get("/api/ipd/board"), stolen, null);
        assertThat(after.status()).as("old session after the password was changed").isEqualTo(401);
    }

    /** Finding: the admin resetting a password after a suspected break-in does not throw the intruder out. */
    @Test
    void anAdminPasswordResetEndsExistingSessions() throws Exception {
        Cookie admin = demo("admin@patilhospital.demo");
        String[] cashier = newStaff(admin, "CASHIER");
        Cookie intruder = session(cashier[1], TEMP_PASSWORD);
        Answer reset = call(post("/api/staff/" + cashier[0] + "/password"), admin, Map.of("newPassword", "Reset-2026xy"));
        assertThat(reset.status()).isEqualTo(200);

        Answer after = call(get("/api/invoices"), intruder, null);
        assertThat(after.status()).as("intruder's session after the admin reset the password").isEqualTo(401);
    }

    /** Finding: signing out only asks the browser to forget the cookie; the token itself stays valid for 8 hours. */
    @Test
    void signingOutEndsTheSessionOnTheServer() throws Exception {
        Cookie admin = demo("admin@patilhospital.demo");
        String[] rec = newStaff(admin, "RECEPTIONIST");
        Cookie s = session(rec[1], TEMP_PASSWORD);
        Cookie copy = new Cookie(s.getName(), s.getValue());
        Answer out = call(post("/api/auth/logout"), s, null);
        assertThat(out.status()).isEqualTo(204);

        Answer after = call(get("/api/patients"), copy, null);
        assertThat(after.status()).as("the same token after sign-out").isEqualTo(401);
    }

    /** Finding: deactivating blocks a session, but switching the account back on revives every old token. */
    @Test
    void reactivatingAnAccountDoesNotReviveOldSessions() throws Exception {
        Cookie admin = demo("admin@patilhospital.demo");
        String[] lab = newStaff(admin, "LAB_TECH");
        Cookie old = session(lab[1], TEMP_PASSWORD);
        assertThat(call(post("/api/staff/" + lab[0] + "/status"), admin, Map.of("active", false)).status()).isEqualTo(200);
        assertThat(call(get("/api/lab/orders"), old, null).status()).isEqualTo(401);
        assertThat(call(post("/api/staff/" + lab[0] + "/status"), admin, Map.of("active", true)).status()).isEqualTo(200);

        assertThat(call(get("/api/lab/orders"), old, null).status())
                .as("a token issued before the account was switched off").isEqualTo(401);
    }

    /** Finding: no lockout or slow-down; a bot can keep guessing a known staff email for ever. */
    @Test
    void manyWrongPasswordsLockOrSlowTheAccount() throws Exception {
        Cookie admin = demo("admin@patilhospital.demo");
        String[] doc = newStaff(admin, "PHARMACIST");
        List<Integer> codes = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            codes.add(login(doc[1], "Guess-" + i + "abc").status());
        }
        assertThat(codes).as("wrong guesses are refused, and after a few the account is locked").containsOnly(401, 429).contains(429);
        Answer right = login(doc[1], TEMP_PASSWORD);
        assertThat(right.status()).as("correct password straight after 30 wrong guesses").isNotEqualTo(200);
    }

    /**
     * Finding: the admin's audit screen shows only the latest 100 events, and every failed sign-in by a stranger
     * adds one. A stranger (or a staff member covering their tracks) can push real events off the screen.
     */
    @Test
    void failedSignInsByAStrangerCannotHideRealEventsFromTheAuditScreen() throws Exception {
        Cookie adminB = demo("admin@hospital-b.demo");
        UUID patient = anyId("patients", hospitalId("DHB"));
        String[] target = newStaff(adminB, "RECEPTIONIST"); // any known staff email of hospital B will do
        assertThat(call(get("/api/patients/" + patient), adminB, null).status()).isEqualTo(200); // PATIENT_VIEWED
        for (int i = 0; i < 100; i++) {
            login(target[1], "not-the-password-" + i);
        }
        JsonNode audit = call(get("/api/audit"), adminB, null).body();
        boolean stillVisible = false;
        for (JsonNode e : audit) {
            if (e.get("action").asText().equals("PATIENT_VIEWED") && patient.toString().equals(e.get("entityId").asText())) {
                stillVisible = true;
            }
        }
        assertThat(stillVisible).as("the patient-record view, after 100 failed sign-ins by a stranger").isTrue();
    }

    /** Finding: a wrong password for a real account takes a bcrypt check (~80 ms); an unknown email answers at once. */
    @Test
    void signInTimeDoesNotRevealWhichEmailsExist() throws Exception {
        login("admin@patilhospital.demo", "warm-up-1");
        login("nobody-" + UUID.randomUUID() + "@patilhospital.demo", "warm-up-1");
        long known = 0, unknown = 0;
        for (int i = 0; i < 8; i++) {
            long t0 = System.nanoTime();
            login("admin@patilhospital.demo", "wrong-" + i + "x");
            long t1 = System.nanoTime();
            login("nobody-" + i + "-" + UUID.randomUUID() + "@patilhospital.demo", "wrong-" + i + "x");
            long t2 = System.nanoTime();
            known += t1 - t0;
            unknown += t2 - t1;
        }
        double ratio = (double) known / Math.max(1, unknown);
        assertThat(ratio).as("time for a real email / time for an unknown one (known %d ms, unknown %d ms)",
                known / 8_000_000, unknown / 8_000_000).isLessThan(3.0);
    }
}
