package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.demo.DemoDataSeeder;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Shared steps for the sec-robust reproduction tests. {@link #expectClientError} turns an exception that escapes
 * the controller (which a real server answers with HTTP 500) into a readable test failure.
 */
abstract class SecRobustSupport {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    Cookie login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", DemoDataSeeder.DEMO_PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("MC_SESSION");
    }

    JsonNode ok(MockHttpServletRequestBuilder request, Cookie session, Object body) throws Exception {
        request.cookie(session);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MockHttpServletResponse r = mvc.perform(request).andReturn().getResponse();
        assertThat(r.getStatus()).as("setup step %s", r.getContentAsString()).isBetween(200, 299);
        return r.getContentAsString().isEmpty() ? json.createObjectNode() : json.readTree(r.getContentAsString());
    }

    /** Sends the raw JSON and requires a clean 4xx answer: no exception escaping to the servlet container (= HTTP 500). */
    MockHttpServletResponse expectClientError(MockHttpServletRequestBuilder request, Cookie session, String rawJson) {
        if (session != null) request.cookie(session);
        if (rawJson != null) request.contentType(MediaType.APPLICATION_JSON).content(rawJson);
        request.header("X-Forwarded-For", "10.77." + ThreadLocalRandom.current().nextInt(255) + "." + ThreadLocalRandom.current().nextInt(255));
        MockHttpServletResponse r;
        try {
            r = mvc.perform(request).andReturn().getResponse();
        } catch (Exception e) {
            Throwable root = e;
            while (root.getCause() != null) root = root.getCause();
            return fail("HTTP 500: the request escaped as " + root.getClass().getName() + ": " + root.getMessage());
        }
        assertThat(r.getStatus()).as("status for a malformed request").isBetween(400, 499);
        return r;
    }

    String hospitalId(String code) {
        return jdbc.queryForObject("SELECT id::text FROM hospitals WHERE code = ?", String.class, code);
    }

    static String phone() {
        return "7" + (100000000 + ThreadLocalRandom.current().nextInt(899999999));
    }

    String newPatient(Cookie reception, String gender) throws Exception {
        String phone = phone();
        JsonNode p = ok(post("/api/patients"), reception, Map.of("firstName", "Robust", "lastName", "Test" + phone.substring(5),
                "gender", gender, "dateOfBirth", "1990-05-01", "phone", phone, "city", "Chopda"));
        return p.get("patient") != null && !p.get("patient").isNull() ? p.get("patient").get("id").asText() : p.get("id").asText();
    }
}
