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
                             UUID hospitalId, String hospitalCode, String hospitalName) {
    }

    private final UserAccountRepository users;
    private final HospitalRepository hospitals;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final AuditService audit;
    private final SecurityProperties props;

    public AuthController(UserAccountRepository users, HospitalRepository hospitals, PasswordEncoder passwordEncoder,
                          TokenService tokens, AuditService audit, SecurityProperties props) {
        this.users = users;
        this.hospitals = hospitals;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.audit = audit;
        this.props = props;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        Optional<UserAccount> found = users.findByEmailIgnoreCase(request.email().trim());
        if (found.isEmpty() || !found.get().isActive()
                || !passwordEncoder.matches(request.password(), found.get().getPasswordHash())) {
            found.ifPresent(u -> audit.record(u.getHospitalId(), u.getId(), "LOGIN_FAILED", "USER", u.getId(), null));
            // Same answer for unknown email and wrong password, so accounts cannot be discovered.
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Email or password is incorrect"));
        }
        UserAccount user = found.get();
        String token = tokens.issue(user);
        audit.record(user.getHospitalId(), user.getId(), "LOGIN_SUCCEEDED", "USER", user.getId(), null);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie(token, tokens.ttl()).toString())
                .body(toMe(user));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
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
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        audit.record(user.getHospitalId(), user.getId(), "PASSWORD_CHANGED", "USER", user.getId(), null);
        return ResponseEntity.ok(Map.of("message", "Password changed"));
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
                hospital.getId(), hospital.getCode(), hospital.getName());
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
