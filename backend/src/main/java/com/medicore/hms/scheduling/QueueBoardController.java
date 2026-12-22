package com.medicore.hms.scheduling;

import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.facility.Doctor;
import com.medicore.hms.facility.DoctorRepository;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The waiting-room screen. It carries token numbers and doctor names only, never patient names,
 * because the screen faces the public.
 */
@RestController
@RequestMapping("/api/queue")
@PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
public class QueueBoardController {

    public record DoctorQueue(UUID doctorId, String doctorName, String departmentName, Integer nowServing,
                              List<Integer> next, int waiting, int seen) {
    }

    public record Board(String hospitalName, LocalDate date, List<DoctorQueue> doctors) {
    }

    private final AppointmentRepository appointments;
    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final HospitalRepository hospitals;

    public QueueBoardController(AppointmentRepository appointments, DoctorRepository doctors,
                                DepartmentRepository departments, HospitalRepository hospitals) {
        this.appointments = appointments;
        this.doctors = doctors;
        this.departments = departments;
        this.hospitals = hospitals;
    }

    @GetMapping("/board")
    @Transactional(readOnly = true)
    public Board board() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        String hospitalName = hospitals.findById(h).map(Hospital::getName).orElse("");
        Map<UUID, String> deptNames = departments.findAllByHospitalIdOrderByNameAsc(h).stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (x, y) -> x));
        Map<UUID, List<Appointment>> byDoctor = appointments.findAllByHospitalIdAndAppointmentDate(h, today).stream()
                .filter(a -> a.getTokenNumber() != null)
                .collect(Collectors.groupingBy(Appointment::getDoctorId));

        List<DoctorQueue> rows = doctors.findAllByHospitalIdOrderByFullNameAsc(h).stream()
                .filter(d -> d.isActive() && byDoctor.containsKey(d.getId()))
                .map(d -> row(d, deptNames.getOrDefault(d.getDepartmentId(), ""), byDoctor.get(d.getId())))
                .sorted(Comparator.comparing(DoctorQueue::departmentName).thenComparing(DoctorQueue::doctorName))
                .toList();
        return new Board(hospitalName, today, rows);
    }

    private static DoctorQueue row(Doctor d, String department, List<Appointment> visits) {
        Integer serving = visits.stream()
                .filter(a -> a.getStatus() == AppointmentStatus.IN_CONSULTATION)
                .map(Appointment::getTokenNumber)
                .max(Integer::compare)
                .orElse(null);
        List<Integer> waiting = visits.stream()
                .filter(a -> a.getStatus() == AppointmentStatus.WAITING)
                .map(Appointment::getTokenNumber)
                .sorted()
                .toList();
        int seen = (int) visits.stream().filter(a -> a.getStatus() == AppointmentStatus.COMPLETED).count();
        return new DoctorQueue(d.getId(), d.getFullName(), department, serving,
                waiting.stream().limit(4).toList(), waiting.size(), seen);
    }
}
