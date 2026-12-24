package com.medicore.hms.identity;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Stateless security: the session is a signed token in an HttpOnly, SameSite=Strict cookie
 * (or an Authorization header for API tools). Every request is authenticated except login,
 * health, API docs and the public booking page. Role checks live on the endpoints; tenant checks live in the queries.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** Keys that are public (in the repository or the example files) and so must never sign sessions. */
    private static final java.util.Set<String> PUBLIC_SECRETS = java.util.Set.of(
            "local-dev-only-secret-change-me-0123456789abcdef",
            "local-docker-secret-change-me-0123456789abcdef",
            "change-me-to-at-least-32-random-characters");
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SecurityConfig.class);

    private final SecurityProperties props;
    private final JdbcTemplate jdbc;
    private final String secret;

    public SecurityConfig(SecurityProperties props, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.props = props;
        String configured = props.jwt().secret();
        if (configured == null || configured.isBlank()) {
            // No key set (local development): a fresh random one, so nobody can know it. Sessions end when the
            // server restarts. A server on the internet always sets JWT_SECRET.
            byte[] random = new byte[48];
            new java.security.SecureRandom().nextBytes(random);
            this.secret = java.util.Base64.getEncoder().encodeToString(random);
            log.warn("JWT_SECRET is not set; using a random signing key. Everyone is signed out when the server restarts.");
        } else if (PUBLIC_SECRETS.contains(configured)) {
            throw new IllegalStateException("JWT_SECRET is set to a value from the example files. Choose your own random key.");
        } else if (configured.length() < 32) {
            throw new IllegalStateException("app.jwt.secret (JWT_SECRET) must be at least 32 characters");
        } else {
            this.secret = configured;
        }
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // No CSRF tokens: the session cookie is SameSite=Strict, and SameOriginFilter refuses changes that the
                // browser marks as started by any other site (SameSite alone lets sibling subdomains through).
                .csrf(csrf -> csrf.disable())
                .addFilterBefore(new SameOriginFilter(), org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new PasswordChangeFilter(), org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout").permitAll()
                        // The hospital's public booking page (rate-limited, no patient data returned).
                        .requestMatchers("/api/public/**").permitAll()
                        .requestMatchers("/actuator/health", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // Spring's own error page, so a failed public request gets its real status, not 401.
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs
                        .bearerTokenResolver(bearerTokenResolver())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    @Bean
    BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver headerResolver = new DefaultBearerTokenResolver();
        String cookieName = props.cookie().name();
        return (HttpServletRequest request) -> {
            String uri = request.getRequestURI();
            // Login and logout must work even when the browser still holds an expired cookie.
            if (uri.equals("/api/auth/login") || uri.equals("/api/auth/logout") || uri.startsWith("/api/public/")) {
                return null;
            }
            String header = headerResolver.resolve(request);
            if (header != null) {
                return header;
            }
            Cookie[] cookies = request.getCookies();
            if (cookies != null) {
                for (Cookie c : cookies) {
                    if (cookieName.equals(c.getName()) && !c.getValue().isBlank()) {
                        return c.getValue();
                    }
                }
            }
            return null;
        };
    }

    /**
     * Turns a verified token into the signed-in user. The token is checked against the account on every request:
     * it must still be active, have the same hospital and role, and not be older than the last password change,
     * reset or switch-off; a signed-out token is refused too. So these take effect on the very next request.
     */
    private Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(token -> {
            List<GrantedAuthority> out = new java.util.ArrayList<>();
            out.add(new SimpleGrantedAuthority("ROLE_" + token.getClaimAsString(TokenService.CLAIM_ROLE)));
            if (Boolean.TRUE.equals(token.getClaims().get(MUST_CHANGE_MARK))) {
                out.add(new SimpleGrantedAuthority(PasswordChangeFilter.AUTHORITY));
            }
            return out;
        });
        return token -> {
            UUID userId;
            UUID tokenId;
            try {
                userId = UUID.fromString(token.getSubject());
                tokenId = token.getId() == null ? null : UUID.fromString(token.getId());
            } catch (RuntimeException e) {
                throw new BadCredentialsException("Invalid session");
            }
            Object version = token.getClaims().get(TokenService.CLAIM_SESSION_VERSION);
            if (tokenId == null || !(version instanceof Number)) {
                throw new BadCredentialsException("Invalid session");
            }
            List<java.util.Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT u.hospital_id, u.role, u.session_version, u.must_change_password,
                           EXISTS (SELECT 1 FROM ended_sessions e WHERE e.token_id = ?) AS ended
                    FROM user_accounts u WHERE u.id = ? AND u.active
                    """, tokenId, userId);
            if (rows.isEmpty()) {
                throw new DisabledException("Account is not active");
            }
            java.util.Map<String, Object> u = rows.get(0);
            if (Boolean.TRUE.equals(u.get("ended"))
                    || ((Number) u.get("session_version")).longValue() != ((Number) version).longValue()
                    || !u.get("hospital_id").toString().equals(token.getClaimAsString(TokenService.CLAIM_HOSPITAL))
                    || !String.valueOf(u.get("role")).equals(token.getClaimAsString(TokenService.CLAIM_ROLE))) {
                throw new BadCredentialsException("Session has ended");
            }
            Jwt checked = Boolean.TRUE.equals(u.get("must_change_password"))
                    ? Jwt.withTokenValue(token.getTokenValue()).headers(h -> h.putAll(token.getHeaders()))
                            .claims(c -> { c.putAll(token.getClaims()); c.put(MUST_CHANGE_MARK, true); }).build()
                    : token;
            return converter.convert(checked);
        };
    }

    /** Set on the checked token (never trusted from the client) when the account must change its password. */
    static final String MUST_CHANGE_MARK = "_mustChangePassword";

    private SecretKey signingKey() {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(signingKey()));
    }

    @Bean
    JwtDecoder jwtDecoder() {
        return NimbusJwtDecoder.withSecretKey(signingKey()).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
