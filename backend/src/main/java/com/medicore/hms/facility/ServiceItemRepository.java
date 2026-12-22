package com.medicore.hms.facility;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ServiceItemRepository extends JpaRepository<ServiceItem, UUID> {

    List<ServiceItem> findAllByHospitalIdOrderByNameAsc(UUID hospitalId);

    Optional<ServiceItem> findByIdAndHospitalId(UUID id, UUID hospitalId);

    boolean existsByHospitalIdAndNameIgnoreCase(UUID hospitalId, String name);

    boolean existsByHospitalId(UUID hospitalId);
}
