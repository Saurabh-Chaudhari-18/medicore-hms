package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.booking.BookingRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * sec-public: what a stranger with only the public booking page can do. Every test here states the
 * SAFE behaviour and fails on the current code; the failure is the proof of the finding.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecPublicBookingTests {

    private static final String BASE = "/api/public/hospitals/PHC";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private static String randomAddress() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return "10." + r.nextInt(1, 255) + "." + r.nextInt(255) + "." + r.nextInt(255);
    }

    private static String phone() {
        return "8" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
    }

    private MvcResult call(MockHttpServletRequestBuilder request, String forwardedFor, Object body) throws Exception {
        // The web app forwards whatever X-Forwarded-For the caller sent (or none); the backend sees
        // the web app's own address as the remote address. MockMvc's remote address is 127.0.0.1.
        if (forwardedFor != null) request.header("X-Forwarded-For", forwardedFor);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(request).andReturn();
    }

    private JsonNode body(MvcResult r) throws Exception {
        String s = r.getResponse().getContentAsString();
        return s.isEmpty() ? json.createObjectNode() : json.readTree(s);
    }

    private String doctor(String name) throws Exception {
        JsonNode hospital = body(call(get(BASE), randomAddress(), null));
        for (JsonNode dept : hospital.get("departments")) {
            for (JsonNode d : dept.get("doctors")) {
                if (d.get("name").asText().equals(name)) return d.get("id").asText();
            }
        }
        throw new AssertionError("no doctor " + name);
    }

    private Map<String, Object> booking(String doctorId, String date, String time, String phone) {
        Map<String, Object> b = new HashMap<>();
        b.put("doctorId", doctorId);
        b.put("date", date);
        b.put("time", time);
        b.put("name", "Sec Public Test");
        b.put("phone", phone);
        b.put("age", 33);
        b.put("gender", "FEMALE");
        b.put("language", "en");
        b.put("consent", true);
        return b;
    }

    /** Free slots (date, time, free places) for a doctor on days after today. */
    private List<String[]> freeSlots(String doctorId) throws Exception {
        JsonNode days = body(call(get(BASE + "/doctors/" + doctorId + "/availability"), randomAddress(), null)).get("days");
        List<String[]> out = new ArrayList<>();
        for (int i = 1; i < days.size(); i++) {
            for (JsonNode s : days.get(i).get("slots")) {
                if (s.get("free").asInt() > 0) {
                    out.add(new String[]{days.get(i).get("date").asText(), s.get("time").asText(), s.get("free").asText()});
                }
            }
        }
        return out;
    }

    private void fill(String doctorId, String date, String time, int places) throws Exception {
        for (int i = 0; i < places; i++) {
            MvcResult r = call(post(BASE + "/bookings"), randomAddress(), booking(doctorId, date, time, phone()));
            assertThat(r.getResponse().getStatus()).as("filling the slot").isEqualTo(201);
        }
    }

    /**
     * Finding: the booking limit (6 an hour) and the look-up limit (30 an hour) are per X-Forwarded-For
     * value, and the backend takes that value from the caller whenever the web app passes it on (the web
     * app never writes or overwrites it itself; only Caddy on the internet server does). A caller who
     * changes the header on every request is never slowed down.
     */
    @Test
    void forgedForwardedForMustNotGiveUnlimitedLookups() throws Exception {
        int refused = 0;
        for (int i = 0; i < 40; i++) {
            MvcResult r = call(post(BASE + "/bookings/ZZZZZ" + (i % 9 + 1) + "/lookup"), randomAddress(),
                    Map.of("phone", "9876543210"));
            if (r.getResponse().getStatus() == 429) refused++;
        }
        assertThat(refused).as("40 look-ups from one connection, each with a made-up X-Forwarded-For, should be slowed down")
                .isGreaterThan(0);
    }

    /**
     * Finding: the answer to a booking attempt tells a stranger whether a given mobile number already has
     * a booking with a given doctor on a given day (ALREADY_BOOKED), and nothing is created when the
     * stranger aims at a full slot. With a known person's number this reveals, for example, a visit to the
     * gynaecologist, without sign-in, OTP or any trace in the booking list.
     */
    @Test
    void bookingAnswerMustNotRevealWhetherANumberHasBookedThatDoctor() throws Exception {
        String doctor = doctor("Dr. Pratibha Patil");
        List<String[]> slots = freeSlots(doctor);
        assertThat(slots.size()).as("free slots in the coming week").isGreaterThan(2);
        String[] victimSlot = slots.get(0);
        String[] full = slots.stream().filter(s -> s[0].equals(victimSlot[0]) && !s[1].equals(victimSlot[1]))
                .findFirst().orElseThrow();

        // The victim books normally.
        String victim = phone();
        assertThat(call(post(BASE + "/bookings"), randomAddress(), booking(doctor, victimSlot[0], victimSlot[1], victim))
                .getResponse().getStatus()).isEqualTo(201);
        // The stranger fills another slot that day (or finds one already full).
        fill(doctor, full[0], full[1], Integer.parseInt(full[2]));

        Integer before = jdbc.queryForObject("SELECT count(*) FROM online_bookings", Integer.class);
        JsonNode aboutVictim = body(call(post(BASE + "/bookings"), randomAddress(), booking(doctor, full[0], full[1], victim)));
        JsonNode aboutNobody = body(call(post(BASE + "/bookings"), randomAddress(), booking(doctor, full[0], full[1], phone())));
        Integer after = jdbc.queryForObject("SELECT count(*) FROM online_bookings", Integer.class);

        assertThat(after).as("the probes create nothing, so they leave no trace").isEqualTo(before);
        assertThat(aboutVictim.path("code").asText())
                .as("a probe with the victim's number must get the same answer as a probe with a random number")
                .isEqualTo(aboutNobody.path("code").asText());
    }

    /**
     * Finding: no proof that the mobile number belongs to the person booking (no OTP). A stranger can hold
     * three upcoming bookings on someone else's number, after which that person cannot book online at all
     * ("already has 3 upcoming bookings"), and reception's reminders go to that person.
     */
    @Test
    void strangerMustNotBeAbleToUseUpSomeoneElsesNumber() throws Exception {
        String doctor = doctor("Dr. Sharad Patil");
        List<String[]> slots = freeSlots(doctor);
        String victim = phone();
        List<String> days = slots.stream().map(s -> s[0]).distinct().limit(4).toList();
        assertThat(days).hasSize(4);
        for (int i = 0; i < 3; i++) {
            String day = days.get(i);
            String[] s = slots.stream().filter(x -> x[0].equals(day)).findFirst().orElseThrow();
            assertThat(call(post(BASE + "/bookings"), randomAddress(), booking(doctor, s[0], s[1], victim))
                    .getResponse().getStatus()).as("stranger's booking on the victim's number").isEqualTo(201);
        }
        String[] own = slots.stream().filter(x -> x[0].equals(days.get(3))).findFirst().orElseThrow();
        MvcResult victimTries = call(post(BASE + "/bookings"), randomAddress(), booking(doctor, own[0], own[1], victim));
        assertThat(victimTries.getResponse().getStatus())
                .as("the real owner of the number can still book: " + victimTries.getResponse().getContentAsString())
                .isEqualTo(201);
    }

    /**
     * Finding: the limiter keeps an entry for every address it has seen in the last hour; the clean-up
     * at 20,000 entries only drops expired ones, so with fresh addresses (forged X-Forwarded-For, or many
     * IPv6 addresses) the map grows without bound and every request then scans the whole map.
     */
    @Test
    void rateLimiterMemoryMustStayBounded() throws Exception {
        BookingRateLimiter limiter = new BookingRateLimiter(1);
        for (int i = 0; i < 30_000; i++) {
            MockHttpServletRequest r = new MockHttpServletRequest();
            r.addHeader("X-Forwarded-For", "2001:db8::" + Integer.toHexString(i));
            try {
                limiter.check(r, "lookup", 30);
            } catch (com.medicore.hms.common.TooManyRequestsException slowedDown) {
                // One /64 network is one caller, so it is slowed down; what matters here is the memory.
            }
        }
        Field f = BookingRateLimiter.class.getDeclaredField("hits");
        f.setAccessible(true);
        int size = ((Map<?, ?>) f.get(limiter)).size();
        assertThat(size).as("entries kept after 30,000 callers in one hour").isLessThanOrEqualTo(20_001);
    }
}
