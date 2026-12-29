package com.medicore.hms.clinical;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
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

    /** HSN code and GST rate for pharmacy bills; set from the pharmacy's tax rates screen. */
    @Column(name = "hsn_code", length = 8)
    private String hsnCode;

    @Column(name = "gst_rate", nullable = false, precision = 4, scale = 2)
    private BigDecimal gstRate = new BigDecimal("5.00");

    @Column(name = "gst_sample", nullable = false)
    private boolean gstSample;

    /** Drugs and Cosmetics Rules schedule (NONE, H, H1, X, NARCOTIC); set from the pharmacy's controlled drugs screen. */
    @Column(nullable = false, length = 10)
    private String schedule = "NONE";

    @Column(name = "schedule_confirmed", nullable = false)
    private boolean scheduleConfirmed;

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
    public String getHsnCode() { return hsnCode; }
    public BigDecimal getGstRate() { return gstRate; }
    public String getSchedule() { return schedule; }
    public boolean isScheduleConfirmed() { return scheduleConfirmed; }

    /** How the medicine appears on a prescription, such as "Paracetamol 500 mg Tablet". */
    public String displayName() {
        String formLabel = form.charAt(0) + form.substring(1).toLowerCase();
        return name + (strength == null || strength.isBlank() ? "" : " " + strength) + " " + formLabel;
    }
}
