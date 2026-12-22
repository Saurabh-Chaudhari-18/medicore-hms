package com.medicore.hms.clinical;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ConsultationAmendmentRepository extends JpaRepository<ConsultationAmendment, UUID> {

    List<ConsultationAmendment> findAllByConsultationIdAndHospitalIdOrderByCreatedAtDesc(UUID consultationId, UUID hospitalId);
}
