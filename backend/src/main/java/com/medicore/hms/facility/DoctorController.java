package com.medicore.hms.facility;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.PasswordPolicy;
import com.medicore.hms.identity.Role;
import com.medicore.hms.identity.UserAccount;
import com.medicore.hms.identity.UserAccountRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/doctors")
public class DoctorController {

    public record DoctorView(UUID id, UUID userId, String fullName, UUID departmentId, String departmentName,
                             String qualification, String registrationNumber, BigDecimal feeNew,
                             BigDecimal feeFollowUp, String opdDays, String opdTimings, boolean active) {
    }

    public record CreateDoctorRequest(@NotBlank @Size(max = 200) String fullName,
                                      @NotBlank @Email String email,
                                      @NotBlank String password,
                                      @NotNull UUID departmentId,
                                      @Size(max = 200) String qualification,
                                      @Size(max = 50) String registrationNumber,
                                      @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal feeNew,
                                      @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal feeFollowUp,
                                      @Size(max = 100) String opdDays,
                                      @Size(max = 100) String opdTimings) {
    }

    public record UpdateDoctorRequest(@NotBlank @Size(max = 200) String fullName,
                                      @NotNull UUID departmentId,
                                      @Size(max = 200) String qualification,
                                      @Size(max = 50) String registrationNumber,
                                      @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal feeNew,
                                      @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal feeFollowUp,
                                      @Size(max = 100) String opdDays,
                                      @Size(max = 100) String opdTimings,
                                      boolean active) {
    }

    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;

    public DoctorController(DoctorRepository doctors, DepartmentRepository departments, UserAccountRepository users,
                            PasswordEncoder passwordEncoder, AuditService audit) {
        this.doctors = doctors;
        this.departments = departments;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    @GetMapping
    public List<DoctorView> list() {
        UUID hospitalId = CurrentUser.get().hospitalId();
        Map<UUID, String> deptNames = departmentNames(hospitalId);
        return doctors.findAllByHospitalIdOrderByFullNameAsc(hospitalId).stream()
                .map(d -> view(d, deptNames)).toList();
    }

    /** The signed-in doctor's own profile. */
    @GetMapping("/me")
    @PreAuthorize("hasRole('DOCTOR')")
    public DoctorView me() {
        CurrentUser me = CurrentUser.get();
        Doctor doctor = doctors.findByUserIdAndHospitalId(me.userId(), me.hospitalId())
                .orElseThrow(() -> new NotFoundException("No doctor profile is linked to your account"));
        return view(doctor, departmentNames(me.hospitalId()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public DoctorView create(@Valid @RequestBody CreateDoctorRequest request) {
        CurrentUser me = CurrentUser.get();
        requireDepartment(me.hospitalId(), request.departmentId());
        if (users.existsByEmailIgnoreCase(request.email().trim())) {
            throw new ConflictException("An account with this email already exists");
        }
        PasswordPolicy.check(request.password());
        UserAccount account = users.save(new UserAccount(me.hospitalId(), request.email().trim(),
                passwordEncoder.encode(request.password()), request.fullName().trim(), Role.DOCTOR));
        Doctor doctor = new Doctor(me.hospitalId(), account.getId());
        apply(doctor, request.fullName(), request.departmentId(), request.qualification(), request.registrationNumber(),
                request.feeNew(), request.feeFollowUp(), request.opdDays(), request.opdTimings());
        Doctor saved = doctors.save(doctor);
        audit.record(me.hospitalId(), me.userId(), "DOCTOR_CREATED", "DOCTOR", saved.getId(), saved.getFullName());
        return view(saved, departmentNames(me.hospitalId()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public DoctorView update(@PathVariable UUID id, @Valid @RequestBody UpdateDoctorRequest request) {
        CurrentUser me = CurrentUser.get();
        Doctor doctor = doctors.findByIdAndHospitalId(id, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Doctor not found"));
        requireDepartment(me.hospitalId(), request.departmentId());
        apply(doctor, request.fullName(), request.departmentId(), request.qualification(), request.registrationNumber(),
                request.feeNew(), request.feeFollowUp(), request.opdDays(), request.opdTimings());
        doctor.setActive(request.active());
        users.findByIdAndHospitalId(doctor.getUserId(), me.hospitalId()).ifPresent(u -> {
            u.setFullName(doctor.getFullName());
            u.setActive(request.active());
        });
        audit.record(me.hospitalId(), me.userId(), "DOCTOR_UPDATED", "DOCTOR", doctor.getId(), doctor.getFullName());
        return view(doctor, departmentNames(me.hospitalId()));
    }

    private void apply(Doctor d, String fullName, UUID departmentId, String qualification, String registrationNumber,
                       BigDecimal feeNew, BigDecimal feeFollowUp, String opdDays, String opdTimings) {
        d.setFullName(fullName.trim());
        d.setDepartmentId(departmentId);
        d.setQualification(blankToNull(qualification));
        d.setRegistrationNumber(blankToNull(registrationNumber));
        d.setFeeNew(feeNew);
        d.setFeeFollowUp(feeFollowUp);
        d.setOpdDays(blankToNull(opdDays));
        d.setOpdTimings(blankToNull(opdTimings));
    }

    private void requireDepartment(UUID hospitalId, UUID departmentId) {
        departments.findByIdAndHospitalId(departmentId, hospitalId)
                .orElseThrow(() -> new NotFoundException("Department not found"));
    }

    private Map<UUID, String> departmentNames(UUID hospitalId) {
        return departments.findAllByHospitalIdOrderByNameAsc(hospitalId).stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (a, b) -> a));
    }

    static DoctorView view(Doctor d, Map<UUID, String> deptNames) {
        return new DoctorView(d.getId(), d.getUserId(), d.getFullName(), d.getDepartmentId(),
                deptNames.getOrDefault(d.getDepartmentId(), ""), d.getQualification(), d.getRegistrationNumber(),
                d.getFeeNew(), d.getFeeFollowUp(), d.getOpdDays(), d.getOpdTimings(), d.isActive());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
