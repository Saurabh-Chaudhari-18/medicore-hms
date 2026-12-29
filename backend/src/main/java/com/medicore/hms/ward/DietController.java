package com.medicore.hms.ward;

import com.medicore.hms.ward.DietService.AdmissionDiet;
import com.medicore.hms.ward.DietService.DietRequest;
import com.medicore.hms.ward.DietService.KitchenList;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Diet orders: the doctor orders; nurses read them; the kitchen list is printed by the ward or the office. */
@RestController
@RequestMapping("/api/diet")
@PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
public class DietController {

    private final DietService service;

    public DietController(DietService service) {
        this.service = service;
    }

    @GetMapping("/admissions/{admissionId}")
    public AdmissionDiet forAdmission(@PathVariable UUID admissionId) {
        return service.forAdmission(admissionId);
    }

    @PostMapping("/admissions/{admissionId}")
    @PreAuthorize("hasRole('DOCTOR')")
    public AdmissionDiet order(@PathVariable UUID admissionId, @Valid @RequestBody DietRequest request) {
        return service.order(admissionId, request);
    }

    /** Every ward's diet list for the kitchen. */
    @GetMapping("/kitchen")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'ADMIN')")
    public KitchenList kitchen() {
        return service.kitchen(null);
    }

    @GetMapping("/kitchen/{wardId}")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'ADMIN')")
    public KitchenList kitchenWard(@PathVariable UUID wardId) {
        return service.kitchen(wardId);
    }
}
