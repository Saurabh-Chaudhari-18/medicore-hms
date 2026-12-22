package com.medicore.hms.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    Optional<UserAccount> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByIdAndActiveTrue(UUID id);

    Optional<UserAccount> findByIdAndHospitalId(UUID id, UUID hospitalId);

    List<UserAccount> findAllByHospitalIdOrderByFullNameAsc(UUID hospitalId);
}
