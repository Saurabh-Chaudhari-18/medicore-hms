package com.medicore.hms.icu;

import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.icu.IcuService.Chart;
import com.medicore.hms.icu.IcuService.FluidRequest;
import com.medicore.hms.icu.IcuService.HourRequest;
import com.medicore.hms.icu.IcuService.IcuPatient;
import com.medicore.hms.icu.IcuService.InfusionRequest;
import com.medicore.hms.icu.IcuService.RateRequest;
import com.medicore.hms.icu.IcuService.StopRequest;
import com.medicore.hms.icu.IcuService.VoidRequest;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** ICU flowsheet: nurses chart, doctors and nurses read. */
@RestController
@RequestMapping("/api/icu")
@PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
public class IcuController {

    private final IcuService service;

    public IcuController(IcuService service) {
        this.service = service;
    }

    @GetMapping("/patients")
    public List<IcuPatient> patients() {
        return service.patients();
    }

    /** The chart day starting 08:00 on the date given (default: the current chart day). */
    @GetMapping("/admissions/{admissionId}/chart")
    public Chart chart(@PathVariable UUID admissionId,
                       @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.chart(admissionId, date);
    }

    @PostMapping("/admissions/{admissionId}/hours")
    @PreAuthorize("hasRole('NURSE')")
    public Chart recordHour(@PathVariable UUID admissionId, @Valid @RequestBody HourRequest request) {
        return service.recordHour(admissionId, request);
    }

    @GetMapping("/admissions/{admissionId}/hours/amendments")
    public List<AmendmentView> hourAmendments(@PathVariable UUID admissionId, @RequestParam("hour") Instant hour) {
        return service.hourAmendments(admissionId, hour);
    }

    @PostMapping("/admissions/{admissionId}/infusions")
    @PreAuthorize("hasRole('NURSE')")
    public Chart startInfusion(@PathVariable UUID admissionId, @Valid @RequestBody InfusionRequest request) {
        return service.startInfusion(admissionId, request);
    }

    @PostMapping("/infusions/{id}/rate")
    @PreAuthorize("hasRole('NURSE')")
    public Chart changeRate(@PathVariable UUID id, @Valid @RequestBody RateRequest request) {
        return service.changeRate(id, request);
    }

    @PostMapping("/infusions/{id}/stop")
    @PreAuthorize("hasRole('NURSE')")
    public Chart stopInfusion(@PathVariable UUID id, @RequestBody(required = false) StopRequest request) {
        return service.stopInfusion(id, request);
    }

    @PostMapping("/admissions/{admissionId}/fluids")
    @PreAuthorize("hasRole('NURSE')")
    public Chart addFluid(@PathVariable UUID admissionId, @Valid @RequestBody FluidRequest request) {
        return service.addFluid(admissionId, request);
    }

    @PostMapping("/fluids/{id}/void")
    @PreAuthorize("hasRole('NURSE')")
    public Chart voidFluid(@PathVariable UUID id, @Valid @RequestBody VoidRequest request) {
        return service.voidFluid(id, request);
    }
}
