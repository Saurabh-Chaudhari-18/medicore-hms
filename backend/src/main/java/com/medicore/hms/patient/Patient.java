package com.medicore.hms.patient;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.UUID;

@Entity
@Table(name = "patients")
public class Patient {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    /** Unique hospital ID shown on every document, such as PHC-000123. Never reused or changed. */
    @Column(nullable = false, updatable = false, length = 20)
    private String uhid;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Gender gender;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(nullable = false, length = 15)
    private String phone;

    @Column(length = 255)
    private String email;

    @Column(length = 300)
    private String address;

    @Column(length = 100)
    private String city;

    @Column(name = "blood_group", length = 5)
    private String bloodGroup;

    @Column(name = "emergency_contact_name", length = 200)
    private String emergencyContactName;

    @Column(name = "emergency_contact_phone", length = 15)
    private String emergencyContactPhone;

    @Column(length = 1000)
    private String allergies;

    @Column(name = "medical_history", length = 2000)
    private String medicalHistory;

    /** "mr" (Marathi) or "en" (English): the language of WhatsApp messages and patient printouts. */
    @Column(name = "preferred_language", nullable = false, length = 5)
    private String preferredLanguage = "mr";

    /** The patient agreed to receive messages from the hospital on WhatsApp at this number. */
    @Column(name = "whatsapp_consent", nullable = false)
    private boolean whatsappConsent;

    @Column(name = "whatsapp_consent_at")
    private Instant whatsappConsentAt;

    @Column(name = "whatsapp_consent_by")
    private UUID whatsappConsentBy;

    /** ABHA number, 14 digits without dashes. Typed from the patient's ABHA card; not verified with ABDM. */
    @Column(name = "abha_number", length = 14)
    private String abhaNumber;

    /** ABHA address such as name@abdm, in lower case. */
    @Column(name = "abha_address", length = 60)
    private String abhaAddress;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Patient() {
    }

    public Patient(UUID hospitalId, String uhid, UUID createdBy) {
        this.hospitalId = hospitalId;
        this.uhid = uhid;
        this.createdBy = createdBy;
    }

    public String fullName() {
        return firstName + " " + lastName;
    }

    public int ageOn(LocalDate date) {
        return Math.max(0, Period.between(dateOfBirth, date).getYears());
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public String getUhid() { return uhid; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public Gender getGender() { return gender; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }
    public String getAddress() { return address; }
    public String getCity() { return city; }
    public String getBloodGroup() { return bloodGroup; }
    public String getEmergencyContactName() { return emergencyContactName; }
    public String getEmergencyContactPhone() { return emergencyContactPhone; }
    public String getAllergies() { return allergies; }
    public String getMedicalHistory() { return medicalHistory; }
    public String getPreferredLanguage() { return preferredLanguage; }
    public boolean isWhatsappConsent() { return whatsappConsent; }
    public Instant getWhatsappConsentAt() { return whatsappConsentAt; }
    public UUID getWhatsappConsentBy() { return whatsappConsentBy; }
    public String getAbhaNumber() { return abhaNumber; }
    public String getAbhaAddress() { return abhaAddress; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setFirstName(String firstName) { this.firstName = firstName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public void setGender(Gender gender) { this.gender = gender; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
    public void setPhone(String phone) { this.phone = phone; }
    public void setEmail(String email) { this.email = email; }
    public void setAddress(String address) { this.address = address; }
    public void setCity(String city) { this.city = city; }
    public void setBloodGroup(String bloodGroup) { this.bloodGroup = bloodGroup; }
    public void setEmergencyContactName(String emergencyContactName) { this.emergencyContactName = emergencyContactName; }
    public void setEmergencyContactPhone(String emergencyContactPhone) { this.emergencyContactPhone = emergencyContactPhone; }
    public void setAllergies(String allergies) { this.allergies = allergies; }
    public void setMedicalHistory(String medicalHistory) { this.medicalHistory = medicalHistory; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public void setPreferredLanguage(String preferredLanguage) { this.preferredLanguage = preferredLanguage; }
    public void setAbhaNumber(String abhaNumber) { this.abhaNumber = abhaNumber; }
    public void setAbhaAddress(String abhaAddress) { this.abhaAddress = abhaAddress; }

    /** Records a yes or no to WhatsApp messages, with who recorded it and when. */
    public void setWhatsappConsent(boolean consent, UUID recordedBy, Instant at) {
        this.whatsappConsent = consent;
        this.whatsappConsentBy = recordedBy;
        this.whatsappConsentAt = at;
    }

    /** For back-dated demo history only. */
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
