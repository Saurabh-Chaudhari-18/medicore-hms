package com.medicore.hms.patient;

import com.medicore.hms.billing.Invoice;
import com.medicore.hms.billing.InvoiceRepository;
import com.medicore.hms.billing.InvoiceStatus;
import com.medicore.hms.clinical.Consultation;
import com.medicore.hms.clinical.ConsultationRepository;
import com.medicore.hms.clinical.ConsultationStatus;
import com.medicore.hms.clinical.PrescriptionItemRepository;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.facility.Doctor;
import com.medicore.hms.facility.DoctorRepository;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.scheduling.Appointment;
import com.medicore.hms.scheduling.AppointmentRepository;
import com.medicore.hms.scheduling.AppointmentStatus;
import com.medicore.hms.scheduling.VisitType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every visit of one patient, newest first. Clinical details are included for doctors only;
 * billing details for reception and admin.
 */
@RestController
@RequestMapping("/api/patients")
public class PatientTimelineController {

    public record MedicineLine(String medicineName, String dose, String frequency, String duration, String instructions) {
    }

    public record ClinicalSummary(UUID consultationId, ConsultationStatus status, String symptoms, String diagnosis,
                                  String treatmentPlan, BigDecimal temperatureC, Integer pulse, Integer bpSystolic,
                                  Integer bpDiastolic, Integer spo2, BigDecimal weightKg, List<String> labTests,
                                  List<MedicineLine> prescription, LocalDate followUpDate, int amendmentCount,
                                  Instant finalizedAt) {
    }

    public record BillingSummary(UUID invoiceId, String invoiceNumber, BigDecimal total, BigDecimal paid,
                                 BigDecimal balance, InvoiceStatus status) {
    }

    public record TimelineEntry(UUID appointmentId, LocalDate date, LocalTime time, boolean walkIn, VisitType visitType,
                                AppointmentStatus status, Integer tokenNumber, String doctorName,
                                String departmentName, String cancelReason, ClinicalSummary clinical,
                                BillingSummary billing) {
    }

    private final PatientRepository patients;
    private final AppointmentRepository appointments;
    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final ConsultationRepository consultations;
    private final PrescriptionItemRepository items;
    private final InvoiceRepository invoices;

    public PatientTimelineController(PatientRepository patients, AppointmentRepository appointments,
                                     DoctorRepository doctors, DepartmentRepository departments,
                                     ConsultationRepository consultations, PrescriptionItemRepository items,
                                     InvoiceRepository invoices) {
        this.patients = patients;
        this.appointments = appointments;
        this.doctors = doctors;
        this.departments = departments;
        this.consultations = consultations;
        this.items = items;
        this.invoices = invoices;
    }

    @GetMapping("/{id}/timeline")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR')")
    @Transactional(readOnly = true)
    public List<TimelineEntry> timeline(@PathVariable UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        patients.findByIdAndHospitalId(id, h).orElseThrow(() -> new NotFoundException("Patient not found"));

        List<Appointment> visits = appointments.findAllByHospitalIdAndPatientIdOrderByAppointmentDateDescCreatedAtDesc(h, id);
        Set<UUID> visitIds = visits.stream().map(Appointment::getId).collect(Collectors.toSet());
        Map<UUID, Doctor> doctorById = doctors.findAllByHospitalIdOrderByFullNameAsc(h).stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<UUID, String> deptNames = departments.findAllByHospitalIdOrderByNameAsc(h).stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (x, y) -> x));

        boolean clinicalAllowed = me.role() == Role.DOCTOR;
        boolean billingAllowed = me.role() == Role.ADMIN || me.role() == Role.RECEPTIONIST;
        Map<UUID, Consultation> consultationByVisit = !clinicalAllowed || visitIds.isEmpty() ? Map.of()
                : consultations.findAllByHospitalIdAndAppointmentIdIn(h, visitIds).stream()
                .collect(Collectors.toMap(Consultation::getAppointmentId, Function.identity()));
        Map<UUID, Invoice> invoiceByVisit = !billingAllowed || visitIds.isEmpty() ? Map.of()
                : invoices.findAllByHospitalIdAndAppointmentIdIn(h, visitIds).stream()
                .collect(Collectors.toMap(Invoice::getAppointmentId, Function.identity()));

        return visits.stream().map(a -> {
            Doctor d = doctorById.get(a.getDoctorId());
            Consultation c = consultationByVisit.get(a.getId());
            Invoice inv = invoiceByVisit.get(a.getId());
            return new TimelineEntry(a.getId(), a.getAppointmentDate(), a.getAppointmentTime(), a.isWalkIn(),
                    a.getVisitType(), a.getStatus(), a.getTokenNumber(),
                    d == null ? "" : d.getFullName(), d == null ? "" : deptNames.getOrDefault(d.getDepartmentId(), ""),
                    a.getCancelReason(), c == null ? null : clinical(c),
                    inv == null ? null : new BillingSummary(inv.getId(), inv.getInvoiceNumber(), inv.getTotalAmount(),
                            inv.getPaidAmount(), inv.balance(), inv.getStatus()));
        }).toList();
    }

    private ClinicalSummary clinical(Consultation c) {
        List<MedicineLine> lines = items.findAllByConsultationIdOrderBySortOrderAsc(c.getId()).stream()
                .map(i -> new MedicineLine(i.getMedicineName(), i.getDose(), i.getFrequency(), i.getDuration(),
                        i.getInstructions()))
                .toList();
        List<String> tests = c.getLabTests() == null ? List.of() : Arrays.asList(c.getLabTests().split("\n"));
        return new ClinicalSummary(c.getId(), c.getStatus(), c.getSymptoms(), c.getDiagnosis(), c.getTreatmentPlan(),
                c.getTemperatureC(), c.getPulse(), c.getBpSystolic(), c.getBpDiastolic(), c.getSpo2(), c.getWeightKg(),
                tests, lines, c.getFollowUpDate(), c.getAmendmentCount(), c.getFinalizedAt());
    }
}
