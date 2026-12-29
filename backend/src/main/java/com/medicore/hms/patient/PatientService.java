package com.medicore.hms.patient;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class PatientService {

    public record PatientRequest(
            @NotBlank @Size(max = 100) String firstName,
            @NotBlank @Size(max = 100) String lastName,
            @NotNull Gender gender,
            @NotNull LocalDate dateOfBirth,
            @NotBlank @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Enter a 10-digit mobile number") String phone,
            @Email @Size(max = 255) String email,
            @Size(max = 300) String address,
            @Size(max = 100) String city,
            @Size(max = 5) String bloodGroup,
            @Size(max = 200) String emergencyContactName,
            @Pattern(regexp = "^$|^[0-9]{10}$", message = "Enter a 10-digit number") String emergencyContactPhone,
            @Size(max = 1000) String allergies,
            @Size(max = 2000) String medicalHistory,
            /** "mr" or "en". Left out: Marathi for a new patient, unchanged on an edit. */
            @Pattern(regexp = "^(en|mr)?$", message = "Choose Marathi or English") String preferredLanguage,
            /** Left out: no for a new patient, unchanged on an edit. */
            Boolean whatsappConsent,
            /** ABHA number, 14 digits with or without dashes. Left out: unchanged on an edit; empty: removed. */
            @Size(max = 25) @Pattern(regexp = Abha.NUMBER_PATTERN, message = Abha.NUMBER_MESSAGE) String abhaNumber,
            /** ABHA address (name@abdm). Left out: unchanged on an edit; empty: removed. */
            @Size(max = 60) @Pattern(regexp = Abha.ADDRESS_PATTERN, message = Abha.ADDRESS_MESSAGE) String abhaAddress) {
    }

    public record PatientSummary(UUID id, String uhid, String fullName, Gender gender, LocalDate dateOfBirth,
                                 int age, String phone, String city, String abhaNumber) {
        public static PatientSummary of(Patient p) {
            return new PatientSummary(p.getId(), p.getUhid(), p.fullName(), p.getGender(), p.getDateOfBirth(),
                    p.ageOn(IndiaTime.today()), p.getPhone(), p.getCity(), Abha.formatted(p.getAbhaNumber()));
        }
    }

    public record PatientDetail(UUID id, String uhid, String firstName, String lastName, String fullName,
                                Gender gender, LocalDate dateOfBirth, int age, String phone, String email,
                                String address, String city, String bloodGroup, String emergencyContactName,
                                String emergencyContactPhone, String allergies, String medicalHistory,
                                Instant createdAt, String preferredLanguage, boolean whatsappConsent,
                                Instant whatsappConsentAt, String abhaNumber, String abhaAddress) {
        public static PatientDetail of(Patient p) {
            return new PatientDetail(p.getId(), p.getUhid(), p.getFirstName(), p.getLastName(), p.fullName(),
                    p.getGender(), p.getDateOfBirth(), p.ageOn(IndiaTime.today()), p.getPhone(), p.getEmail(),
                    p.getAddress(), p.getCity(), p.getBloodGroup(), p.getEmergencyContactName(),
                    p.getEmergencyContactPhone(), p.getAllergies(), p.getMedicalHistory(), p.getCreatedAt(),
                    p.getPreferredLanguage(), p.isWhatsappConsent(), p.getWhatsappConsentAt(),
                    Abha.formatted(p.getAbhaNumber()), p.getAbhaAddress());
        }
    }

    /** Either the new patient, or the likely duplicates found instead. */
    public record RegisterResult(PatientDetail patient, List<PatientSummary> duplicates) {
    }

    private final PatientRepository patients;
    private final HospitalRepository hospitals;
    private final CounterService counters;
    private final AuditService audit;

    public PatientService(PatientRepository patients, HospitalRepository hospitals, CounterService counters,
                          AuditService audit) {
        this.patients = patients;
        this.hospitals = hospitals;
        this.counters = counters;
        this.audit = audit;
    }

    @Transactional
    public RegisterResult register(PatientRequest request, boolean confirmDuplicate) {
        CurrentUser me = CurrentUser.get();
        checkDateOfBirth(request.dateOfBirth());
        String phone = request.phone().trim();
        // Two receptionists registering the same person at once: the second waits here,
        // then sees the first registration as a duplicate instead of creating a second UHID.
        counters.lock("patient-registration:" + me.hospitalId() + ":" + phone);

        if (!confirmDuplicate) {
            List<PatientSummary> duplicates = likelyDuplicates(me.hospitalId(), request);
            if (!duplicates.isEmpty()) {
                return new RegisterResult(null, duplicates);
            }
        }
        Hospital hospital = hospitals.findById(me.hospitalId()).orElseThrow();
        String uhid = hospital.getCode() + "-" + String.format("%06d", counters.next(me.hospitalId(), "UHID"));
        Patient patient = new Patient(me.hospitalId(), uhid, me.userId());
        apply(patient, request);
        patient.setPreferredLanguage(request.preferredLanguage() == null || request.preferredLanguage().isBlank()
                ? "mr" : request.preferredLanguage());
        if (Boolean.TRUE.equals(request.whatsappConsent())) {
            patient.setWhatsappConsent(true, me.userId(), Instant.now());
        }
        applyAbha(me, patient, request);
        Patient saved = patients.save(patient);
        audit.record(me.hospitalId(), me.userId(), confirmDuplicate ? "PATIENT_REGISTERED_DESPITE_DUPLICATE" : "PATIENT_REGISTERED",
                "PATIENT", saved.getId(), saved.getUhid());
        if (saved.isWhatsappConsent()) {
            audit.record(me.hospitalId(), me.userId(), "WHATSAPP_CONSENT_GIVEN", "PATIENT", saved.getId(),
                    saved.getUhid() + " at registration, number " + saved.getPhone());
        }
        if (saved.getAbhaNumber() != null) {
            audit.record(me.hospitalId(), me.userId(), "ABHA_NUMBER_RECORDED", "PATIENT", saved.getId(),
                    saved.getUhid() + " at registration, ending " + saved.getAbhaNumber().substring(10));
        }
        return new RegisterResult(PatientDetail.of(saved), List.of());
    }

    @Transactional
    public PatientDetail update(UUID id, PatientRequest request) {
        CurrentUser me = CurrentUser.get();
        checkDateOfBirth(request.dateOfBirth());
        Patient patient = find(me.hospitalId(), id);
        String oldPhone = patient.getPhone();
        apply(patient, request);
        applyAbha(me, patient, request);
        if (request.preferredLanguage() != null && !request.preferredLanguage().isBlank()) {
            patient.setPreferredLanguage(request.preferredLanguage());
        }
        boolean consent = request.whatsappConsent() == null ? patient.isWhatsappConsent() : request.whatsappConsent();
        if (consent && !oldPhone.equals(patient.getPhone()) && request.whatsappConsent() == null) {
            // A yes was given for the old number; a new number has to be asked again.
            consent = false;
        }
        if (consent != patient.isWhatsappConsent()) {
            patient.setWhatsappConsent(consent, me.userId(), Instant.now());
            audit.record(me.hospitalId(), me.userId(), consent ? "WHATSAPP_CONSENT_GIVEN" : "WHATSAPP_CONSENT_WITHDRAWN",
                    "PATIENT", patient.getId(), patient.getUhid() + ", number " + patient.getPhone());
        } else if (consent && !oldPhone.equals(patient.getPhone())) {
            patient.setWhatsappConsent(true, me.userId(), Instant.now());
            audit.record(me.hospitalId(), me.userId(), "WHATSAPP_CONSENT_GIVEN", "PATIENT", patient.getId(),
                    patient.getUhid() + " for the new number " + patient.getPhone());
        }
        patient.setUpdatedAt(Instant.now());
        audit.record(me.hospitalId(), me.userId(), "PATIENT_UPDATED", "PATIENT", patient.getId(), patient.getUhid());
        return PatientDetail.of(patient);
    }

    /** Opening a patient record is itself recorded in the audit log. */
    @Transactional
    public PatientDetail view(UUID id) {
        CurrentUser me = CurrentUser.get();
        Patient patient = find(me.hospitalId(), id);
        audit.record(me.hospitalId(), me.userId(), "PATIENT_VIEWED", "PATIENT", patient.getId(), patient.getUhid());
        return PatientDetail.of(patient);
    }

    @Transactional(readOnly = true)
    public List<PatientSummary> search(String query) {
        UUID hospitalId = CurrentUser.get().hospitalId();
        PageRequest page = PageRequest.of(0, 50);
        String q = query == null ? "" : query.trim();
        String abhaNumber = Abha.searchNumber(q);
        if (abhaNumber != null) {
            return patients.findAllByHospitalIdAndAbhaNumber(hospitalId, abhaNumber).stream().map(PatientSummary::of).toList();
        }
        if (q.contains("@")) {
            List<Patient> byAddress = patients.findAllByHospitalIdAndAbhaAddress(hospitalId, q.toLowerCase());
            if (!byAddress.isEmpty()) return byAddress.stream().map(PatientSummary::of).toList();
        }
        List<Patient> found = q.isEmpty()
                ? patients.findAllByHospitalIdOrderByCreatedAtDesc(hospitalId, PageRequest.of(0, 20))
                : patients.search(hospitalId, q.toUpperCase(), com.medicore.hms.common.Like.contains(q),
                        com.medicore.hms.common.Like.contains(q.toLowerCase()), page);
        return found.stream().map(PatientSummary::of).toList();
    }

    public Patient find(UUID hospitalId, UUID id) {
        return patients.findByIdAndHospitalId(id, hospitalId)
                .orElseThrow(() -> new NotFoundException("Patient not found"));
    }

    /** A likely duplicate matches on at least two of: mobile number, full name, date of birth. */
    private List<PatientSummary> likelyDuplicates(UUID hospitalId, PatientRequest r) {
        String first = r.firstName().trim().toLowerCase();
        String last = r.lastName().trim().toLowerCase();
        return patients.findDuplicateCandidates(hospitalId, r.phone().trim(), first, last).stream()
                .filter(p -> {
                    int matches = 0;
                    if (p.getPhone().equals(r.phone().trim())) matches++;
                    if (p.getFirstName().equalsIgnoreCase(first) && p.getLastName().equalsIgnoreCase(last)) matches++;
                    if (Objects.equals(p.getDateOfBirth(), r.dateOfBirth())) matches++;
                    return matches >= 2;
                })
                .map(PatientSummary::of)
                .toList();
    }

    private void checkDateOfBirth(LocalDate dob) {
        LocalDate today = IndiaTime.today();
        if (dob.isAfter(today)) {
            throw new BadRequestException("Date of birth cannot be in the future");
        }
        if (dob.isBefore(today.minusYears(130))) {
            throw new BadRequestException("Date of birth looks wrong; please check the year");
        }
    }

    private static void apply(Patient p, PatientRequest r) {
        p.setFirstName(r.firstName().trim());
        p.setLastName(r.lastName().trim());
        p.setGender(r.gender());
        p.setDateOfBirth(r.dateOfBirth());
        p.setPhone(r.phone().trim());
        p.setEmail(clean(r.email()));
        p.setAddress(clean(r.address()));
        p.setCity(clean(r.city()));
        p.setBloodGroup(clean(r.bloodGroup()));
        p.setEmergencyContactName(clean(r.emergencyContactName()));
        p.setEmergencyContactPhone(clean(r.emergencyContactPhone()));
        p.setAllergies(clean(r.allergies()));
        p.setMedicalHistory(clean(r.medicalHistory()));
    }

    /**
     * Sets the ABHA number and address from the request: left out keeps what is there, empty removes it. The same
     * number or address cannot be on two patients of the hospital. Changes are audited with the number masked.
     */
    private void applyAbha(CurrentUser me, Patient patient, PatientRequest r) {
        UUID h = me.hospitalId();
        if (r.abhaNumber() != null) {
            String number = Abha.number(r.abhaNumber());
            if (number != null && !number.equals(patient.getAbhaNumber())) {
                counters.lock("abha-number:" + h + ":" + number);
                patients.findAllByHospitalIdAndAbhaNumber(h, number).stream()
                        .filter(other -> !other.getId().equals(patient.getId())).findFirst()
                        .ifPresent(other -> {
                            throw new ConflictException("This ABHA number is already on " + other.fullName() + " ("
                                    + other.getUhid() + "). Check the card, or open that patient's record.");
                        });
            }
            if (!java.util.Objects.equals(number, patient.getAbhaNumber())) {
                if (patient.getId() != null) {
                    audit.record(h, me.userId(), number == null ? "ABHA_NUMBER_REMOVED" : "ABHA_NUMBER_RECORDED", "PATIENT",
                            patient.getId(), patient.getUhid() + (number == null ? "" : ", ending " + number.substring(10)));
                }
                patient.setAbhaNumber(number);
            }
        }
        if (r.abhaAddress() != null) {
            String address = Abha.address(r.abhaAddress());
            if (address != null && !address.equals(patient.getAbhaAddress())) {
                counters.lock("abha-address:" + h + ":" + address);
                patients.findAllByHospitalIdAndAbhaAddress(h, address).stream()
                        .filter(other -> !other.getId().equals(patient.getId())).findFirst()
                        .ifPresent(other -> {
                            throw new ConflictException("This ABHA address is already on " + other.fullName() + " ("
                                    + other.getUhid() + ").");
                        });
            }
            if (!java.util.Objects.equals(address, patient.getAbhaAddress())) {
                if (patient.getId() != null) {
                    audit.record(h, me.userId(), address == null ? "ABHA_ADDRESS_REMOVED" : "ABHA_ADDRESS_RECORDED", "PATIENT",
                            patient.getId(), patient.getUhid());
                }
                patient.setAbhaAddress(address);
            }
        }
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
