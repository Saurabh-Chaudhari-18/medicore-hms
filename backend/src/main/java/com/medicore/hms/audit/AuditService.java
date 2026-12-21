package com.medicore.hms.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AuditService {

    private final AuditEventRepository repository;

    public AuditService(AuditEventRepository repository) {
        this.repository = repository;
    }

    /** Joins the caller's transaction, so the audit row is saved only if the action itself succeeds. */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(UUID hospitalId, UUID userId, String action, String entityType, UUID entityId, String detail) {
        repository.save(new AuditEvent(hospitalId, userId, action, entityType, entityId, detail));
    }
}
