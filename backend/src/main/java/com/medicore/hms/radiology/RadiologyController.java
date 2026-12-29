package com.medicore.hms.radiology;

import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.radiology.FormFService.AmendRequest;
import com.medicore.hms.radiology.FormFService.ConsentRequest;
import com.medicore.hms.radiology.FormFService.FinishRequest;
import com.medicore.hms.radiology.FormFService.FormFView;
import com.medicore.hms.radiology.FormFService.MonthlyReport;
import com.medicore.hms.radiology.FormFService.MonthlyStatus;
import com.medicore.hms.radiology.FormFService.SectionA;
import com.medicore.hms.radiology.FormFService.SectionB;
import com.medicore.hms.radiology.FormFService.SentRequest;
import com.medicore.hms.radiology.PcpndtIndications.Indication;
import com.medicore.hms.radiology.RadiologyService.OrderDetail;
import com.medicore.hms.radiology.RadiologyService.OrderRequest;
import com.medicore.hms.radiology.RadiologyService.OrderResult;
import com.medicore.hms.radiology.RadiologyService.OrderSummary;
import com.medicore.hms.radiology.RadiologyService.ReportRequest;
import com.medicore.hms.radiology.RadiologyService.SettingsRequest;
import com.medicore.hms.radiology.RadiologyService.SettingsView;
import com.medicore.hms.radiology.RadiologyService.StudyRequest;
import com.medicore.hms.radiology.RadiologyService.StudyView;
import com.medicore.hms.radiology.RadiologyService.TemplateRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/**
 * Radiology and PC&PNDT Form F. Reports and Form F are clinical and statutory records: doctors write them; the
 * X-ray technician (lab staff) and nurses mark X-rays done; reception books walk-ins, fills in Section A and records
 * the woman's declaration; the admin keeps the catalogue and sends the monthly report.
 */
@RestController
@RequestMapping("/api/radiology")
public class RadiologyController {

    private final RadiologyService service;
    private final FormFService formF;

    public RadiologyController(RadiologyService service, FormFService formF) {
        this.service = service;
        this.formF = formF;
    }

    // ------------------------------------------------------------------ catalogue and settings

    @GetMapping("/studies")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE', 'LAB_TECH')")
    public List<StudyView> studies(@RequestParam(name = "all", defaultValue = "false") boolean all) {
        return service.studies(all);
    }

    @PostMapping("/studies")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public StudyView createStudy(@Valid @RequestBody StudyRequest request) {
        return service.createStudy(request);
    }

    @PutMapping("/studies/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public StudyView updateStudy(@PathVariable UUID id, @Valid @RequestBody StudyRequest request) {
        return service.updateStudy(id, request);
    }

    @PutMapping("/studies/{id}/template")
    @PreAuthorize("hasAnyRole('ADMIN', 'DOCTOR')")
    public StudyView updateTemplate(@PathVariable UUID id, @Valid @RequestBody TemplateRequest request) {
        return service.updateTemplate(id, request);
    }

    @GetMapping("/settings")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public SettingsView settings() {
        return service.settings();
    }

    @PutMapping("/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public SettingsView saveSettings(@Valid @RequestBody SettingsRequest request) {
        return service.saveSettings(request);
    }

    // ------------------------------------------------------------------ orders and reports

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('DOCTOR', 'RECEPTIONIST', 'ADMIN')")
    public OrderResult order(@Valid @RequestBody OrderRequest request) {
        return service.order(request);
    }

    @GetMapping("/orders")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE', 'LAB_TECH')")
    public List<OrderSummary> worklist(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "patientId", required = false) UUID patientId,
            @RequestParam(name = "admissionId", required = false) UUID admissionId,
            @RequestParam(name = "consultationId", required = false) UUID consultationId) {
        return service.worklist(status, date, patientId, admissionId, consultationId);
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAnyRole('RECEPTIONIST', 'DOCTOR', 'NURSE', 'LAB_TECH')")
    public OrderDetail detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @GetMapping("/orders/{id}/print")
    @PreAuthorize("hasAnyRole('RECEPTIONIST', 'DOCTOR', 'NURSE', 'LAB_TECH')")
    public OrderDetail print(@PathVariable UUID id) {
        return service.print(id);
    }

    @PostMapping("/orders/{id}/perform")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'LAB_TECH')")
    public OrderDetail perform(@PathVariable UUID id) {
        return service.perform(id);
    }

    @PutMapping("/orders/{id}/report")
    @PreAuthorize("hasRole('DOCTOR')")
    public OrderDetail saveReport(@PathVariable UUID id, @Valid @RequestBody ReportRequest request) {
        return service.saveReport(id, request);
    }

    @PostMapping("/orders/{id}/sign")
    @PreAuthorize("hasRole('DOCTOR')")
    public OrderDetail sign(@PathVariable UUID id, @Valid @RequestBody ReportRequest request) {
        return service.sign(id, request);
    }

    @PostMapping("/orders/{id}/amend")
    @PreAuthorize("hasRole('DOCTOR')")
    public OrderDetail amend(@PathVariable UUID id, @Valid @RequestBody RadiologyService.AmendRequest request) {
        return service.amend(id, request);
    }

    // ------------------------------------------------------------------ Form F

    @GetMapping("/form-f/indications")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public List<Indication> indications() {
        return PcpndtIndications.all();
    }

    @GetMapping("/form-f/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public FormFView formF(@PathVariable UUID id) {
        return formF.get(id);
    }

    @GetMapping("/form-f/{id}/print")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public FormFView printFormF(@PathVariable UUID id) {
        return formF.print(id);
    }

    @PutMapping("/form-f/{id}/section-a")
    @PreAuthorize("hasAnyRole('RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public FormFView sectionA(@PathVariable UUID id, @Valid @RequestBody SectionA request) {
        return formF.saveSectionA(id, request);
    }

    @PostMapping("/form-f/{id}/declaration")
    @PreAuthorize("hasAnyRole('RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public FormFView declaration(@PathVariable UUID id, @Valid @RequestBody ConsentRequest request) {
        return formF.recordConsent(id, request);
    }

    @PutMapping("/form-f/{id}/section-b")
    @PreAuthorize("hasRole('DOCTOR')")
    public FormFView sectionB(@PathVariable UUID id, @Valid @RequestBody SectionB request) {
        return formF.saveSectionB(id, request);
    }

    @PostMapping("/form-f/{id}/finish")
    @PreAuthorize("hasRole('DOCTOR')")
    public FormFView finish(@PathVariable UUID id, @Valid @RequestBody FinishRequest request) {
        return formF.finish(id, request);
    }

    @PostMapping("/form-f/{id}/amend")
    @PreAuthorize("hasRole('DOCTOR')")
    public FormFView amendFormF(@PathVariable UUID id, @Valid @RequestBody AmendRequest request) {
        return formF.amend(id, request);
    }

    @GetMapping("/form-f/monthly")
    @PreAuthorize("hasAnyRole('ADMIN', 'DOCTOR')")
    public MonthlyReport monthly(@RequestParam("month") String month,
                                 @RequestParam(name = "print", defaultValue = "false") boolean print) {
        return formF.monthly(month(month), print);
    }

    @GetMapping("/form-f/monthly.csv")
    @PreAuthorize("hasAnyRole('ADMIN', 'DOCTOR')")
    public ResponseEntity<byte[]> monthlyCsv(@RequestParam("month") String month) {
        YearMonth m = month(month);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"form_f_" + m + ".csv\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(formF.monthlyCsv(m).getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/form-f/monthly-status")
    @PreAuthorize("hasAnyRole('ADMIN', 'DOCTOR')")
    public MonthlyStatus monthlyStatus() {
        return formF.status();
    }

    @PostMapping("/form-f/monthly/{month}/sent")
    @PreAuthorize("hasRole('ADMIN')")
    public MonthlyReport markSent(@PathVariable String month, @Valid @RequestBody SentRequest request) {
        return formF.markSent(month(month), request);
    }

    private static YearMonth month(String value) {
        try {
            YearMonth m = YearMonth.parse(value);
            if (m.getYear() < 2000 || m.getYear() > 2200) throw new BadRequestException("Choose a month between 2000 and 2200");
            return m;
        } catch (DateTimeParseException e) {
            throw new BadRequestException("The month is written as YYYY-MM, for example 2026-11");
        }
    }
}
