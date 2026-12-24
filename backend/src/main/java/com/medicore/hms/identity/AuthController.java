package com.medicore.hms.identity;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {
    }

    public record MeResponse(UUID userId, String fullName, String email, Role role,
                             UUID hospitalId, String hospitalCode, String hospitalName, boolean mustChangePassword) {
    }

    private final UserAccountRepository users;
    private final HospitalRepository hospitals;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final AuditService audit;
    private final SecurityProperties props;
    private final LoginThrottle throttle;
    private final org.springframework.security.oauth2.jwt.JwtDecoder decoder;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    /** Checked when the email is unknown, so a wrong email takes as long as a wrong password. */
    private final String dummyHash;

    public AuthController(UserAccountRepository users, HospitalRepository hospitals, PasswordEncoder passwordEncoder,
                          TokenService tokens, AuditService audit, SecurityProperties props, LoginThrottle throttle,
                          org.springframework.security.oauth2.jwt.JwtDecoder decoder,
                          org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.throttle = throttle;
        this.decoder = decoder;
        this.jdbc = jdbc;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
        this.users = users;
        this.hospitals = hospitals;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.audit = audit;
        this.props = props;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request, jakarta.servlet.http.HttpServletRequest http) {
        String email = request.email().trim();
        if (throttle.blocked(email, http)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("message",
                    "Too many wrong passwords. Wait 15 minutes and try again, or ask the hospital admin to reset your password."));
        }
        if (PasswordPolicy.tooLong(request.password())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Email or password is incorrect"));
        }
        Optional<UserAccount> found = users.findByEmailIgnoreCase(email);
        // Always one password check, so the time taken does not show whether the email exists.
        boolean matches = passwordEncoder.matches(request.password(), found.map(UserAccount::getPasswordHash).orElse(dummyHash));
        if (found.isEmpty() || !found.get().isActive() || !matches) {
            long failures = throttle.failed(email, http);
            // One audit line for the first wrong password in a run and one when the account locks, so a stranger
            // guessing cannot push real events off the audit screen.
            found.ifPresent(u -> {
                if (failures == 1) {
                    audit.record(u.getHospitalId(), u.getId(), "LOGIN_FAILED", "USER", u.getId(), null);
                } else if (failures == throttle.perAccount()) {
                    audit.record(u.getHospitalId(), u.getId(), "LOGIN_LOCKED", "USER", u.getId(),
                            failures + " wrong passwords in a row; locked for 15 minutes");
                }
            });
            // Same answer for unknown email and wrong password, so accounts cannot be discovered.
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Email or password is incorrect"));
        }
        UserAccount user = found.get();
        throttle.clear(email);
        String token = tokens.issue(user);
        audit.record(user.getHospitalId(), user.getId(), "LOGIN_SUCCEEDED", "USER", user.getId(), null);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie(token, tokens.ttl()).toString())
                .body(toMe(user));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(jakarta.servlet.http.HttpServletRequest http) {
        // The token itself is ended on the server too, so a copy of the cookie stops working.
        jakarta.servlet.http.Cookie[] cookies = http.getCookies();
        if (cookies != null) {
            for (jakarta.servlet.http.Cookie c : cookies) {
                if (props.cookie().name().equals(c.getName()) && !c.getValue().isBlank()) {
                    try {
                        org.springframework.security.oauth2.jwt.Jwt jwt = decoder.decode(c.getValue());
                        if (jwt.getId() != null && jwt.getExpiresAt() != null) {
                            jdbc.update("DELETE FROM ended_sessions WHERE expires_at < now()");
                            jdbc.update("INSERT INTO ended_sessions (token_id, expires_at) VALUES (?, ?) ON CONFLICT DO NOTHING",
                                    UUID.fromString(jwt.getId()), java.sql.Timestamp.from(jwt.getExpiresAt()));
                        }
                    } catch (RuntimeException e) {
                        // An expired or broken cookie: nothing to end.
                    }
                }
            }
        }
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, sessionCookie("", Duration.ZERO).toString())
                .build();
    }

    @PostMapping("/password")
    @Transactional
    public ResponseEntity<Map<String, String>> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        CurrentUser current = CurrentUser.get();
        UserAccount user = users.findById(current.userId()).orElseThrow();
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Your current password is not correct");
        }
        PasswordPolicy.check(request.newPassword());
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Choose a password different from the current one");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        // Every other session (another PC, a copied cookie) ends; this one continues with a fresh cookie.
        user.endAllSessions();
        users.saveAndFlush(user);
        audit.record(user.getHospitalId(), user.getId(), "PASSWORD_CHANGED", "USER", user.getId(), null);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie(tokens.issue(user), tokens.ttl()).toString())
                .body(Map.of("message", "Password changed"));
    }

    @GetMapping("/me")
    public MeResponse me() {
        CurrentUser current = CurrentUser.get();
        UserAccount user = users.findById(current.userId()).orElseThrow();
        return toMe(user);
    }

    private MeResponse toMe(UserAccount user) {
        Hospital hospital = hospitals.findById(user.getHospitalId()).orElseThrow();
        return new MeResponse(user.getId(), user.getFullName(), user.getEmail(), user.getRole(),
                hospital.getId(), hospital.getCode(), hospital.getName(), user.isMustChangePassword());
    }

    private ResponseCookie sessionCookie(String value, Duration maxAge) {
        return ResponseCookie.from(props.cookie().name(), value)
                .httpOnly(true)
                .secure(props.cookie().secure())
                .sameSite("Strict")
                .path("/")
                .maxAge(maxAge)
                .build();
    }
}
