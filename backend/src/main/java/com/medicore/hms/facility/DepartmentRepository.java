package com.medicore.hms.facility;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every query takes the hospital ID: this is the tenant-scoping pattern for all hospital-owned data. */
public interface DepartmentRepository extends JpaRepository<Department, UUID> {

    List<Department> findAllByHospitalIdOrderByNameAsc(UUID hospitalId);

    Optional<Department> findByIdAndHospitalId(UUID id, UUID hospitalId);

    boolean existsByHospitalIdAndNameIgnoreCase(UUID hospitalId, String name);
}
