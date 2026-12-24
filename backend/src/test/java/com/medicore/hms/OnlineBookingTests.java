package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.common.IndiaTime;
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

import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The public booking page and reception's check-in of online bookings. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class OnlineBookingTests {

    private static final String BASE = "/api/public/hospitals/PHC";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    /** Each test caller gets its own address, so the rate limit of one test does not hit another. */
    private String address = newAddress();

    private static String newAddress() {
        return "10.9." + ThreadLocalRandom.current().nextInt(255) + "." + ThreadLocalRandom.current().nextInt(255);
    }

    private JsonNode call(MockHttpServletRequestBuilder request, Cookie session, Object body, ResultMatcher expected)
            throws Exception {
        request.header("X-Forwarded-For", address);
        if (session != null) request.cookie(session);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        String response = mvc.perform(request).andExpect(expected).andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? json.createObjectNode() : json.readTree(response);
    }

    private Cookie login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", DemoDataSeeder.DEMO_PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("MC_SESSION");
    }

    private static String phone() {
        return "7" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
    }

    private String doctorId(JsonNode hospital, String name) {
        for (JsonNode dept : hospital.get("departments")) {
            for (JsonNode d : dept.get("doctors")) {
                if (d.get("name").asText().equals(name)) return d.get("id").asText();
            }
        }
        throw new AssertionError("Doctor not on the public page: " + name);
    }

    private Map<String, Object> request(String doctorId, String date, String time, String phone) {
        Map<String, Object> body = new HashMap<>();
        body.put("doctorId", doctorId);
        body.put("date", date);
        body.put("time", time);
        body.put("name", "Test Patient");
        body.put("phone", phone);
        body.put("age", 40);
        body.put("gender", "FEMALE");
        body.put("language", "mr");
        body.put("consent", true);
        return body;
    }

    @Test
    void bookLookUpAndCancelWithoutSigningIn() throws Exception {
        JsonNode hospital = call(get(BASE), null, null, status().isOk());
        assertThat(hospital.get("name").asText()).startsWith("Patil Hospital");
        assertThat(hospital.toString()).doesNotContain("9800000001");   // no patient data on the public page
        String doctor = doctorId(hospital, "Dr. Sharad Patil");
        String casualty = doctorId(hospital, "Dr. Chandrakant Barela");

        // A fully free slot on a later day (today's slots depend on the time the test runs).
        JsonNode days = call(get(BASE + "/doctors/" + doctor + "/availability"), null, null, status().isOk()).get("days");
        String date = null;
        String time = null;
        for (int i = 1; i < days.size() && date == null; i++) {
            for (JsonNode slot : days.get(i).get("slots")) {
                if (slot.get("free").asInt() == 2) {
                    date = days.get(i).get("date").asText();
                    time = slot.get("time").asText();
                    break;
                }
            }
        }
        assertThat(date).as("a free slot in the coming week").isNotNull();

        String first = phone();
        JsonNode booked = call(post(BASE + "/bookings"), null, request(doctor, date, time, first), status().isCreated());
        String reference = booked.get("reference").asText();
        assertThat(reference).hasSize(6);
        assertThat(booked.get("status").asText()).isEqualTo("BOOKED");
        assertThat(booked.get("doctorName").asText()).isEqualTo("Dr. Sharad Patil");

        // The same number cannot book the same doctor twice on one day.
        call(post(BASE + "/bookings"), null, request(doctor, date, time, first), status().isConflict());
        // A slot takes two people; the third is turned away.
        call(post(BASE + "/bookings"), null, request(doctor, date, time, phone()), status().isCreated());
        JsonNode full = call(post(BASE + "/bookings"), null, request(doctor, date, time, phone()), status().isConflict());
        assertThat(full.get("code").asText()).isEqualTo("SLOT_FULL");

        // Casualty is walk-in only; a filled hidden field marks a robot.
        call(post(BASE + "/bookings"), null, request(casualty, date, time, phone()), status().isBadRequest());
        Map<String, Object> robot = request(doctor, date, time, phone());
        robot.put("website", "http://spam.example");
        call(post(BASE + "/bookings"), null, robot, status().isBadRequest());

        // The booking opens only with its own mobile number.
        call(post(BASE + "/bookings/" + reference + "/lookup"), null, Map.of("phone", phone()), status().isNotFound());
        JsonNode found = call(post(BASE + "/bookings/" + reference.toLowerCase() + "/lookup"), null,
                Map.of("phone", first), status().isOk());
        assertThat(found.get("reference").asText()).isEqualTo(reference);

        JsonNode cancelled = call(post(BASE + "/bookings/" + reference + "/cancel"), null, Map.of("phone", first), status().isOk());
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        call(post(BASE + "/bookings/" + reference + "/cancel"), null, Map.of("phone", first), status().isBadRequest());

        // Cancelling frees the place again (from another visitor: this one has used its six bookings an hour).
        address = newAddress();
        call(post(BASE + "/bookings"), null, request(doctor, date, time, phone()), status().isCreated());
    }

    @Test
    void receptionChecksInAnOnlineBooking() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        String phone = phone();
        // A new name each run, so the duplicate-patient check does not stop a second run on the same database.
        String lastName = "Arrival" + (char) ('a' + ThreadLocalRandom.current().nextInt(26))
                + (char) ('a' + ThreadLocalRandom.current().nextInt(26)) + (char) ('a' + ThreadLocalRandom.current().nextInt(26));
        JsonNode patient = call(post("/api/patients"), reception, Map.of("firstName", "Online", "lastName", lastName,
                "gender", "MALE", "dateOfBirth", "1980-02-02", "phone", phone), status().isCreated());
        UUID doctor = jdbc.queryForObject("SELECT d.id FROM doctors d JOIN hospitals h ON h.id = d.hospital_id "
                + "WHERE h.code = 'PHC' AND d.full_name = 'Dr. Bharat Patil'", UUID.class);
        UUID hospital = jdbc.queryForObject("SELECT id FROM hospitals WHERE code = 'PHC'", UUID.class);
        UUID booking = UUID.randomUUID();
        // A request for today, made directly so the test does not depend on the time of day.
        jdbc.update("INSERT INTO online_bookings (id, hospital_id, reference, doctor_id, booking_date, slot_time, "
                        + "patient_name, phone, age, gender, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 46, 'MALE', 'BOOKED')",
                booking, hospital, "T" + phone.substring(5), doctor, IndiaTime.today(), LocalTime.of(10, 0),
                "Online Arrival", phone);

        JsonNode list = call(get("/api/online-bookings"), reception, null, status().isOk());
        JsonNode mine = null;
        for (JsonNode b : list) {
            if (b.get("id").asText().equals(booking.toString())) mine = b;
        }
        assertThat(mine).isNotNull();
        assertThat(mine.get("matches").get(0).get("id").asText()).isEqualTo(patient.get("id").asText());

        JsonNode one = call(get("/api/online-bookings/" + booking), reception, null, status().isOk());
        assertThat(one.get("phone").asText()).isEqualTo(phone);

        JsonNode visit = call(post("/api/online-bookings/" + booking + "/arrive"), reception,
                Map.of("patientId", patient.get("id").asText()), status().isOk());
        assertThat(visit.get("status").asText()).isEqualTo("WAITING");
        assertThat(visit.get("tokenNumber").asInt()).isPositive();
        assertThat(visit.get("notes").asText()).contains("Online booking");
        call(post("/api/online-bookings/" + booking + "/arrive"), reception,
                Map.of("patientId", patient.get("id").asText()), status().isBadRequest());

        // Only the front desk sees the requests.
        call(get("/api/online-bookings"), login("nurse@patilhospital.demo"), null, status().isForbidden());
        call(get("/api/online-bookings"), null, null, status().isUnauthorized());
    }

    @Test
    void oneAddressIsSlowedDown() throws Exception {
        Map<String, Object> robot = request(UUID.randomUUID().toString(), IndiaTime.today().toString(), "10:00", phone());
        robot.put("website", "x");
        for (int i = 0; i < 6; i++) {
            call(post(BASE + "/bookings"), null, robot, status().is4xxClientError());
        }
        call(post(BASE + "/bookings"), null, robot, status().isTooManyRequests());
    }
}
