package com.medicore.hms.patient;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PatientRepository extends JpaRepository<Patient, UUID> {

    Optional<Patient> findByIdAndHospitalId(UUID id, UUID hospitalId);

    List<Patient> findAllByHospitalIdAndIdIn(UUID hospitalId, Collection<UUID> ids);

    List<Patient> findAllByHospitalIdOrderByCreatedAtDesc(UUID hospitalId, Pageable page);

    boolean existsByHospitalId(UUID hospitalId);

    List<Patient> findAllByHospitalIdAndAbhaNumber(UUID hospitalId, String abhaNumber);

    List<Patient> findAllByHospitalIdAndAbhaAddress(UUID hospitalId, String abhaAddress);

    List<Patient> findAllByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(UUID hospitalId, Instant from, Instant to);

    long countByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(UUID hospitalId, Instant from, Instant to);

    /** Search by exact UHID, part of the phone number, or part of the full name. */
    @Query("""
            select p from Patient p
            where p.hospitalId = :hospitalId
              and (upper(p.uhid) = :uhid
                   or p.phone like :phone escape '\\'
                   or lower(concat(p.firstName, ' ', p.lastName)) like :name escape '\\')
            order by p.createdAt desc
            """)
    List<Patient> search(@Param("hospitalId") UUID hospitalId, @Param("uhid") String uhid,
                         @Param("phone") String phone, @Param("name") String name, Pageable page);

    /** Patients sharing the phone number or the full name; the caller decides which are likely duplicates. */
    @Query("""
            select p from Patient p
            where p.hospitalId = :hospitalId
              and (p.phone = :phone or (lower(p.firstName) = :firstName and lower(p.lastName) = :lastName))
            """)
    List<Patient> findDuplicateCandidates(@Param("hospitalId") UUID hospitalId, @Param("phone") String phone,
                                          @Param("firstName") String firstName, @Param("lastName") String lastName);
}
