package com.medicore.hms.clinical;

import com.medicore.hms.clinical.ConsultationService.AmendmentView;
import com.medicore.hms.clinical.ConsultationService.ConsultationDetail;
import com.medicore.hms.clinical.ConsultationService.ConsultationSummary;
import com.medicore.hms.clinical.ConsultationService.SaveConsultationRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
import java.util.UUID;

/** Clinical records are for doctors only. Reception, cashier and admin accounts cannot open them. */
@RestController
@RequestMapping("/api/consultations")
@PreAuthorize("hasRole('DOCTOR')")
public class ConsultationController {

    public record OpenRequest(@NotNull UUID appointmentId) {
    }

    private final ConsultationService service;

    public ConsultationController(ConsultationService service) {
        this.service = service;
    }

    /** Starts the consultation for a checked-in appointment, or returns the existing one. */
    @PostMapping
    public ConsultationDetail open(@Valid @RequestBody OpenRequest request) {
        return service.open(request.appointmentId());
    }

    /** A patient's finalized consultations, newest first. */
    @GetMapping
    public List<ConsultationSummary> history(@RequestParam("patientId") UUID patientId) {
        return service.history(patientId);
    }

    @GetMapping("/{id}")
    public ConsultationDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    public ConsultationDetail save(@PathVariable UUID id, @Valid @RequestBody SaveConsultationRequest request) {
        return service.save(id, request);
    }

    @PostMapping("/{id}/finalize")
    public ConsultationDetail finalizeConsultation(@PathVariable UUID id) {
        return service.finalizeConsultation(id);
    }

    @GetMapping("/{id}/amendments")
    public List<AmendmentView> amendments(@PathVariable UUID id) {
        return service.amendments(id);
    }
}
