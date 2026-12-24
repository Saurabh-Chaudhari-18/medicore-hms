package com.medicore.hms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.demo.DemoDataSeeder;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Shared steps for the sec-auth reproduction tests: sign in, make a throw-away staff account, call the API. */
abstract class SecAuthTestSupport {

    static final String TEMP_PASSWORD = "Secauth-2026";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    /** Status and body of one request. */
    record Answer(int status, JsonNode body, String raw) {
    }

    Answer login(String email, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)))).andReturn();
        String raw = r.getResponse().getContentAsString();
        return new Answer(r.getResponse().getStatus(), raw.isEmpty() ? null : json.readTree(raw), raw);
    }

    Cookie session(String email, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)))).andReturn();
        if (r.getResponse().getStatus() != 200) {
            throw new AssertionError("Sign-in failed for " + email + ": " + r.getResponse().getStatus());
        }
        return r.getResponse().getCookie("MC_SESSION");
    }

    Cookie demo(String email) throws Exception {
        return session(email, DemoDataSeeder.DEMO_PASSWORD);
    }

    Answer call(MockHttpServletRequestBuilder request, Cookie session, Object body) throws Exception {
        if (session != null) request.cookie(session);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        MvcResult r = mvc.perform(request).andReturn();
        String raw = r.getResponse().getContentAsString();
        JsonNode node = null;
        try {
            node = raw.isEmpty() ? null : json.readTree(raw);
        } catch (Exception ignored) {
            // not JSON
        }
        return new Answer(r.getResponse().getStatus(), node, raw);
    }

    /** A fresh staff account in the admin's hospital, so a test never changes a demo account. Returns {id, email}. */
    String[] newStaff(Cookie admin, String role) throws Exception {
        String email = "secauth-" + role.toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.demo";
        Answer a = call(post("/api/staff"), admin, Map.of("fullName", "Secauth " + role, "email", email, "role", role,
                "password", TEMP_PASSWORD));
        if (a.status() != 201) throw new AssertionError("Could not create staff: " + a.raw());
        return new String[]{a.body().get("id").asText(), email};
    }

    UUID hospitalId(String code) {
        return jdbc.queryForObject("SELECT id FROM hospitals WHERE code = ?", UUID.class, code);
    }

    UUID userId(String email) {
        return jdbc.queryForObject("SELECT id FROM user_accounts WHERE lower(email) = lower(?)", UUID.class, email);
    }

    /** Any one row id of a table that belongs to the given hospital, or null. */
    UUID anyId(String table, UUID hospitalId) {
        return jdbc.queryForList("SELECT id FROM " + table + " WHERE hospital_id = ? LIMIT 1", UUID.class, hospitalId)
                .stream().findFirst().orElse(null);
    }
}
