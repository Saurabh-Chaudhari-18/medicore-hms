package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.medicore.hms.booking.BookingRateLimiter;
import com.medicore.hms.common.TooManyRequestsException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * sec-robust: requests that cost the server far more than they should. Each test fails today and passes once the
 * limit is in place.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecRobustResourceTests extends SecRobustSupport {

    /**
     * Lab results take any number of test lines (no @Size on items). One request that repeats a real line thousands
     * of times runs for many seconds inside one transaction, holding the order's row lock and a pool connection.
     * A small order has a handful of lines; 500 must be refused.
     */
    @Test
    void labResultsRefuseThousandsOfRepeatedLines() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie lab = login("lab@patilhospital.demo");
        String patient = newPatient(reception, "FEMALE");
        String test = ok(get("/api/lab/tests"), lab, null).get(0).get("id").asText();
        JsonNode order = ok(post("/api/lab/orders"), doctor, Map.of("patientId", patient, "testIds", List.of(test)));
        String orderId = order.has("order") ? order.get("order").get("id").asText() : order.get("id").asText();
        ok(post("/api/lab/orders/" + orderId + "/collect"), lab, null);
        String item = jdbc.queryForObject("SELECT id::text FROM lab_order_items WHERE order_id = ?::uuid LIMIT 1", String.class, orderId);

        List<Map<String, Object>> results = new ArrayList<>();
        for (int i = 0; i < 60; i++) results.add(Map.of("name", "R" + i, "value", String.valueOf(i)));
        List<Map<String, Object>> items = Collections.nCopies(500, Map.of("itemId", item, "results", results));
        long start = System.nanoTime();
        int status = mvc.perform(post("/api/lab/orders/" + orderId + "/results").cookie(lab)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("items", items, "complete", false))))
                .andReturn().getResponse().getStatus();
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(status).as("500 repeated lines x 60 results were accepted and took %d ms", ms).isEqualTo(400);
    }

    /**
     * The booking rate limiter keeps one entry per caller address for an hour. Past MAX_KEYS (20,000) it only drops
     * expired entries, so fresh addresses (forged X-Forwarded-For without Caddy, or an IPv6 /64 with it) make the map
     * grow without bound, and every request then scans the whole map.
     */
    @Test
    void bookingRateLimiterMapStaysBounded() throws Exception {
        BookingRateLimiter limiter = new BookingRateLimiter(0);
        for (int i = 0; i < 30_000; i++) {
            MockHttpServletRequest r = new MockHttpServletRequest();
            r.setRemoteAddr("2001:db8::" + Integer.toHexString(i));
            try {
                limiter.check(r, "lookup", 30);
            } catch (TooManyRequestsException ignored) {
                // not expected: every address is new
            }
        }
        Field f = BookingRateLimiter.class.getDeclaredField("hits");
        f.setAccessible(true);
        int size = ((Map<?, ?>) f.get(limiter)).size();
        assertThat(size).as("entries held by the rate limiter after 30,000 distinct callers").isLessThanOrEqualTo(20_001);
    }

    /**
     * The discharge WhatsApp text runs advice.replaceAll("\\s*\\n\\s*", "; "), which is quadratic on a long run of
     * spaces without a newline. 6,000 characters (the @Size limit) costs a few hundred milliseconds of CPU per preview.
     */
    @Test
    void dischargeAdviceShorteningIsLinear() throws Exception {
        Method m = Class.forName("com.medicore.hms.communication.WhatsAppService").getDeclaredMethod("shortAdvice", String.class);
        m.setAccessible(true);
        String advice = "Rest" + " ".repeat(5990) + "ok";
        m.invoke(null, advice); // warm up
        long start = System.nanoTime();
        m.invoke(null, advice);
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(ms).as("milliseconds to shorten 6,000 characters of advice").isLessThan(20);
    }

    /**
     * POST /api/staff/{id}/status has no @Valid and a primitive boolean: an empty or garbled body ({}) switches the
     * account off instead of being refused.
     */
    @Test
    void emptyStaffStatusBodyDoesNotDeactivateTheAccount() throws Exception {
        Cookie admin = login("admin@patilhospital.demo");
        JsonNode staff = ok(post("/api/staff"), admin, Map.of("fullName", "Status Probe", "email",
                "status-" + phone() + "@patilhospital.demo", "role", "NURSE", "password", "Probe1234"));
        String id = staff.get("id").asText();
        mvc.perform(post("/api/staff/" + id + "/status").cookie(admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn();
        Boolean active = jdbc.queryForObject("SELECT active FROM user_accounts WHERE id = ?::uuid", Boolean.class, id);
        assertThat(active).as("account still active after POST {} to its status").isTrue();
    }
}
