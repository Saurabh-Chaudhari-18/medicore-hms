package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * sec-robust: inputs that make the backend answer HTTP 500 instead of a clean 4xx. Each test fails today with
 * "HTTP 500: the request escaped as ..." and passes once the input is rejected with a 400.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecRobustMalformedInputTests extends SecRobustSupport {

    private static final String FAR_FUTURE_DATE = "+999999999-12-31";
    private static final String FAR_PAST_DATE = "-999999999-01-01";
    private static final String FAR_PAST_INSTANT = "-1000000000-01-01T00:00:00Z";
    /** 84 characters: BCrypt takes at most 72 bytes and Spring Security 6.4 throws for longer passwords. */
    private static final String LONG_PASSWORD = "Abc1" + "a".repeat(80);

    // ---------------------------------------------------------------- passwords over 72 bytes

    @Test
    void staffAccountWithPasswordOver72BytesIsRejectedNotA500() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        expectClientError(post("/api/staff"), admin, json.writeValueAsString(Map.of("fullName", "Long Password",
                "email", "long-" + phone() + "@patilhospital.demo", "role", "NURSE", "password", LONG_PASSWORD)));
    }

    @Test
    void changingToAPasswordOver72BytesIsRejectedNotA500() throws Exception {
        Cookie doctor = login("doctor@patilhospital.demo");
        expectClientError(post("/api/auth/password"), doctor, json.writeValueAsString(Map.of(
                "currentPassword", com.medicore.hms.demo.DemoDataSeeder.DEMO_PASSWORD, "newPassword", LONG_PASSWORD)));
    }

    @Test
    void doctorAccountWithPasswordOver72BytesIsRejectedNotA500() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        String dept = jdbc.queryForObject("SELECT id::text FROM departments WHERE hospital_id = ?::uuid LIMIT 1", String.class,
                hospitalId("PHC"));
        expectClientError(post("/api/doctors"), admin, json.writeValueAsString(Map.of("fullName", "Dr. Long Password",
                "email", "long-" + phone() + "@patilhospital.demo", "password", LONG_PASSWORD, "departmentId", dept,
                "feeNew", 300, "feeFollowUp", 200)));
    }

    // ---------------------------------------------------------------- dates at the edge of LocalDate / Instant

    @Test
    void cashDayWithFarFutureDateIsRejected() throws Exception {
        expectClientError(get("/api/cash/day").param("date", FAR_FUTURE_DATE), login("cashier@patilhospital.demo"), null);
    }

    @Test
    void cashOverviewWithFarPastDateIsRejected() throws Exception {
        expectClientError(get("/api/cash/overview").param("date", FAR_PAST_DATE), login("admin@patilhospital.demo"), null);
    }

    @Test
    void invoicesWithFarFutureDateIsRejected() throws Exception {
        expectClientError(get("/api/invoices").param("date", FAR_FUTURE_DATE), login("cashier@patilhospital.demo"), null);
    }

    @Test
    void labWorklistWithFarPastDateIsRejected() throws Exception {
        expectClientError(get("/api/lab/orders").param("date", FAR_PAST_DATE), login("lab@patilhospital.demo"), null);
    }

    @Test
    void pharmacySalesWithFarFutureDateIsRejected() throws Exception {
        expectClientError(get("/api/pharmacy/sales").param("date", FAR_FUTURE_DATE), login("pharmacy@patilhospital.demo"), null);
    }

    @Test
    void tallyExportWithFarFutureDateIsRejected() throws Exception {
        expectClientError(get("/api/exports/tally-receipts.xml").param("date", FAR_FUTURE_DATE), login("cashier@patilhospital.demo"), null);
    }

    @Test
    void birthRegisterWithFarRangeIsRejected() throws Exception {
        expectClientError(get("/api/maternity/births").param("from", FAR_PAST_DATE).param("to", FAR_FUTURE_DATE),
                login("admin@patilhospital.demo"), null);
    }

    @Test
    void cashCloseWithFarPastDateIsRejected() throws Exception {
        expectClientError(post("/api/cash/close"), login("cashier@patilhospital.demo"),
                "{\"date\":\"" + FAR_PAST_DATE + "\",\"openingFloat\":0,\"countedCash\":0}");
    }

    @Test
    void icuHourAmendmentsWithFarPastHourIsRejected() throws Exception {
        String admission = icuAdmission();
        expectClientError(get("/api/icu/admissions/" + admission + "/hours/amendments").param("hour", FAR_PAST_INSTANT),
                login("nurse@patilhospital.demo"), null);
    }

    @Test
    void icuHourWithFarPastHourIsRejected() throws Exception {
        expectClientError(post("/api/icu/admissions/" + icuAdmission() + "/hours"), login("nurse@patilhospital.demo"),
                "{\"hour\":\"" + FAR_PAST_INSTANT + "\",\"heartRate\":80}");
    }

    @Test
    void icuInfusionStartingInTheFarPastIsRejected() throws Exception {
        expectClientError(post("/api/icu/admissions/" + icuAdmission() + "/infusions"), login("nurse@patilhospital.demo"),
                "{\"drug\":\"Noradrenaline\",\"unit\":\"mcg/min\",\"rate\":5,\"at\":\"" + FAR_PAST_INSTANT + "\"}");
    }

    @Test
    void medicationDoseScheduledInTheFarPastIsRejected() throws Exception {
        String order = jdbc.queryForObject("""
                SELECT o.id::text FROM medication_orders o JOIN admissions a ON a.id = o.admission_id
                WHERE o.hospital_id = ?::uuid AND o.stopped_at IS NULL AND a.status = 'ADMITTED' LIMIT 1
                """, String.class, hospitalId("PHC"));
        expectClientError(post("/api/medication/orders/" + order + "/doses"), login("nurse@patilhospital.demo"),
                "{\"scheduledAt\":\"" + FAR_PAST_INSTANT + "\",\"status\":\"GIVEN\"}");
    }

    @Test
    void deliveryInTheFarPastIsRejected() throws Exception {
        expectClientError(post("/api/maternity/deliveries"), login("doctor@patilhospital.demo"),
                "{\"admissionId\":\"" + admittedIn("Maternity") + "\",\"labourOnset\":\"SPONTANEOUS\",\"deliveredAt\":\""
                        + FAR_PAST_INSTANT + "\",\"mode\":\"NORMAL\",\"attendantName\":\"Sister A\",\"attendantType\":\"NURSE_MIDWIFE\","
                        + "\"babies\":[{\"sex\":\"MALE\",\"weightGrams\":3000,\"birthStatus\":\"STILLBIRTH\"}]}");
    }

    // ---------------------------------------------------------------- null elements inside lists

    @Test
    void labResultsWithNullLineIsRejected() throws Exception {
        String order = collectedOrder();
        expectClientError(post("/api/lab/orders/" + order + "/results"), login("lab@patilhospital.demo"),
                "{\"items\":[null],\"complete\":false}");
    }

    @Test
    void labResultsWithNullResultIsRejected() throws Exception {
        String order = collectedOrder();
        String item = jdbc.queryForObject("SELECT id::text FROM lab_order_items WHERE order_id = ?::uuid LIMIT 1", String.class, order);
        expectClientError(post("/api/lab/orders/" + order + "/results"), login("lab@patilhospital.demo"),
                "{\"items\":[{\"itemId\":\"" + item + "\",\"results\":[null]}],\"complete\":false}");
    }

    @Test
    void pharmacySaleWithNullLineIsRejected() throws Exception {
        expectClientError(post("/api/pharmacy/sales"), login("pharmacy@patilhospital.demo"),
                "{\"customerName\":\"Walk-in\",\"lines\":[null],\"paymentMode\":\"CASH\",\"idempotencyKey\":\"sr-" + phone() + "\"}");
    }

    @Test
    void deliveryWithNullBabyIsRejected() throws Exception {
        expectClientError(post("/api/maternity/deliveries"), login("doctor@patilhospital.demo"),
                "{\"admissionId\":\"" + admittedIn("Maternity") + "\",\"labourOnset\":\"SPONTANEOUS\",\"deliveredAt\":\"2026-01-01T10:00:00Z\","
                        + "\"mode\":\"NORMAL\",\"attendantName\":\"Sister A\",\"attendantType\":\"NURSE_MIDWIFE\",\"babies\":[null]}");
    }

    // ---------------------------------------------------------------- numbers

    @Test
    void gstRateWithHugeExponentIsRejected() throws Exception {
        String medicine = jdbc.queryForObject("SELECT id::text FROM medicines WHERE hospital_id = ?::uuid LIMIT 1", String.class,
                hospitalId("PHC"));
        expectClientError(put("/api/pharmacy/tax-rates/" + medicine), login("admin@patilhospital.demo"),
                "{\"hsnCode\":\"3004\",\"gstRate\":1e999999999}");
    }

    // ---------------------------------------------------------------- helpers

    private String icuAdmission() {
        return admittedIn("ICU");
    }

    /** An admitted patient of Patil Hospital whose current bed is in a ward with this text in its name. */
    private String admittedIn(String wardText) {
        List<String> ids = jdbc.queryForList("""
                SELECT a.id::text FROM admissions a
                JOIN bed_stays s ON s.admission_id = a.id AND s.to_at IS NULL
                JOIN beds b ON b.id = s.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.hospital_id = ?::uuid AND a.status = 'ADMITTED' AND w.name LIKE ? LIMIT 1
                """, String.class, hospitalId("PHC"), "%" + wardText + "%");
        if (ids.isEmpty()) throw new AssertionError("No admitted patient in a " + wardText + " ward in the demo data");
        return ids.get(0);
    }

    /** A new lab order with its sample collected, ready for results. */
    private String collectedOrder() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie lab = login("lab@patilhospital.demo");
        String patient = newPatient(reception, "MALE");
        String test = ok(get("/api/lab/tests"), lab, null).get(0).get("id").asText();
        JsonNode order = ok(post("/api/lab/orders"), doctor, Map.of("patientId", patient, "testIds", List.of(test)));
        String id = order.has("order") ? order.get("order").get("id").asText() : order.get("id").asText();
        ok(post("/api/lab/orders/" + id + "/collect"), lab, null);
        return id;
    }
}
