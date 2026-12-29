package com.medicore.hms.legal;

import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.legal.MlcService.MlcDetail;
import com.medicore.hms.legal.MlcService.MlcFlag;
import com.medicore.hms.legal.MlcService.MlcRequest;
import com.medicore.hms.legal.MlcService.MlcSummary;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * The medico-legal case register. Reception, doctors and the admin keep it; only doctors write findings and sign.
 * Nurses see only the MLC badge on a patient (see {@link MlcService} for why).
 */
@RestController
@RequestMapping("/api/mlc")
@PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR')")
public class MlcController {

    private final MlcService service;

    public MlcController(MlcService service) {
        this.service = service;
    }

    /** The register for one month (yyyy-MM, default this month), optionally one type of case or one status. */
    @GetMapping
    public List<MlcSummary> register(@RequestParam(name = "month", required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
                                     @RequestParam(name = "type", required = false) String type,
                                     @RequestParam(name = "status", required = false) String status) {
        return service.register(month, type, status, false);
    }

    /** The same list for the monthly print, recorded as a print in the audit log. */
    @GetMapping("/register-print")
    public List<MlcSummary> registerPrint(@RequestParam(name = "month", required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
                                          @RequestParam(name = "type", required = false) String type,
                                          @RequestParam(name = "status", required = false) String status) {
        return service.register(month, type, status, true);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MlcDetail create(@Valid @RequestBody MlcRequest request) {
        return service.create(request);
    }

    @GetMapping("/{id}")
    public MlcDetail view(@PathVariable UUID id) {
        return service.view(id);
    }

    /** Drafts are saved as they are; a signed record needs amendmentReason and keeps the version it replaces. */
    @PutMapping("/{id}")
    public MlcDetail update(@PathVariable UUID id, @Valid @RequestBody MlcRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/sign")
    @PreAuthorize("hasRole('DOCTOR')")
    public MlcDetail sign(@PathVariable UUID id) {
        return service.sign(id);
    }

    @GetMapping("/{id}/amendments")
    @PreAuthorize("hasAnyRole('ADMIN', 'DOCTOR')")
    public List<AmendmentView> amendments(@PathVariable UUID id) {
        return service.amendmentsOf(id);
    }

    /** document = RECORD (doctor and admin) or POLICE_LETTER. Recorded in the audit log. */
    @GetMapping("/{id}/print")
    public MlcDetail print(@PathVariable UUID id, @RequestParam(name = "document") String document) {
        return service.print(id, document);
    }

    /** The MLC badge on a patient or an admission: number, type and whether the police were told. */
    @GetMapping("/flags")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public List<MlcFlag> flags(@RequestParam(name = "patientId", required = false) UUID patientId,
                               @RequestParam(name = "admissionId", required = false) UUID admissionId) {
        return service.flags(patientId, admissionId);
    }
}
