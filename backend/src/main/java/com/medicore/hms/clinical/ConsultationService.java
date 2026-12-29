package com.medicore.hms.clinical;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.audit.AuditService;
import com.medicore.hms.lab.LabService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.facility.Doctor;
import com.medicore.hms.facility.DoctorRepository;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.patient.Gender;
import com.medicore.hms.patient.Patient;
import com.medicore.hms.patient.PatientRepository;
import com.medicore.hms.scheduling.Appointment;
import com.medicore.hms.scheduling.AppointmentRepository;
import com.medicore.hms.scheduling.AppointmentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ConsultationService {

    public record PrescriptionItemRequest(UUID medicineId,
                                          @NotBlank @Size(max = 200) String medicineName,
                                          @Size(max = 50) String dose,
                                          @Size(max = 50) String frequency,
                                          @Size(max = 50) String duration,
                                          @Size(max = 200) String instructions) {
    }

    public record SaveConsultationRequest(
            @Size(max = 2000) String symptoms,
            @DecimalMin("30.0") @DecimalMax("45.0") BigDecimal temperatureC,
            @Min(20) @Max(250) Integer pulse,
            @Min(50) @Max(300) Integer bpSystolic,
            @Min(20) @Max(200) Integer bpDiastolic,
            @Min(5) @Max(80) Integer respiratoryRate,
            @Min(50) @Max(100) Integer spo2,
            @DecimalMin("0.5") @DecimalMax("400.0") BigDecimal weightKg,
            @DecimalMin("20.0") @DecimalMax("250.0") BigDecimal heightCm,
            @Size(max = 4000) String clinicalNotes,
            @Size(max = 1000) String diagnosis,
            @Size(max = 2000) String treatmentPlan,
            LocalDate followUpDate,
            @Size(max = 20) List<@Size(max = 100) String> labTests,
            @Size(max = 30) List<@Valid PrescriptionItemRequest> prescription,
            @Size(max = 500) String amendmentReason) {
    }

    public record PrescriptionItemView(UUID medicineId, String medicineName, String dose, String frequency,
                                       String duration, String instructions) {
        static PrescriptionItemView of(PrescriptionItem i) {
            return new PrescriptionItemView(i.getMedicineId(), i.getMedicineName(), i.getDose(), i.getFrequency(),
                    i.getDuration(), i.getInstructions());
        }
    }

    public record PatientInfo(UUID id, String uhid, String fullName, int age, Gender gender, String phone,
                              String bloodGroup, String allergies, String medicalHistory, String abhaNumber) {
    }

    public record DoctorInfo(UUID id, String fullName, String qualification, String registrationNumber,
                             String departmentName) {
    }

    public record ConsultationDetail(UUID id, UUID appointmentId, ConsultationStatus status, LocalDate visitDate,
                                     Integer tokenNumber, PatientInfo patient, DoctorInfo doctor,
                                     String symptoms, BigDecimal temperatureC, Integer pulse, Integer bpSystolic,
                                     Integer bpDiastolic, Integer respiratoryRate, Integer spo2, BigDecimal weightKg,
                                     BigDecimal heightCm, String clinicalNotes, String diagnosis, String treatmentPlan,
                                     LocalDate followUpDate, List<String> labTests,
                                     List<PrescriptionItemView> prescription, int amendmentCount,
                                     Instant finalizedAt, Instant updatedAt, boolean canEdit) {
    }

    /** The clinical content of a consultation, kept whole in every amendment. */
    public record ConsultationSnapshot(String symptoms, BigDecimal temperatureC, Integer pulse, Integer bpSystolic,
                                       Integer bpDiastolic, Integer respiratoryRate, Integer spo2,
                                       BigDecimal weightKg, BigDecimal heightCm, String clinicalNotes,
                                       String diagnosis, String treatmentPlan, LocalDate followUpDate,
                                       List<String> labTests, List<PrescriptionItemView> prescription) {
    }

    public record AmendmentView(UUID id, String amendedByName, String reason, Instant createdAt, JsonNode previous) {
    }

    public record ConsultationSummary(UUID id, LocalDate visitDate, String doctorName, String diagnosis,
                                      Instant finalizedAt) {
    }

    private final ConsultationRepository consultations;
    private final PrescriptionItemRepository items;
    private final ConsultationAmendmentRepository amendments;
    private final AppointmentRepository appointments;
    private final PatientRepository patients;
    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final AuditService audit;
    private final ObjectMapper json;
    private final LabService lab;
    private final com.medicore.hms.billing.BillingService billing;

    public ConsultationService(ConsultationRepository consultations, PrescriptionItemRepository items,
                               ConsultationAmendmentRepository amendments, AppointmentRepository appointments,
                               PatientRepository patients, DoctorRepository doctors, DepartmentRepository departments,
                               AuditService audit, ObjectMapper json, LabService lab,
                               com.medicore.hms.billing.BillingService billing) {
        this.consultations = consultations;
        this.items = items;
        this.amendments = amendments;
        this.appointments = appointments;
        this.patients = patients;
        this.doctors = doctors;
        this.departments = departments;
        this.audit = audit;
        this.json = json;
        this.lab = lab;
        this.billing = billing;
    }

    /**
     * Opens the consultation for an appointment: returns it if it exists, otherwise starts one.
     * Only the appointment's own doctor can start it, and only after the patient is checked in.
     */
    @Transactional
    public ConsultationDetail open(UUID appointmentId) {
        CurrentUser me = CurrentUser.get();
        Doctor doctor = currentDoctor(me);
        Appointment appointment = appointments.findByIdAndHospitalId(appointmentId, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Appointment not found"));
        var existing = consultations.findByAppointmentIdAndHospitalId(appointmentId, me.hospitalId());
        if (existing.isPresent()) {
            return detail(existing.get(), doctor);
        }
        if (!appointment.getDoctorId().equals(doctor.getId())) {
            throw new AccessDeniedException("This patient is in another doctor's queue");
        }
        switch (appointment.getStatus()) {
            case BOOKED -> throw new BadRequestException("Check the patient in at reception first");
            case CANCELLED -> throw new BadRequestException("This appointment was cancelled");
            default -> {
            }
        }
        Consultation c = consultations.save(new Consultation(me.hospitalId(), appointment.getId(),
                appointment.getPatientId(), doctor.getId()));
        appointment.setStatus(AppointmentStatus.IN_CONSULTATION);
        audit.record(me.hospitalId(), me.userId(), "CONSULTATION_STARTED", "CONSULTATION", c.getId(), null);
        return detail(c, doctor);
    }

    @Transactional(readOnly = true)
    public ConsultationDetail get(UUID id) {
        CurrentUser me = CurrentUser.get();
        return detail(find(me.hospitalId(), id), currentDoctor(me));
    }

    /**
     * Saves the doctor's work. A draft is simply updated. A finalized consultation is never overwritten:
     * the change needs a reason, and the previous version is kept as an amendment.
     */
    @Transactional
    public ConsultationDetail save(UUID id, SaveConsultationRequest request) {
        CurrentUser me = CurrentUser.get();
        Doctor doctor = currentDoctor(me);
        Consultation c = find(me.hospitalId(), id);
        requireTreatingDoctor(c, doctor);
        if (request.followUpDate() != null && !request.followUpDate().equals(c.getFollowUpDate())
                && request.followUpDate().isBefore(IndiaTime.today())) {
            throw new BadRequestException("The follow-up date cannot be in the past");
        }
        if (c.getStatus() == ConsultationStatus.FINALIZED) {
            String reason = request.amendmentReason() == null ? "" : request.amendmentReason().trim();
            if (reason.isEmpty()) {
                throw new BadRequestException("This consultation is finalized. Give a reason for the correction.");
            }
            if (request.diagnosis() == null || request.diagnosis().isBlank()) {
                throw new BadRequestException("A finalized consultation must keep a diagnosis");
            }
            amendments.save(new ConsultationAmendment(me.hospitalId(), c.getId(), me.userId(), me.fullName(),
                    reason, toJson(snapshot(c))));
            c.setAmendmentCount(c.getAmendmentCount() + 1);
            audit.record(me.hospitalId(), me.userId(), "CONSULTATION_AMENDED", "CONSULTATION", c.getId(), reason);
        }
        apply(c, request);
        c.setUpdatedAt(Instant.now());
        replacePrescription(c, request.prescription());
        return detail(c, doctor);
    }

    @Transactional
    public ConsultationDetail finalizeConsultation(UUID id) {
        CurrentUser me = CurrentUser.get();
        Doctor doctor = currentDoctor(me);
        Consultation c = find(me.hospitalId(), id);
        requireTreatingDoctor(c, doctor);
        if (c.getStatus() == ConsultationStatus.FINALIZED) {
            throw new BadRequestException("This consultation is already finalized");
        }
        if (c.getDiagnosis() == null || c.getDiagnosis().isBlank()) {
            throw new BadRequestException("Add a diagnosis and save before finalizing");
        }
        c.setStatus(ConsultationStatus.FINALIZED);
        c.setFinalizedAt(Instant.now());
        appointments.findByIdAndHospitalId(c.getAppointmentId(), me.hospitalId())
                .ifPresent(a -> a.setStatus(AppointmentStatus.COMPLETED));
        audit.record(me.hospitalId(), me.userId(), "CONSULTATION_FINALIZED", "CONSULTATION", c.getId(), c.getDiagnosis());
        // Tests written in the consultation go straight to the lab worklist.
        lab.orderFromConsultation(me.hospitalId(), c.getId(), c.getPatientId(), c.getDoctorId(), labTests(c), me.userId());
        // If the visit was billed already, the tests go on that bill too.
        billing.addOrderedLabTests(me.hospitalId(), me.userId(), c.getAppointmentId());
        return detail(c, doctor);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> amendments(UUID id) {
        CurrentUser me = CurrentUser.get();
        currentDoctor(me);
        Consultation c = find(me.hospitalId(), id);
        return amendments.findAllByConsultationIdAndHospitalIdOrderByCreatedAtDesc(c.getId(), me.hospitalId()).stream()
                .map(a -> new AmendmentView(a.getId(), a.getAmendedByName(), a.getReason(), a.getCreatedAt(),
                        readJson(a.getPreviousVersion())))
                .toList();
    }

    /** A patient's finalized consultations, newest first, for the doctor's history view. */
    @Transactional(readOnly = true)
    public List<ConsultationSummary> history(UUID patientId) {
        CurrentUser me = CurrentUser.get();
        currentDoctor(me);
        Map<UUID, Doctor> doctorById = doctors.findAllByHospitalIdOrderByFullNameAsc(me.hospitalId()).stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        List<Consultation> list = consultations.findAllByHospitalIdAndPatientIdAndStatusOrderByCreatedAtDesc(
                me.hospitalId(), patientId, ConsultationStatus.FINALIZED);
        Map<UUID, Appointment> appointmentById = appointments.findAllById(
                        list.stream().map(Consultation::getAppointmentId).toList()).stream()
                .collect(Collectors.toMap(Appointment::getId, Function.identity()));
        return list.stream().map(c -> {
            Doctor d = doctorById.get(c.getDoctorId());
            Appointment a = appointmentById.get(c.getAppointmentId());
            return new ConsultationSummary(c.getId(), a == null ? null : a.getAppointmentDate(),
                    d == null ? "" : d.getFullName(), c.getDiagnosis(), c.getFinalizedAt());
        }).toList();
    }

    private Doctor currentDoctor(CurrentUser me) {
        return doctors.findByUserIdAndHospitalId(me.userId(), me.hospitalId())
                .orElseThrow(() -> new AccessDeniedException("No doctor profile is linked to your account"));
    }

    private Consultation find(UUID hospitalId, UUID id) {
        return consultations.findByIdAndHospitalId(id, hospitalId)
                .orElseThrow(() -> new NotFoundException("Consultation not found"));
    }

    private static void requireTreatingDoctor(Consultation c, Doctor doctor) {
        if (!c.getDoctorId().equals(doctor.getId())) {
            throw new AccessDeniedException("Only the treating doctor can change this consultation");
        }
    }

    private static void apply(Consultation c, SaveConsultationRequest r) {
        c.setSymptoms(clean(r.symptoms()));
        c.setTemperatureC(r.temperatureC());
        c.setPulse(r.pulse());
        c.setBpSystolic(r.bpSystolic());
        c.setBpDiastolic(r.bpDiastolic());
        c.setRespiratoryRate(r.respiratoryRate());
        c.setSpo2(r.spo2());
        c.setWeightKg(r.weightKg());
        c.setHeightCm(r.heightCm());
        c.setClinicalNotes(clean(r.clinicalNotes()));
        c.setDiagnosis(clean(r.diagnosis()));
        c.setTreatmentPlan(clean(r.treatmentPlan()));
        c.setFollowUpDate(r.followUpDate());
        List<String> tests = r.labTests() == null ? List.of()
                : r.labTests().stream().filter(t -> t != null && !t.isBlank()).map(String::trim).toList();
        c.setLabTests(tests.isEmpty() ? null : String.join("\n", tests));
    }

    private void replacePrescription(Consultation c, List<PrescriptionItemRequest> requested) {
        items.deleteAll(items.findAllByConsultationIdOrderBySortOrderAsc(c.getId()));
        items.flush();
        if (requested == null) {
            return;
        }
        List<PrescriptionItem> toSave = new ArrayList<>();
        int order = 0;
        for (PrescriptionItemRequest r : requested) {
            toSave.add(new PrescriptionItem(c.getHospitalId(), c.getId(), r.medicineId(), r.medicineName().trim(),
                    clean(r.dose()), clean(r.frequency()), clean(r.duration()), clean(r.instructions()), order++));
        }
        items.saveAll(toSave);
    }

    private ConsultationSnapshot snapshot(Consultation c) {
        return new ConsultationSnapshot(c.getSymptoms(), c.getTemperatureC(), c.getPulse(), c.getBpSystolic(),
                c.getBpDiastolic(), c.getRespiratoryRate(), c.getSpo2(), c.getWeightKg(), c.getHeightCm(),
                c.getClinicalNotes(), c.getDiagnosis(), c.getTreatmentPlan(), c.getFollowUpDate(), labTests(c),
                items.findAllByConsultationIdOrderBySortOrderAsc(c.getId()).stream()
                        .map(PrescriptionItemView::of).toList());
    }

    private ConsultationDetail detail(Consultation c, Doctor viewer) {
        Patient p = patients.findByIdAndHospitalId(c.getPatientId(), c.getHospitalId()).orElseThrow();
        Doctor d = doctors.findByIdAndHospitalId(c.getDoctorId(), c.getHospitalId()).orElseThrow();
        Appointment a = appointments.findByIdAndHospitalId(c.getAppointmentId(), c.getHospitalId()).orElseThrow();
        String deptName = departments.findByIdAndHospitalId(d.getDepartmentId(), c.getHospitalId())
                .map(Department::getName).orElse("");
        return new ConsultationDetail(c.getId(), c.getAppointmentId(), c.getStatus(), a.getAppointmentDate(),
                a.getTokenNumber(),
                new PatientInfo(p.getId(), p.getUhid(), p.fullName(), p.ageOn(a.getAppointmentDate()), p.getGender(),
                        p.getPhone(), p.getBloodGroup(), p.getAllergies(), p.getMedicalHistory(),
                        com.medicore.hms.patient.Abha.formatted(p.getAbhaNumber())),
                new DoctorInfo(d.getId(), d.getFullName(), d.getQualification(), d.getRegistrationNumber(), deptName),
                c.getSymptoms(), c.getTemperatureC(), c.getPulse(), c.getBpSystolic(), c.getBpDiastolic(),
                c.getRespiratoryRate(), c.getSpo2(), c.getWeightKg(), c.getHeightCm(), c.getClinicalNotes(),
                c.getDiagnosis(), c.getTreatmentPlan(), c.getFollowUpDate(), labTests(c),
                items.findAllByConsultationIdOrderBySortOrderAsc(c.getId()).stream()
                        .map(PrescriptionItemView::of).toList(),
                c.getAmendmentCount(), c.getFinalizedAt(), c.getUpdatedAt(),
                c.getDoctorId().equals(viewer.getId()));
    }

    private static List<String> labTests(Consultation c) {
        return c.getLabTests() == null ? List.of() : Arrays.asList(c.getLabTests().split("\n"));
    }

    private String toJson(ConsultationSnapshot snapshot) {
        try {
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not record the previous version", e);
        }
    }

    private JsonNode readJson(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            return json.createObjectNode();
        }
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
