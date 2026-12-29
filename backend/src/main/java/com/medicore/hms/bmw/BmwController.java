package com.medicore.hms.bmw;

import com.medicore.hms.bmw.BmwService.EntryRequest;
import com.medicore.hms.bmw.BmwService.EntryView;
import com.medicore.hms.bmw.BmwService.HandoverRequest;
import com.medicore.hms.bmw.BmwService.HandoverView;
import com.medicore.hms.bmw.BmwService.MonthSummary;
import com.medicore.hms.bmw.BmwService.SettingsRequest;
import com.medicore.hms.bmw.BmwService.SettingsView;
import com.medicore.hms.bmw.BmwService.YearSummary;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import jakarta.validation.Valid;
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
import java.util.List;
import java.util.UUID;

/** Biomedical waste register. Nurses and the admin record; only the admin sees the reports and sets the details. */
@RestController
@RequestMapping("/api/bmw")
@PreAuthorize("hasAnyRole('NURSE', 'ADMIN')")
public class BmwController {

    private final BmwService service;

    public BmwController(BmwService service) {
        this.service = service;
    }

    @GetMapping("/settings")
    public SettingsView settings() {
        return service.settings();
    }

    @PutMapping("/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public SettingsView saveSettings(@Valid @RequestBody SettingsRequest request) {
        return service.saveSettings(request);
    }

    @GetMapping("/entries")
    public List<EntryView> entries(@RequestParam(name = "month", required = false) String month) {
        return service.entries(month);
    }

    @PostMapping("/entries")
    @ResponseStatus(HttpStatus.CREATED)
    public EntryView record(@Valid @RequestBody EntryRequest request) {
        return service.record(request);
    }

    /** A correction with a reason; the previous weights are kept. */
    @PutMapping("/entries/{id}")
    public EntryView amendEntry(@PathVariable UUID id, @Valid @RequestBody EntryRequest request) {
        return service.amendEntry(id, request);
    }

    @GetMapping("/entries/{id}/amendments")
    public List<AmendmentView> entryAmendments(@PathVariable UUID id) {
        return service.entryAmendments(id);
    }

    @GetMapping("/handovers")
    public List<HandoverView> handovers(@RequestParam(name = "month", required = false) String month) {
        return service.handovers(month);
    }

    @PostMapping("/handovers")
    @ResponseStatus(HttpStatus.CREATED)
    public HandoverView recordHandover(@Valid @RequestBody HandoverRequest request) {
        return service.recordHandover(request);
    }

    @PutMapping("/handovers/{id}")
    public HandoverView amendHandover(@PathVariable UUID id, @Valid @RequestBody HandoverRequest request) {
        return service.amendHandover(id, request);
    }

    @GetMapping("/handovers/{id}/amendments")
    public List<AmendmentView> handoverAmendments(@PathVariable UUID id) {
        return service.handoverAmendments(id);
    }

    @GetMapping("/monthly")
    @PreAuthorize("hasRole('ADMIN')")
    public MonthSummary monthly(@RequestParam(name = "month", required = false) String month) {
        return service.monthly(month);
    }

    @GetMapping("/annual")
    @PreAuthorize("hasRole('ADMIN')")
    public YearSummary annual(@RequestParam(name = "year") int year) {
        return service.annual(year);
    }

    @GetMapping("/monthly.csv")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<byte[]> monthlyCsv(@RequestParam(name = "month", required = false) String month) {
        return file(service.monthlyCsv(month), "biomedical-waste_" + BmwService.month(month).format(BmwService.MONTH) + ".csv");
    }

    @GetMapping("/annual.csv")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<byte[]> annualCsv(@RequestParam(name = "year") int year) {
        return file(service.annualCsv(year), "biomedical-waste_" + year + ".csv");
    }

    /** Called by the print pages, so each printed report is in the audit log. */
    @PostMapping("/printed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void printed(@RequestParam(name = "report") String report, @RequestParam(name = "period", required = false) String period) {
        service.printed(report, period);
    }

    private static ResponseEntity<byte[]> file(String body, String name) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body.getBytes(StandardCharsets.UTF_8));
    }
}
