package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.demo.DemoDataSeeder;
import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The MVP's security promises, checked against a real PostgreSQL database:
 * sign-in, role restrictions, and that one hospital can never read another's records.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecurityAndTenantTests {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired HospitalRepository hospitals;
    @Autowired DepartmentRepository departments;

    private Cookie login(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + DemoDataSeeder.DEMO_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("MC_SESSION");
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        return cookie;
    }

    private UUID hospitalId(String code) {
        return hospitals.findAll().stream().filter(h -> h.getCode().equals(code)).map(Hospital::getId)
                .findFirst().orElseThrow();
    }

    @Test
    void wrongPasswordIsRejectedWithoutRevealingWhetherTheEmailExists() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@patilhospital.demo\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email or password is incorrect"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@nowhere.demo\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email or password is incorrect"));
    }

    @Test
    void requestsWithoutASessionAreRejected() throws Exception {
        mvc.perform(get("/api/departments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void signedInUserSeesTheirOwnHospital() throws Exception {
        Cookie session = login("reception@patilhospital.demo");
        mvc.perform(get("/api/auth/me").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("RECEPTIONIST"))
                .andExpect(jsonPath("$.hospitalCode").value("PHC"));
    }

    @Test
    void hospitalListsOnlyItsOwnDepartments() throws Exception {
        Cookie session = login("admin@patilhospital.demo");
        String body = mvc.perform(get("/api/departments").cookie(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode list = json.readTree(body);
        assertThat(list).isNotEmpty();
        UUID hospitalA = hospitalId("PHC");
        for (JsonNode d : list) {
            Department dept = departments.findById(UUID.fromString(d.get("id").asText())).orElseThrow();
            assertThat(dept.getHospitalId()).isEqualTo(hospitalA);
        }
        assertThat(body).doesNotContain("Cardiology"); // only Hospital B has Cardiology
    }

    @Test
    void anotherHospitalsRecordAnswersNotFound() throws Exception {
        UUID otherHospitalsDepartment = departments.findAllByHospitalIdOrderByNameAsc(hospitalId("DHB"))
                .getFirst().getId();
        Cookie session = login("admin@patilhospital.demo");
        mvc.perform(get("/api/departments/" + otherHospitalsDepartment).cookie(session))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyAdminsCanCreateDepartmentsAndTheChangeIsAudited() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        mvc.perform(post("/api/departments").cookie(reception).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Dermatology\"}"))
                .andExpect(status().isForbidden());

        Cookie admin = login("admin@patilhospital.demo");
        String name = "Dermatology " + UUID.randomUUID().toString().substring(0, 6);
        mvc.perform(post("/api/departments").cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(name));
        mvc.perform(post("/api/departments").cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name.toUpperCase() + "\"}"))
                .andExpect(status().isConflict());

        String audit = mvc.perform(get("/api/audit").cookie(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(audit).contains("DEPARTMENT_CREATED").contains(name);

        mvc.perform(get("/api/audit").cookie(reception)).andExpect(status().isForbidden());
    }

    @Test
    void aForgedTokenIsRejected() throws Exception {
        Cookie forged = new Cookie("MC_SESSION", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.invalid-signature");
        mvc.perform(get("/api/departments").cookie(forged)).andExpect(status().isUnauthorized());
    }
}
