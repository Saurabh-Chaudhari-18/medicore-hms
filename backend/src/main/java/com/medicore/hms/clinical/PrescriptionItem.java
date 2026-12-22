package com.medicore.hms.clinical;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** One medicine line on a prescription. The medicine name is copied so the record never changes later. */
@Entity
@Table(name = "prescription_items")
public class PrescriptionItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(name = "consultation_id", nullable = false, updatable = false)
    private UUID consultationId;

    @Column(name = "medicine_id")
    private UUID medicineId;

    @Column(name = "medicine_name", nullable = false, length = 200)
    private String medicineName;

    @Column(length = 50)
    private String dose;

    @Column(length = 50)
    private String frequency;

    @Column(length = 50)
    private String duration;

    @Column(length = 200)
    private String instructions;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected PrescriptionItem() {
    }

    public PrescriptionItem(UUID hospitalId, UUID consultationId, UUID medicineId, String medicineName, String dose,
                            String frequency, String duration, String instructions, int sortOrder) {
        this.hospitalId = hospitalId;
        this.consultationId = consultationId;
        this.medicineId = medicineId;
        this.medicineName = medicineName;
        this.dose = dose;
        this.frequency = frequency;
        this.duration = duration;
        this.instructions = instructions;
        this.sortOrder = sortOrder;
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public UUID getConsultationId() { return consultationId; }
    public UUID getMedicineId() { return medicineId; }
    public String getMedicineName() { return medicineName; }
    public String getDose() { return dose; }
    public String getFrequency() { return frequency; }
    public String getDuration() { return duration; }
    public String getInstructions() { return instructions; }
    public int getSortOrder() { return sortOrder; }
}
