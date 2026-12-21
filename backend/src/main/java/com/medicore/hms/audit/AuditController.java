package com.medicore.hms.audit;

import com.medicore.hms.identity.CurrentUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    public record AuditEventView(UUID id, UUID userId, String action, String entityType, UUID entityId,
                                 String detail, Instant createdAt) {
    }

    private final AuditEventRepository repository;

    public AuditController(AuditEventRepository repository) {
        this.repository = repository;
    }

    /** The latest 100 events for the signed-in admin's own hospital. */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<AuditEventView> latest() {
        UUID hospitalId = CurrentUser.get().hospitalId();
        return repository.findTop100ByHospitalIdOrderByCreatedAtDesc(hospitalId).stream()
                .map(e -> new AuditEventView(e.getId(), e.getUserId(), e.getAction(), e.getEntityType(),
                        e.getEntityId(), e.getDetail(), e.getCreatedAt()))
                .toList();
    }
}
