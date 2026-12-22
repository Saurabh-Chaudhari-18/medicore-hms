package com.medicore.hms.clinical;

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
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One OPD encounter: vitals, notes, diagnosis and plan, written by the treating doctor. */
@Entity
@Table(name = "consultations")
public class Consultation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private UUID doctorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ConsultationStatus status = ConsultationStatus.DRAFT;

    @Column(length = 2000)
    private String symptoms;

    @Column(name = "temperature_c", precision = 4, scale = 1)
    private BigDecimal temperatureC;

    private Integer pulse;

    @Column(name = "bp_systolic")
    private Integer bpSystolic;

    @Column(name = "bp_diastolic")
    private Integer bpDiastolic;

    @Column(name = "respiratory_rate")
    private Integer respiratoryRate;

    private Integer spo2;

    @Column(name = "weight_kg", precision = 5, scale = 1)
    private BigDecimal weightKg;

    @Column(name = "height_cm", precision = 5, scale = 1)
    private BigDecimal heightCm;

    @Column(name = "clinical_notes", length = 4000)
    private String clinicalNotes;

    @Column(length = 1000)
    private String diagnosis;

    @Column(name = "treatment_plan", length = 2000)
    private String treatmentPlan;

    @Column(name = "follow_up_date")
    private LocalDate followUpDate;

    /** Tests ordered, one per line. Recorded only in the MVP; the lab workflow comes later. */
    @Column(name = "lab_tests", length = 1000)
    private String labTests;

    @Column(name = "amendment_count", nullable = false)
    private int amendmentCount;

    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Consultation() {
    }

    public Consultation(UUID hospitalId, UUID appointmentId, UUID patientId, UUID doctorId) {
        this.hospitalId = hospitalId;
        this.appointmentId = appointmentId;
        this.patientId = patientId;
        this.doctorId = doctorId;
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getPatientId() { return patientId; }
    public UUID getDoctorId() { return doctorId; }
    public ConsultationStatus getStatus() { return status; }
    public String getSymptoms() { return symptoms; }
    public BigDecimal getTemperatureC() { return temperatureC; }
    public Integer getPulse() { return pulse; }
    public Integer getBpSystolic() { return bpSystolic; }
    public Integer getBpDiastolic() { return bpDiastolic; }
    public Integer getRespiratoryRate() { return respiratoryRate; }
    public Integer getSpo2() { return spo2; }
    public BigDecimal getWeightKg() { return weightKg; }
    public BigDecimal getHeightCm() { return heightCm; }
    public String getClinicalNotes() { return clinicalNotes; }
    public String getDiagnosis() { return diagnosis; }
    public String getTreatmentPlan() { return treatmentPlan; }
    public LocalDate getFollowUpDate() { return followUpDate; }
    public String getLabTests() { return labTests; }
    public int getAmendmentCount() { return amendmentCount; }
    public Instant getFinalizedAt() { return finalizedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setStatus(ConsultationStatus status) { this.status = status; }
    public void setSymptoms(String symptoms) { this.symptoms = symptoms; }
    public void setTemperatureC(BigDecimal temperatureC) { this.temperatureC = temperatureC; }
    public void setPulse(Integer pulse) { this.pulse = pulse; }
    public void setBpSystolic(Integer bpSystolic) { this.bpSystolic = bpSystolic; }
    public void setBpDiastolic(Integer bpDiastolic) { this.bpDiastolic = bpDiastolic; }
    public void setRespiratoryRate(Integer respiratoryRate) { this.respiratoryRate = respiratoryRate; }
    public void setSpo2(Integer spo2) { this.spo2 = spo2; }
    public void setWeightKg(BigDecimal weightKg) { this.weightKg = weightKg; }
    public void setHeightCm(BigDecimal heightCm) { this.heightCm = heightCm; }
    public void setClinicalNotes(String clinicalNotes) { this.clinicalNotes = clinicalNotes; }
    public void setDiagnosis(String diagnosis) { this.diagnosis = diagnosis; }
    public void setTreatmentPlan(String treatmentPlan) { this.treatmentPlan = treatmentPlan; }
    public void setFollowUpDate(LocalDate followUpDate) { this.followUpDate = followUpDate; }
    public void setLabTests(String labTests) { this.labTests = labTests; }
    public void setAmendmentCount(int amendmentCount) { this.amendmentCount = amendmentCount; }
    public void setFinalizedAt(Instant finalizedAt) { this.finalizedAt = finalizedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    /** For back-dated demo history only. */
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
