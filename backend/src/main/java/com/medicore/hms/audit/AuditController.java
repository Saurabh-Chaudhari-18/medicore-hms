package com.medicore.hms.audit;

import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.UserAccount;
import com.medicore.hms.identity.UserAccountRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    public record AuditEventView(UUID id, UUID userId, String userName, String action, String entityType,
                                 UUID entityId, String detail, Instant createdAt) {
    }

    private final AuditEventRepository repository;
    private final UserAccountRepository users;

    public AuditController(AuditEventRepository repository, UserAccountRepository users) {
        this.repository = repository;
        this.users = users;
    }

    /**
     * 100 events for the signed-in admin's own hospital, newest first: the latest, or those before a time
     * (to page back), optionally of one kind (for example PATIENT_VIEWED).
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<AuditEventView> latest(@org.springframework.web.bind.annotation.RequestParam(name = "before", required = false) Instant before,
                                       @org.springframework.web.bind.annotation.RequestParam(name = "action", required = false) String action) {
        UUID hospitalId = CurrentUser.get().hospitalId();
        Instant until = before == null ? Instant.now().plusSeconds(60) : before;
        String kind = action == null || action.isBlank() ? null : action.trim().toUpperCase();
        Map<UUID, String> names = users.findAllByHospitalIdOrderByFullNameAsc(hospitalId).stream()
                .collect(Collectors.toMap(UserAccount::getId, UserAccount::getFullName));
        List<AuditEvent> events = kind == null
                ? repository.findTop100ByHospitalIdAndCreatedAtBeforeOrderByCreatedAtDesc(hospitalId, until)
                : repository.findTop100ByHospitalIdAndActionAndCreatedAtBeforeOrderByCreatedAtDesc(hospitalId, kind, until);
        return events.stream()
                .map(e -> new AuditEventView(e.getId(), e.getUserId(),
                        e.getUserId() == null ? null : names.get(e.getUserId()), e.getAction(), e.getEntityType(),
                        e.getEntityId(), e.getDetail(), e.getCreatedAt()))
                .toList();
    }
}
