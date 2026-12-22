package com.medicore.hms.clinical;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Starter medicine catalogue used when writing prescriptions. Stock and dispensing come with Pharmacy. */
@Entity
@Table(name = "medicines")
public class Medicine {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, length = 30)
    private String form;

    @Column(length = 50)
    private String strength;

    @Column(nullable = false)
    private boolean active = true;

    protected Medicine() {
    }

    public Medicine(UUID hospitalId, String name, String form, String strength) {
        this.hospitalId = hospitalId;
        this.name = name;
        this.form = form;
        this.strength = strength;
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public String getName() { return name; }
    public String getForm() { return form; }
    public String getStrength() { return strength; }
    public boolean isActive() { return active; }

    /** How the medicine appears on a prescription, such as "Paracetamol 500 mg Tablet". */
    public String displayName() {
        String formLabel = form.charAt(0) + form.substring(1).toLowerCase();
        return name + (strength == null || strength.isBlank() ? "" : " " + strength) + " " + formLabel;
    }
}
