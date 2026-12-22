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

@Entity
@Table(name = "invoice_lines")
public class InvoiceLine {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "line_type", nullable = false, updatable = false, length = 20)
    private LineType lineType;

    @Column(name = "service_item_id", updatable = false)
    private UUID serviceItemId;

    @Column(nullable = false, updatable = false, length = 200)
    private String description;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(name = "unit_price", nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected InvoiceLine() {
    }

    public InvoiceLine(UUID hospitalId, UUID invoiceId, LineType lineType, UUID serviceItemId, String description,
                       int quantity, BigDecimal unitPrice) {
        this.hospitalId = hospitalId;
        this.invoiceId = invoiceId;
        this.lineType = lineType;
        this.serviceItemId = serviceItemId;
        this.description = description;
        this.quantity = quantity;
        this.unitPrice = Invoice.money(unitPrice);
        this.amount = Invoice.money(unitPrice.multiply(BigDecimal.valueOf(quantity)));
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public UUID getInvoiceId() { return invoiceId; }
    public LineType getLineType() { return lineType; }
    public UUID getServiceItemId() { return serviceItemId; }
    public String getDescription() { return description; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getAmount() { return amount; }
    public Instant getCreatedAt() { return createdAt; }
}
