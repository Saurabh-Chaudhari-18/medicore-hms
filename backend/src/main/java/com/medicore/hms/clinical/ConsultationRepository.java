package com.medicore.hms.clinical;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsultationRepository extends JpaRepository<Consultation, UUID> {

    Optional<Consultation> findByIdAndHospitalId(UUID id, UUID hospitalId);

    Optional<Consultation> findByAppointmentIdAndHospitalId(UUID appointmentId, UUID hospitalId);

    List<Consultation> findAllByHospitalIdAndAppointmentIdIn(UUID hospitalId, Collection<UUID> appointmentIds);

    List<Consultation> findAllByHospitalIdAndPatientIdAndStatusOrderByCreatedAtDesc(
            UUID hospitalId, UUID patientId, ConsultationStatus status);

    List<Consultation> findAllByHospitalIdAndStatusAndFinalizedAtGreaterThanEqualAndFinalizedAtLessThan(
            UUID hospitalId, ConsultationStatus status, Instant from, Instant to);

    long countByHospitalIdAndStatusAndFinalizedAtGreaterThanEqualAndFinalizedAtLessThan(
            UUID hospitalId, ConsultationStatus status, Instant from, Instant to);
}
