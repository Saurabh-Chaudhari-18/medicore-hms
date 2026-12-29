package com.medicore.hms.legal;

import com.medicore.hms.legal.ConsentService.ConsentDetail;
import com.medicore.hms.legal.ConsentService.ConsentRequest;
import com.medicore.hms.legal.ConsentService.ConsentSummary;
import com.medicore.hms.legal.ConsentService.ConsentUpdateRequest;
import com.medicore.hms.legal.ConsentService.FieldSpec;
import com.medicore.hms.legal.ConsentService.SignedRequest;
import com.medicore.hms.legal.ConsentService.TemplateRequest;
import com.medicore.hms.legal.ConsentService.TemplateView;
import com.medicore.hms.legal.ConsentService.Witness;
import com.medicore.hms.legal.ConsentService.WithdrawRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Consent forms: the admin's templates, and the consents made for patients. Reception, nurses, doctors and the admin
 * see a patient's consents; clinical consents are made and recorded by doctors and nurses (checked in the service).
 */
@RestController
@PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
public class ConsentController {

    private final ConsentService service;

    public ConsentController(ConsentService service) {
        this.service = service;
    }

    @GetMapping("/api/consent-templates")
    public List<TemplateView> templates() {
        return service.templates();
    }

    @GetMapping("/api/consent-templates/blanks")
    public List<FieldSpec> blanks() {
        return service.fieldSpecs();
    }

    @GetMapping("/api/consent-templates/{kind}/versions")
    @PreAuthorize("hasRole('ADMIN')")
    public List<TemplateView> versions(@PathVariable String kind) {
        return service.versions(kind.toUpperCase());
    }

    /** Saves the wording as a new version. */
    @PutMapping("/api/consent-templates/{kind}")
    @PreAuthorize("hasRole('ADMIN')")
    public TemplateView saveTemplate(@PathVariable String kind, @Valid @RequestBody TemplateRequest request) {
        return service.saveTemplate(kind.toUpperCase(), request);
    }

    @GetMapping("/api/consents")
    public List<ConsentSummary> list(@RequestParam(name = "patientId", required = false) UUID patientId,
                                     @RequestParam(name = "admissionId", required = false) UUID admissionId,
                                     @RequestParam(name = "surgeryId", required = false) UUID surgeryId) {
        return service.list(patientId, admissionId, surgeryId);
    }

    @GetMapping("/api/consents/prefill")
    public Map<String, String> prefill(@RequestParam(name = "patientId") UUID patientId,
                                       @RequestParam(name = "admissionId", required = false) UUID admissionId,
                                       @RequestParam(name = "surgeryId", required = false) UUID surgeryId,
                                       @RequestParam(name = "kind") String kind,
                                       @RequestParam(name = "language", defaultValue = "en") String language) {
        return service.prefill(patientId, admissionId, surgeryId, kind.toUpperCase(), language);
    }

    @GetMapping("/api/consents/witnesses")
    public List<Witness> witnesses() {
        return service.witnesses();
    }

    @PostMapping("/api/consents")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsentDetail prepare(@Valid @RequestBody ConsentRequest request) {
        return service.prepare(request);
    }

    @GetMapping("/api/consents/{id}")
    public ConsentDetail view(@PathVariable UUID id) {
        return service.view(id);
    }

    @PutMapping("/api/consents/{id}")
    public ConsentDetail update(@PathVariable UUID id, @Valid @RequestBody ConsentUpdateRequest request) {
        return service.update(id, request);
    }

    /** The form for printing; each print is counted and audited. */
    @PostMapping("/api/consents/{id}/print")
    public ConsentDetail print(@PathVariable UUID id) {
        return service.print(id);
    }

    @PostMapping("/api/consents/{id}/signed")
    public ConsentDetail signed(@PathVariable UUID id, @Valid @RequestBody SignedRequest request) {
        return service.recordSigned(id, request);
    }

    @PostMapping("/api/consents/{id}/withdraw")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public ConsentDetail withdraw(@PathVariable UUID id, @Valid @RequestBody WithdrawRequest request) {
        return service.withdraw(id, request);
    }
}
