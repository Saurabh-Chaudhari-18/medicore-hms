package com.medicore.hms.facility;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/departments")
public class DepartmentController {

    public record DepartmentView(UUID id, String name) {
        static DepartmentView of(Department d) {
            return new DepartmentView(d.getId(), d.getName());
        }
    }

    public record CreateDepartmentRequest(@NotBlank @Size(max = 100) String name) {
    }

    private final DepartmentRepository departments;
    private final AuditService audit;

    public DepartmentController(DepartmentRepository departments, AuditService audit) {
        this.departments = departments;
        this.audit = audit;
    }

    @GetMapping
    public List<DepartmentView> list() {
        UUID hospitalId = CurrentUser.get().hospitalId();
        return departments.findAllByHospitalIdOrderByNameAsc(hospitalId).stream().map(DepartmentView::of).toList();
    }

    @GetMapping("/{id}")
    public DepartmentView get(@PathVariable UUID id) {
        UUID hospitalId = CurrentUser.get().hospitalId();
        // Another hospital's record answers "not found", exactly like a record that does not exist.
        return departments.findByIdAndHospitalId(id, hospitalId)
                .map(DepartmentView::of)
                .orElseThrow(() -> new NotFoundException("Department not found"));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public DepartmentView create(@Valid @RequestBody CreateDepartmentRequest request) {
        CurrentUser user = CurrentUser.get();
        String name = request.name().trim();
        if (departments.existsByHospitalIdAndNameIgnoreCase(user.hospitalId(), name)) {
            throw new ConflictException("A department with this name already exists");
        }
        Department saved = departments.save(new Department(user.hospitalId(), name));
        audit.record(user.hospitalId(), user.userId(), "DEPARTMENT_CREATED", "DEPARTMENT", saved.getId(), name);
        return DepartmentView.of(saved);
    }
}
