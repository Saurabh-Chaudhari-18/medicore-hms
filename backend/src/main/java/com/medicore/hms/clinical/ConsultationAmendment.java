package com.medicore.hms.clinical;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A correction to a finalized consultation: who, when, why, and the full version it replaced. */
@Entity
@Table(name = "consultation_amendments")
public class ConsultationAmendment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "consultation_id", nullable = false, updatable = false)
    private UUID consultationId;

    @Column(name = "amended_by", nullable = false, updatable = false)
    private UUID amendedBy;

    @Column(name = "amended_by_name", nullable = false, updatable = false, length = 200)
    private String amendedByName;

    @Column(nullable = false, updatable = false, length = 500)
    private String reason;

    @Column(name = "previous_version", nullable = false, updatable = false, length = 20000)
    private String previousVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected ConsultationAmendment() {
    }

    public ConsultationAmendment(UUID hospitalId, UUID consultationId, UUID amendedBy, String amendedByName,
                                 String reason, String previousVersion) {
        this.hospitalId = hospitalId;
        this.consultationId = consultationId;
        this.amendedBy = amendedBy;
        this.amendedByName = amendedByName;
        this.reason = reason;
        this.previousVersion = previousVersion;
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public UUID getConsultationId() { return consultationId; }
    public UUID getAmendedBy() { return amendedBy; }
    public String getAmendedByName() { return amendedByName; }
    public String getReason() { return reason; }
    public String getPreviousVersion() { return previousVersion; }
    public Instant getCreatedAt() { return createdAt; }
}
