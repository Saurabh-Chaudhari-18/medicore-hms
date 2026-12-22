package com.medicore.hms.patient;

import com.medicore.hms.patient.PatientService.PatientDetail;
import com.medicore.hms.patient.PatientService.PatientRequest;
import com.medicore.hms.patient.PatientService.PatientSummary;
import com.medicore.hms.patient.PatientService.RegisterResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/patients")
public class PatientController {

    private final PatientService service;

    public PatientController(PatientService service) {
        this.service = service;
    }

    /** Search by UHID, mobile number or name. With no query, the 20 most recent registrations. */
    @GetMapping
    public List<PatientSummary> search(@RequestParam(name = "q", required = false) String q) {
        return service.search(q);
    }

    /**
     * Registers a patient. If likely duplicates exist, answers 409 with them, unless the receptionist
     * has confirmed this is a different person (confirmDuplicate=true).
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public ResponseEntity<?> register(@Valid @RequestBody PatientRequest request,
                                      @RequestParam(name = "confirmDuplicate", defaultValue = "false") boolean confirmDuplicate) {
        RegisterResult result = service.register(request, confirmDuplicate);
        if (result.patient() == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "message", "This patient may already be registered",
                    "duplicates", result.duplicates()));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.patient());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR')")
    public PatientDetail get(@PathVariable UUID id) {
        return service.view(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public PatientDetail update(@PathVariable UUID id, @Valid @RequestBody PatientRequest request) {
        return service.update(id, request);
    }
}
