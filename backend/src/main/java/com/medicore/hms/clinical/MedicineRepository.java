package com.medicore.hms.clinical;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MedicineRepository extends JpaRepository<Medicine, UUID> {

    List<Medicine> findTop20ByHospitalIdAndActiveTrueAndNameContainingIgnoreCaseOrderByNameAsc(UUID hospitalId, String name);

    boolean existsByHospitalId(UUID hospitalId);
}
