package com.medicore.hms.scheduling;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "appointments")
public class Appointment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private UUID doctorId;

    @Column(name = "appointment_date", nullable = false)
    private LocalDate appointmentDate;

    @Column(name = "appointment_time")
    private LocalTime appointmentTime;

    @Column(name = "walk_in", nullable = false, updatable = false)
    private boolean walkIn;

    @Enumerated(EnumType.STRING)
    @Column(name = "visit_type", nullable = false, length = 10)
    private VisitType visitType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AppointmentStatus status;

    @Column(name = "token_number")
    private Integer tokenNumber;

    @Column(name = "checked_in_at")
    private Instant checkedInAt;

    @Column(name = "cancel_reason", length = 300)
    private String cancelReason;

    @Column(length = 300)
    private String notes;

    /** Stops two people changing the same appointment at once (for example, two doctors starting it). */
    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Appointment() {
    }

    public Appointment(UUID hospitalId, UUID patientId, UUID doctorId, boolean walkIn, UUID createdBy) {
        this.hospitalId = hospitalId;
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.walkIn = walkIn;
        this.createdBy = createdBy;
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public UUID getPatientId() { return patientId; }
    public UUID getDoctorId() { return doctorId; }
    public LocalDate getAppointmentDate() { return appointmentDate; }
    public LocalTime getAppointmentTime() { return appointmentTime; }
    public boolean isWalkIn() { return walkIn; }
    public VisitType getVisitType() { return visitType; }
    public AppointmentStatus getStatus() { return status; }
    public Integer getTokenNumber() { return tokenNumber; }
    public Instant getCheckedInAt() { return checkedInAt; }
    public String getCancelReason() { return cancelReason; }
    public String getNotes() { return notes; }
    public long getVersion() { return version; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }

    public void setAppointmentDate(LocalDate appointmentDate) { this.appointmentDate = appointmentDate; }
    public void setAppointmentTime(LocalTime appointmentTime) { this.appointmentTime = appointmentTime; }
    public void setVisitType(VisitType visitType) { this.visitType = visitType; }
    public void setStatus(AppointmentStatus status) { this.status = status; }
    public void setTokenNumber(Integer tokenNumber) { this.tokenNumber = tokenNumber; }
    public void setCheckedInAt(Instant checkedInAt) { this.checkedInAt = checkedInAt; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }
    public void setNotes(String notes) { this.notes = notes; }

    /** For back-dated demo history only. */
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
