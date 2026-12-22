package com.medicore.hms.billing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A received payment with its own numbered receipt. Never edited or deleted. */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "receipt_number", nullable = false, updatable = false, length = 30)
    private String receiptNumber;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private PaymentMode mode;

    @Column(updatable = false, length = 100)
    private String reference;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "received_by", nullable = false, updatable = false)
    private UUID receivedBy;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt = Instant.now();

    protected Payment() {
    }

    public Payment(UUID hospitalId, UUID invoiceId, String receiptNumber, BigDecimal amount, PaymentMode mode,
                   String reference, String idempotencyKey, UUID receivedBy) {
        this.hospitalId = hospitalId;
        this.invoiceId = invoiceId;
        this.receiptNumber = receiptNumber;
        this.amount = Invoice.money(amount);
        this.mode = mode;
        this.reference = reference;
        this.idempotencyKey = idempotencyKey;
        this.receivedBy = receivedBy;
    }

    /** For back-dated demo history only. */
    public void setReceivedAt(Instant receivedAt) { this.receivedAt = receivedAt; }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public UUID getInvoiceId() { return invoiceId; }
    public String getReceiptNumber() { return receiptNumber; }
    public BigDecimal getAmount() { return amount; }
    public PaymentMode getMode() { return mode; }
    public String getReference() { return reference; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getReceivedBy() { return receivedBy; }
    public Instant getReceivedAt() { return receivedAt; }
}
