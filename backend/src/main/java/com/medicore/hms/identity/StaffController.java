package com.medicore.hms.identity;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Hospital admins manage their own staff accounts. Doctors are added from the Doctors screen. */
@RestController
@RequestMapping("/api/staff")
@PreAuthorize("hasRole('ADMIN')")
public class StaffController {

    public record StaffView(UUID id, String fullName, String email, Role role, boolean active, Instant createdAt) {
        static StaffView of(UserAccount u) {
            return new StaffView(u.getId(), u.getFullName(), u.getEmail(), u.getRole(), u.isActive(), u.getCreatedAt());
        }
    }

    public record CreateStaffRequest(@NotBlank @Size(max = 200) String fullName,
                                     @NotBlank @Email @Size(max = 255) String email,
                                     @NotNull Role role,
                                     @NotBlank String password) {
    }

    public record StatusRequest(@jakarta.validation.constraints.NotNull Boolean active) {
    }

    public record ResetPasswordRequest(@NotBlank String newPassword) {
    }

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final LoginThrottle throttle;

    public StaffController(UserAccountRepository users, PasswordEncoder passwordEncoder, AuditService audit, LoginThrottle throttle) {
        this.throttle = throttle;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    @GetMapping
    public List<StaffView> list() {
        return users.findAllByHospitalIdOrderByFullNameAsc(CurrentUser.get().hospitalId()).stream()
                .map(StaffView::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public StaffView create(@Valid @RequestBody CreateStaffRequest request) {
        CurrentUser me = CurrentUser.get();
        if (request.role() == Role.DOCTOR) {
            throw new BadRequestException("Add doctors from the Doctors screen, so their department and fees are set too");
        }
        PasswordPolicy.check(request.password());
        if (users.existsByEmailIgnoreCase(request.email().trim())) {
            throw new ConflictException("This email cannot be used. Choose another one.");
        }
        UserAccount saved = users.save(new UserAccount(me.hospitalId(), request.email().trim(),
                passwordEncoder.encode(request.password()), request.fullName().trim(), request.role()));
        audit.record(me.hospitalId(), me.userId(), "STAFF_CREATED", "USER", saved.getId(),
                saved.getFullName() + " (" + saved.getRole() + ")");
        return StaffView.of(saved);
    }

    @PostMapping("/{id}/status")
    @Transactional
    public StaffView setStatus(@PathVariable UUID id, @Valid @RequestBody StatusRequest request) {
        CurrentUser me = CurrentUser.get();
        if (me.userId().equals(id) && !request.active()) {
            throw new BadRequestException("You cannot deactivate your own account");
        }
        UserAccount user = find(me, id);
        user.setActive(request.active());
        // Switching an account off or back on ends its sessions, so old cookies do not come back to life.
        user.endAllSessions();
        audit.record(me.hospitalId(), me.userId(), request.active() ? "STAFF_ACTIVATED" : "STAFF_DEACTIVATED",
                "USER", user.getId(), user.getFullName());
        return StaffView.of(user);
    }

    @PostMapping("/{id}/password")
    @Transactional
    public StaffView resetPassword(@PathVariable UUID id, @Valid @RequestBody ResetPasswordRequest request) {
        CurrentUser me = CurrentUser.get();
        UserAccount user = find(me, id);
        PasswordPolicy.check(request.newPassword());
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        // The admin knows this password, so it only lets the person in to choose their own; their sessions end.
        user.setMustChangePassword(!me.userId().equals(user.getId()));
        user.endAllSessions();
        throttle.clear(user.getEmail());
        audit.record(me.hospitalId(), me.userId(), "PASSWORD_RESET", "USER", user.getId(), user.getFullName());
        return StaffView.of(user);
    }

    private UserAccount find(CurrentUser me, UUID id) {
        return users.findByIdAndHospitalId(id, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Staff member not found"));
    }
}
