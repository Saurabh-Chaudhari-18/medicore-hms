package com.medicore.hms.security;

import com.medicore.hms.identity.SecurityProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * sec-auth: what the server believes from a session token. The token's hospital and role are used as they are;
 * only "is this user still active" is checked against the database. With the shipped default secret
 * (application.yml, used whenever JWT_SECRET is not set) anyone can mint such a token.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecAuthTokenTests extends SecAuthTestSupport {

    /** The default from application.yml, public in the repository. */
    static final String SHIPPED_DEFAULT_SECRET = "local-dev-only-secret-change-me-0123456789abcdef";

    @Autowired SecurityProperties props;

    private Cookie mint(String secret, UUID subject, UUID hospital, String role) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer("medicore-hms").subject(subject.toString())
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(3600)))
                .claim("hid", hospital.toString()).claim("role", role).claim("name", "Minted").build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return new Cookie("MC_SESSION", jwt.serialize());
    }

    /**
     * Finding (Low, defence in depth): a token for hospital B's admin that names Patil Hospital as its hospital is
     * accepted, and opens Patil's patients. The server never checks the token's hospital or role against the account.
     * Anyone who learns the signing key (or a server left on the shipped default) gets every hospital.
     */
    @Test
    void aTokenWhoseHospitalDoesNotMatchTheAccountIsRejected() throws Exception {
        UUID adminB = userId("admin@hospital-b.demo");
        UUID patil = hospitalId("PHC");
        UUID patilPatient = anyId("patients", patil);
        Cookie forged = mint(props.jwt().secret(), adminB, patil, "ADMIN");
        Answer a = call(get("/api/patients/" + patilPatient), forged, null);
        assertThat(a.status()).as("hospital B's admin with a token that says hid = Patil: %s",
                a.raw().length() > 100 ? a.raw().substring(0, 100) : a.raw()).isEqualTo(401);
    }

    /** Same for the role: a nurse's account with role=ADMIN in the token is an admin. */
    @Test
    void aTokenWhoseRoleDoesNotMatchTheAccountIsRejected() throws Exception {
        UUID nurse = userId("nurse@patilhospital.demo");
        Cookie forged = mint(props.jwt().secret(), nurse, hospitalId("PHC"), "ADMIN");
        assertThat(call(get("/api/staff"), forged, null).status()).as("nurse account, role ADMIN in the token").isEqualTo(401);
    }

    /** Finding (Low): the start-up check accepts the public default key; it only checks the length. */
    @Test
    void theServerDoesNotRunOnThePublicDefaultSigningKey() {
        assertThat(props.jwt().secret()).as("signing key in use").isNotEqualTo(SHIPPED_DEFAULT_SECRET);
    }
}
