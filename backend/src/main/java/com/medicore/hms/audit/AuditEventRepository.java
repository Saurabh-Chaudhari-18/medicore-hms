package com.medicore.hms.audit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {

    List<AuditEvent> findTop100ByHospitalIdOrderByCreatedAtDesc(UUID hospitalId);

    List<AuditEvent> findTop100ByHospitalIdAndCreatedAtBeforeOrderByCreatedAtDesc(UUID hospitalId, java.time.Instant before);

    List<AuditEvent> findTop100ByHospitalIdAndActionAndCreatedAtBeforeOrderByCreatedAtDesc(UUID hospitalId, String action, java.time.Instant before);
}
