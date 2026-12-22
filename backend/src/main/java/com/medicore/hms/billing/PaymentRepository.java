package com.medicore.hms.billing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByHospitalIdAndIdempotencyKey(UUID hospitalId, String idempotencyKey);

    List<Payment> findAllByInvoiceIdOrderByReceivedAtAsc(UUID invoiceId);

    List<Payment> findAllByHospitalIdAndReceivedAtGreaterThanEqualAndReceivedAtLessThan(
            UUID hospitalId, Instant from, Instant to);
}
