package com.medicore.hms.medication;

import com.medicore.hms.medication.MedicationService.DoseRequest;
import com.medicore.hms.medication.MedicationService.DueDose;
import com.medicore.hms.medication.MedicationService.Mar;
import com.medicore.hms.medication.MedicationService.OrderRequest;
import com.medicore.hms.medication.MedicationService.StopRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Medication chart: doctors order and stop medicines; nurses chart each dose; both read. */
@RestController
@RequestMapping("/api/medication")
@PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
public class MedicationController {

    private final MedicationService service;

    public MedicationController(MedicationService service) {
        this.service = service;
    }

    @GetMapping("/admissions/{admissionId}")
    public Mar chart(@PathVariable UUID admissionId,
                     @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.chart(admissionId, date);
    }

    @PostMapping("/admissions/{admissionId}/orders")
    @PreAuthorize("hasRole('DOCTOR')")
    public Mar order(@PathVariable UUID admissionId, @Valid @RequestBody OrderRequest request) {
        return service.order(admissionId, request);
    }

    @PostMapping("/orders/{orderId}/stop")
    @PreAuthorize("hasRole('DOCTOR')")
    public Mar stop(@PathVariable UUID orderId, @Valid @RequestBody StopRequest request) {
        return service.stop(orderId, request);
    }

    @PostMapping("/orders/{orderId}/doses")
    @PreAuthorize("hasRole('NURSE')")
    public Mar administer(@PathVariable UUID orderId, @Valid @RequestBody DoseRequest request) {
        return service.administer(orderId, request);
    }

    /** Doses due now or overdue across the wards, for the nurse's medicine round. */
    @GetMapping("/due")
    public List<DueDose> due() {
        return service.due();
    }
}
