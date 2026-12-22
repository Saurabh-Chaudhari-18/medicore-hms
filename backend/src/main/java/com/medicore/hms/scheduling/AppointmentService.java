package com.medicore.hms.scheduling;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.billing.Invoice;
import com.medicore.hms.billing.InvoiceRepository;
import com.medicore.hms.clinical.Consultation;
import com.medicore.hms.clinical.ConsultationRepository;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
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
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AppointmentService {

    public record CreateAppointmentRequest(@NotNull UUID patientId, @NotNull UUID doctorId, boolean walkIn,
                                           LocalDate date, LocalTime time, @Size(max = 300) String notes) {
    }

    public record RescheduleRequest(@NotNull LocalDate date, LocalTime time) {
    }

    public record CancelRequest(@Size(max = 300) String reason) {
    }

    public record AppointmentView(UUID id, UUID patientId, String patientName, String uhid, String patientPhone,
                                  int patientAge, Gender patientGender, UUID doctorId, String doctorName,
                                  String departmentName, LocalDate date, LocalTime time, boolean walkIn,
                                  VisitType visitType, AppointmentStatus status, Integer tokenNumber,
                                  Instant checkedInAt, String cancelReason, String notes,
                                  UUID consultationId, String consultationStatus,
                                  UUID invoiceId, String invoiceNumber, String invoiceStatus) {
    }

    private static final Set<AppointmentStatus> ACTIVE =
            EnumSet.of(AppointmentStatus.BOOKED, AppointmentStatus.WAITING, AppointmentStatus.IN_CONSULTATION);

    private final AppointmentRepository appointments;
    private final PatientRepository patients;
    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final ConsultationRepository consultations;
    private final InvoiceRepository invoices;
    private final CounterService counters;
    private final AuditService audit;

    public AppointmentService(AppointmentRepository appointments, PatientRepository patients, DoctorRepository doctors,
                              DepartmentRepository departments, ConsultationRepository consultations,
                              InvoiceRepository invoices, CounterService counters, AuditService audit) {
        this.appointments = appointments;
        this.patients = patients;
        this.doctors = doctors;
        this.departments = departments;
        this.consultations = consultations;
        this.invoices = invoices;
        this.counters = counters;
        this.audit = audit;
    }

    @Transactional
    public AppointmentView create(CreateAppointmentRequest request) {
        CurrentUser me = CurrentUser.get();
        Patient patient = patients.findByIdAndHospitalId(request.patientId(), me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Patient not found"));
        Doctor doctor = doctors.findByIdAndHospitalId(request.doctorId(), me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Doctor not found"));
        if (!doctor.isActive()) {
            throw new BadRequestException("This doctor is not taking appointments");
        }
        LocalDate today = IndiaTime.today();
        LocalDate date = request.walkIn() ? today : request.date();
        if (date == null) {
            throw new BadRequestException("Choose a date for the appointment");
        }
        if (date.isBefore(today)) {
            throw new BadRequestException("The appointment date cannot be in the past");
        }
        if (appointments.existsByHospitalIdAndPatientIdAndDoctorIdAndAppointmentDateAndStatusIn(
                me.hospitalId(), patient.getId(), doctor.getId(), date, ACTIVE)) {
            throw new ConflictException("This patient already has an open appointment with this doctor on that day");
        }

        Appointment a = new Appointment(me.hospitalId(), patient.getId(), doctor.getId(), request.walkIn(), me.userId());
        a.setAppointmentDate(date);
        a.setAppointmentTime(request.walkIn() ? null : request.time());
        a.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes().trim());
        boolean recentVisit = appointments.existsByHospitalIdAndPatientIdAndDoctorIdAndStatusAndAppointmentDateBetween(
                me.hospitalId(), patient.getId(), doctor.getId(), AppointmentStatus.COMPLETED, date.minusDays(7), date);
        a.setVisitType(recentVisit ? VisitType.FOLLOW_UP : VisitType.NEW);
        if (request.walkIn()) {
            checkIn(a);
        } else {
            a.setStatus(AppointmentStatus.BOOKED);
        }
        Appointment saved = appointments.save(a);
        audit.record(me.hospitalId(), me.userId(), request.walkIn() ? "WALK_IN_ADDED" : "APPOINTMENT_BOOKED",
                "APPOINTMENT", saved.getId(), patient.getUhid() + " with " + doctor.getFullName() + " on " + date);
        return view(me.hospitalId(), saved);
    }

    @Transactional
    public AppointmentView checkIn(UUID id) {
        CurrentUser me = CurrentUser.get();
        Appointment a = find(me.hospitalId(), id);
        if (a.getStatus() != AppointmentStatus.BOOKED) {
            throw new BadRequestException("Only a booked appointment can be checked in");
        }
        if (!a.getAppointmentDate().equals(IndiaTime.today())) {
            throw new BadRequestException("Patients can only be checked in on the day of their appointment");
        }
        checkIn(a);
        audit.record(me.hospitalId(), me.userId(), "PATIENT_CHECKED_IN", "APPOINTMENT", a.getId(),
                "Token " + a.getTokenNumber());
        return view(me.hospitalId(), a);
    }

    @Transactional
    public AppointmentView reschedule(UUID id, RescheduleRequest request) {
        CurrentUser me = CurrentUser.get();
        Appointment a = find(me.hospitalId(), id);
        if (a.getStatus() != AppointmentStatus.BOOKED) {
            throw new BadRequestException("Only a booked appointment can be rescheduled");
        }
        if (request.date().isBefore(IndiaTime.today())) {
            throw new BadRequestException("The new date cannot be in the past");
        }
        if (!request.date().equals(a.getAppointmentDate())
                && appointments.existsByHospitalIdAndPatientIdAndDoctorIdAndAppointmentDateAndStatusIn(
                me.hospitalId(), a.getPatientId(), a.getDoctorId(), request.date(), ACTIVE)) {
            throw new ConflictException("This patient already has an open appointment with this doctor on that day");
        }
        String before = a.getAppointmentDate() + (a.getAppointmentTime() == null ? "" : " " + a.getAppointmentTime());
        a.setAppointmentDate(request.date());
        a.setAppointmentTime(request.time());
        audit.record(me.hospitalId(), me.userId(), "APPOINTMENT_RESCHEDULED", "APPOINTMENT", a.getId(),
                "From " + before + " to " + request.date() + (request.time() == null ? "" : " " + request.time()));
        return view(me.hospitalId(), a);
    }

    @Transactional
    public AppointmentView cancel(UUID id, CancelRequest request) {
        CurrentUser me = CurrentUser.get();
        Appointment a = find(me.hospitalId(), id);
        if (a.getStatus() != AppointmentStatus.BOOKED && a.getStatus() != AppointmentStatus.WAITING) {
            throw new BadRequestException("This appointment can no longer be cancelled");
        }
        a.setStatus(AppointmentStatus.CANCELLED);
        String reason = request == null || request.reason() == null || request.reason().isBlank()
                ? null : request.reason().trim();
        a.setCancelReason(reason);
        audit.record(me.hospitalId(), me.userId(), "APPOINTMENT_CANCELLED", "APPOINTMENT", a.getId(), reason);
        return view(me.hospitalId(), a);
    }

    /** The day's list in queue order: with the doctor, waiting by token, booked by time, then done. */
    @Transactional(readOnly = true)
    public List<AppointmentView> forDay(LocalDate date, UUID doctorId, boolean mine) {
        CurrentUser me = CurrentUser.get();
        UUID filterDoctor = doctorId;
        if (mine) {
            filterDoctor = doctors.findByUserIdAndHospitalId(me.userId(), me.hospitalId())
                    .map(Doctor::getId)
                    .orElseThrow(() -> new NotFoundException("No doctor profile is linked to your account"));
        }
        UUID wanted = filterDoctor;
        List<Appointment> list = appointments.findAllByHospitalIdAndAppointmentDate(me.hospitalId(), date).stream()
                .filter(a -> wanted == null || a.getDoctorId().equals(wanted))
                .sorted(Comparator.comparingInt((Appointment a) -> queueRank(a.getStatus()))
                        .thenComparing(a -> a.getTokenNumber() == null ? Integer.MAX_VALUE : a.getTokenNumber())
                        .thenComparing(a -> a.getAppointmentTime() == null ? LocalTime.MAX : a.getAppointmentTime()))
                .toList();
        return views(me.hospitalId(), list);
    }

    @Transactional(readOnly = true)
    public List<AppointmentView> forPatient(UUID patientId) {
        CurrentUser me = CurrentUser.get();
        return views(me.hospitalId(),
                appointments.findAllByHospitalIdAndPatientIdOrderByAppointmentDateDescCreatedAtDesc(me.hospitalId(), patientId));
    }

    public AppointmentView view(UUID hospitalId, Appointment a) {
        return views(hospitalId, List.of(a)).getFirst();
    }

    private void checkIn(Appointment a) {
        long token = counters.next(a.getHospitalId(), "TOKEN:" + a.getDoctorId() + ":" + a.getAppointmentDate());
        a.setTokenNumber((int) token);
        a.setCheckedInAt(Instant.now());
        a.setStatus(AppointmentStatus.WAITING);
    }

    private Appointment find(UUID hospitalId, UUID id) {
        return appointments.findByIdAndHospitalId(id, hospitalId)
                .orElseThrow(() -> new NotFoundException("Appointment not found"));
    }

    private static int queueRank(AppointmentStatus s) {
        return switch (s) {
            case IN_CONSULTATION -> 0;
            case WAITING -> 1;
            case BOOKED -> 2;
            case COMPLETED -> 3;
            case CANCELLED -> 4;
        };
    }

    private List<AppointmentView> views(UUID hospitalId, List<Appointment> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Set<UUID> patientIds = list.stream().map(Appointment::getPatientId).collect(Collectors.toSet());
        Set<UUID> ids = list.stream().map(Appointment::getId).collect(Collectors.toSet());
        Map<UUID, Patient> patientById = patients.findAllByHospitalIdAndIdIn(hospitalId, patientIds).stream()
                .collect(Collectors.toMap(Patient::getId, Function.identity()));
        Map<UUID, Doctor> doctorById = doctors.findAllByHospitalIdOrderByFullNameAsc(hospitalId).stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<UUID, String> deptNames = departments.findAllByHospitalIdOrderByNameAsc(hospitalId).stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (x, y) -> x));
        Map<UUID, Consultation> consultationByAppointment =
                consultations.findAllByHospitalIdAndAppointmentIdIn(hospitalId, ids).stream()
                        .collect(Collectors.toMap(Consultation::getAppointmentId, Function.identity()));
        Map<UUID, Invoice> invoiceByAppointment = invoices.findAllByHospitalIdAndAppointmentIdIn(hospitalId, ids).stream()
                .collect(Collectors.toMap(Invoice::getAppointmentId, Function.identity()));
        LocalDate today = IndiaTime.today();

        return list.stream().map(a -> {
            Patient p = patientById.get(a.getPatientId());
            Doctor d = doctorById.get(a.getDoctorId());
            Consultation c = consultationByAppointment.get(a.getId());
            Invoice inv = invoiceByAppointment.get(a.getId());
            return new AppointmentView(a.getId(), a.getPatientId(),
                    p == null ? "" : p.fullName(), p == null ? "" : p.getUhid(), p == null ? "" : p.getPhone(),
                    p == null ? 0 : p.ageOn(today), p == null ? null : p.getGender(),
                    a.getDoctorId(), d == null ? "" : d.getFullName(),
                    d == null ? "" : deptNames.getOrDefault(d.getDepartmentId(), ""),
                    a.getAppointmentDate(), a.getAppointmentTime(), a.isWalkIn(), a.getVisitType(), a.getStatus(),
                    a.getTokenNumber(), a.getCheckedInAt(), a.getCancelReason(), a.getNotes(),
                    c == null ? null : c.getId(), c == null ? null : c.getStatus().name(),
                    inv == null ? null : inv.getId(), inv == null ? null : inv.getInvoiceNumber(),
                    inv == null ? null : inv.getStatus().name());
        }).toList();
    }
}
