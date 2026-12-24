package com.medicore.hms.maternity;

import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.maternity.MaternityService.BirthReport;
import com.medicore.hms.maternity.MaternityService.BirthRow;
import com.medicore.hms.maternity.MaternityService.DeliveryRequest;
import com.medicore.hms.maternity.MaternityService.DeliveryView;
import com.medicore.hms.maternity.MaternityService.EndRequest;
import com.medicore.hms.maternity.MaternityService.PregnancyDetail;
import com.medicore.hms.maternity.MaternityService.PregnancyRequest;
import com.medicore.hms.maternity.MaternityService.PregnancySummary;
import com.medicore.hms.maternity.MaternityService.VisitRequest;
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

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Maternity. Antenatal and delivery records are clinical: doctors and nurses. The birth register and the birth report
 * for the civil registrar are also open to reception and the admin, who handle birth registration.
 */
@RestController
@RequestMapping("/api/maternity")
@PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
public class MaternityController {

    private final MaternityService service;

    public MaternityController(MaternityService service) {
        this.service = service;
    }

    /** Ongoing pregnancies by default; status=DELIVERED, ENDED or ALL; or one patient's records. */
    @GetMapping("/pregnancies")
    public List<PregnancySummary> pregnancies(@RequestParam(name = "status", required = false) String status,
                                              @RequestParam(name = "patientId", required = false) UUID patientId) {
        return service.list(status, patientId);
    }

    @PostMapping("/pregnancies")
    @ResponseStatus(HttpStatus.CREATED)
    public PregnancyDetail register(@Valid @RequestBody PregnancyRequest request) {
        return service.register(request);
    }

    @GetMapping("/pregnancies/{id}")
    public PregnancyDetail pregnancy(@PathVariable UUID id) {
        return service.detail(id);
    }

    @PutMapping("/pregnancies/{id}")
    public PregnancyDetail update(@PathVariable UUID id, @Valid @RequestBody PregnancyRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/pregnancies/{id}/end")
    @PreAuthorize("hasRole('DOCTOR')")
    public PregnancyDetail end(@PathVariable UUID id, @Valid @RequestBody EndRequest request) {
        return service.end(id, request);
    }

    @GetMapping("/pregnancies/{id}/amendments")
    public List<AmendmentView> pregnancyAmendments(@PathVariable UUID id) {
        return service.pregnancyAmendments(id);
    }

    @PostMapping("/pregnancies/{id}/visits")
    public PregnancyDetail addVisit(@PathVariable UUID id, @Valid @RequestBody VisitRequest request) {
        return service.addVisit(id, request);
    }

    @PutMapping("/visits/{visitId}")
    public PregnancyDetail correctVisit(@PathVariable UUID visitId, @Valid @RequestBody VisitRequest request) {
        return service.correctVisit(visitId, request);
    }

    @GetMapping("/visits/{visitId}/amendments")
    public List<AmendmentView> visitAmendments(@PathVariable UUID visitId) {
        return service.visitAmendments(visitId);
    }

    /** One admission's or one patient's deliveries; with neither, the last 30 days. */
    @GetMapping("/deliveries")
    public List<DeliveryView> deliveries(@RequestParam(name = "admissionId", required = false) UUID admissionId,
                                         @RequestParam(name = "patientId", required = false) UUID patientId) {
        return service.deliveriesFor(admissionId, patientId);
    }

    @PostMapping("/deliveries")
    @ResponseStatus(HttpStatus.CREATED)
    public DeliveryView recordDelivery(@Valid @RequestBody DeliveryRequest request) {
        return service.recordDelivery(request);
    }

    @GetMapping("/deliveries/{id}")
    public DeliveryView delivery(@PathVariable UUID id) {
        return service.delivery(id);
    }

    @PutMapping("/deliveries/{id}")
    public DeliveryView correctDelivery(@PathVariable UUID id, @Valid @RequestBody DeliveryRequest request) {
        return service.correctDelivery(id, request);
    }

    @GetMapping("/deliveries/{id}/amendments")
    public List<AmendmentView> deliveryAmendments(@PathVariable UUID id) {
        return service.deliveryAmendments(id);
    }

    @PostMapping("/newborns/{id}/register")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'RECEPTIONIST', 'ADMIN')")
    public DeliveryView registerBaby(@PathVariable UUID id) {
        return service.registerBaby(id);
    }

    @GetMapping("/births")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'RECEPTIONIST', 'ADMIN')")
    public List<BirthRow> births(@RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.births(from, to);
    }

    @GetMapping("/newborns/{id}/birth-report")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'RECEPTIONIST', 'ADMIN')")
    public BirthReport birthReport(@PathVariable UUID id) {
        return service.birthReport(id);
    }
}
