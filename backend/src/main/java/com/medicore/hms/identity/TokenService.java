package com.medicore.hms.identity;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/** Issues short-lived signed session tokens carrying the user, hospital and role. */
@Service
public class TokenService {

    public static final String CLAIM_HOSPITAL = "hid";
    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_NAME = "name";
    /** The account's session version when the token was issued; see UserAccount.endAllSessions. */
    public static final String CLAIM_SESSION_VERSION = "sv";

    private final JwtEncoder encoder;
    private final Duration ttl;

    public TokenService(JwtEncoder encoder, SecurityProperties props) {
        this.encoder = encoder;
        this.ttl = Duration.ofHours(props.jwt().ttlHours());
    }

    public Duration ttl() {
        return ttl;
    }

    public String issue(UserAccount user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("medicore-hms")
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .claim(CLAIM_HOSPITAL, user.getHospitalId().toString())
                .claim(CLAIM_ROLE, user.getRole().name())
                .claim(CLAIM_NAME, user.getFullName())
                .claim(CLAIM_SESSION_VERSION, user.getSessionVersion())
                .id(java.util.UUID.randomUUID().toString())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
