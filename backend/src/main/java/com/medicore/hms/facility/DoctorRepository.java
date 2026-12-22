package com.medicore.hms.facility;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DoctorRepository extends JpaRepository<Doctor, UUID> {

    List<Doctor> findAllByHospitalIdOrderByFullNameAsc(UUID hospitalId);

    Optional<Doctor> findByIdAndHospitalId(UUID id, UUID hospitalId);

    Optional<Doctor> findByUserIdAndHospitalId(UUID userId, UUID hospitalId);

    boolean existsByHospitalId(UUID hospitalId);
}
