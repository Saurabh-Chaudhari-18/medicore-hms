package com.medicore.hms.facility;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A doctor's OPD profile. Each doctor signs in with their own staff account (userId). */
@Entity
@Table(name = "doctors")
public class Doctor {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;

    @Column(length = 200)
    private String qualification;

    @Column(name = "registration_number", length = 50)
    private String registrationNumber;

    @Column(name = "fee_new", nullable = false, precision = 10, scale = 2)
    private BigDecimal feeNew;

    @Column(name = "fee_follow_up", nullable = false, precision = 10, scale = 2)
    private BigDecimal feeFollowUp;

    @Column(name = "opd_days", length = 100)
    private String opdDays;

    @Column(name = "opd_timings", length = 100)
    private String opdTimings;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Doctor() {
    }

    public Doctor(UUID hospitalId, UUID userId) {
        this.hospitalId = hospitalId;
        this.userId = userId;
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public UUID getUserId() { return userId; }
    public UUID getDepartmentId() { return departmentId; }
    public String getFullName() { return fullName; }
    public String getQualification() { return qualification; }
    public String getRegistrationNumber() { return registrationNumber; }
    public BigDecimal getFeeNew() { return feeNew; }
    public BigDecimal getFeeFollowUp() { return feeFollowUp; }
    public String getOpdDays() { return opdDays; }
    public String getOpdTimings() { return opdTimings; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }

    public void setDepartmentId(UUID departmentId) { this.departmentId = departmentId; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public void setQualification(String qualification) { this.qualification = qualification; }
    public void setRegistrationNumber(String registrationNumber) { this.registrationNumber = registrationNumber; }
    public void setFeeNew(BigDecimal feeNew) { this.feeNew = feeNew; }
    public void setFeeFollowUp(BigDecimal feeFollowUp) { this.feeFollowUp = feeFollowUp; }
    public void setOpdDays(String opdDays) { this.opdDays = opdDays; }
    public void setOpdTimings(String opdTimings) { this.opdTimings = opdTimings; }
    public void setActive(boolean active) { this.active = active; }
}
