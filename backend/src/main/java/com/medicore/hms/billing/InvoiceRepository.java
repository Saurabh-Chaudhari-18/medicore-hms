package com.medicore.hms.billing;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    Optional<Invoice> findByIdAndHospitalId(UUID id, UUID hospitalId);

    /** Loads the invoice and locks it until the transaction ends, so two payments cannot overlap. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invoice i where i.id = :id and i.hospitalId = :hospitalId")
    Optional<Invoice> lockByIdAndHospitalId(@Param("id") UUID id, @Param("hospitalId") UUID hospitalId);

    Optional<Invoice> findByAppointmentIdAndHospitalId(UUID appointmentId, UUID hospitalId);

    List<Invoice> findAllByHospitalIdAndAppointmentIdIn(UUID hospitalId, Collection<UUID> appointmentIds);

    List<Invoice> findAllByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtDesc(
            UUID hospitalId, Instant from, Instant to);

    List<Invoice> findAllByHospitalIdAndDiscountStatusOrderByCreatedAtAsc(UUID hospitalId, DiscountStatus status);

    long countByHospitalIdAndDiscountStatus(UUID hospitalId, DiscountStatus status);

    long countByHospitalIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(UUID hospitalId, Instant from, Instant to);

    /** Total still owed across all unpaid and part-paid invoices (null when there are none). */
    @Query("select sum(i.totalAmount - i.paidAmount) from Invoice i where i.hospitalId = :hospitalId and i.status <> :paid")
    BigDecimal sumOutstanding(@Param("hospitalId") UUID hospitalId, @Param("paid") InvoiceStatus paid);
}
