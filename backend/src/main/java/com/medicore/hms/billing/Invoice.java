package com.medicore.hms.billing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/** The OPD bill for one visit. Totals are always recalculated here, never trusted from the browser. */
@Entity
@Table(name = "invoices")
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "invoice_number", nullable = false, updatable = false, length = 30)
    private String invoiceNumber;

    /** The OPD visit; empty for a walk-in or referred imaging study billed on its own. */
    @Column(name = "appointment_id", updatable = false)
    private UUID appointmentId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;

    @Column(name = "discount_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_status", nullable = false, length = 10)
    private DiscountStatus discountStatus = DiscountStatus.NONE;

    @Column(name = "discount_reason", length = 300)
    private String discountReason;

    @Column(name = "discount_requested_by")
    private UUID discountRequestedBy;

    @Column(name = "discount_decided_by")
    private UUID discountDecidedBy;

    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(name = "paid_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InvoiceStatus status = InvoiceStatus.UNPAID;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Invoice() {
    }

    public Invoice(UUID hospitalId, String invoiceNumber, UUID appointmentId, UUID patientId, UUID createdBy) {
        this.hospitalId = hospitalId;
        this.invoiceNumber = invoiceNumber;
        this.appointmentId = appointmentId;
        this.patientId = patientId;
        this.createdBy = createdBy;
    }

    /** Sets the line total and works out the payable total and status. */
    public void recalculate(BigDecimal newSubtotal) {
        this.subtotal = money(newSubtotal);
        BigDecimal applied = discountStatus == DiscountStatus.APPROVED ? discountAmount : BigDecimal.ZERO;
        this.totalAmount = money(subtotal.subtract(applied).max(BigDecimal.ZERO));
        updateStatus();
    }

    public void addPayment(BigDecimal amount) {
        this.paidAmount = money(paidAmount.add(amount));
        updateStatus();
    }

    public BigDecimal balance() {
        return money(totalAmount.subtract(paidAmount));
    }

    public void setDiscount(BigDecimal amount, DiscountStatus status, String reason, UUID requestedBy, UUID decidedBy) {
        this.discountAmount = money(amount);
        this.discountStatus = status;
        this.discountReason = reason;
        this.discountRequestedBy = requestedBy;
        this.discountDecidedBy = decidedBy;
    }

    public void decideDiscount(boolean approved, UUID decidedBy) {
        this.discountStatus = approved ? DiscountStatus.APPROVED : DiscountStatus.REJECTED;
        this.discountDecidedBy = decidedBy;
        if (!approved) {
            this.discountAmount = BigDecimal.ZERO.setScale(2);
        }
    }

    /** Any change to the lines cancels an earlier discount, so it is never applied to a different bill. */
    public void clearDiscount() {
        setDiscount(BigDecimal.ZERO, DiscountStatus.NONE, null, null, null);
    }

    private void updateStatus() {
        if (paidAmount.signum() == 0) {
            status = InvoiceStatus.UNPAID;
        } else if (paidAmount.compareTo(totalAmount) >= 0) {
            status = InvoiceStatus.PAID;
        } else {
            status = InvoiceStatus.PARTIALLY_PAID;
        }
    }

    /** For back-dated demo history only. */
    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getPatientId() { return patientId; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getDiscountAmount() { return discountAmount; }
    public DiscountStatus getDiscountStatus() { return discountStatus; }
    public String getDiscountReason() { return discountReason; }
    public UUID getDiscountRequestedBy() { return discountRequestedBy; }
    public UUID getDiscountDecidedBy() { return discountDecidedBy; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public BigDecimal getPaidAmount() { return paidAmount; }
    public InvoiceStatus getStatus() { return status; }
    public long getVersion() { return version; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
