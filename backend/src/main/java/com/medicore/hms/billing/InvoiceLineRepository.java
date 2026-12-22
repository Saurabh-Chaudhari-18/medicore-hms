package com.medicore.hms.billing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvoiceLineRepository extends JpaRepository<InvoiceLine, UUID> {

    List<InvoiceLine> findAllByInvoiceIdOrderByCreatedAtAsc(UUID invoiceId);

    Optional<InvoiceLine> findByIdAndInvoiceId(UUID id, UUID invoiceId);
}
