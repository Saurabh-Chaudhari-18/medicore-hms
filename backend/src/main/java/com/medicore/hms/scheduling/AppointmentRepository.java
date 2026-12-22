package com.medicore.hms.scheduling;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

    Optional<Appointment> findByIdAndHospitalId(UUID id, UUID hospitalId);

    List<Appointment> findAllByHospitalIdAndAppointmentDate(UUID hospitalId, LocalDate date);

    List<Appointment> findAllByHospitalIdAndAppointmentDateBetween(UUID hospitalId, LocalDate from, LocalDate to);

    List<Appointment> findAllByHospitalIdAndPatientIdOrderByAppointmentDateDescCreatedAtDesc(UUID hospitalId, UUID patientId);

    boolean existsByHospitalIdAndPatientIdAndDoctorIdAndAppointmentDateAndStatusIn(
            UUID hospitalId, UUID patientId, UUID doctorId, LocalDate date, Collection<AppointmentStatus> statuses);

    boolean existsByHospitalIdAndPatientIdAndDoctorIdAndStatusAndAppointmentDateBetween(
            UUID hospitalId, UUID patientId, UUID doctorId, AppointmentStatus status, LocalDate from, LocalDate to);
}
