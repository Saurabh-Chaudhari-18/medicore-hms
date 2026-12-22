package com.medicore.hms.lab;

import com.medicore.hms.lab.LabService.OrderDetail;
import com.medicore.hms.lab.LabService.OrderRequest;
import com.medicore.hms.lab.LabService.OrderSummary;
import com.medicore.hms.lab.LabService.SaveResultsRequest;
import com.medicore.hms.lab.LabService.TestView;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Lab results are clinical records: doctors, nurses and lab staff read them; the admin sees the worklist only. */
@RestController
@RequestMapping("/api/lab")
public class LabController {

    private final LabService service;

    public LabController(LabService service) {
        this.service = service;
    }

    @GetMapping("/tests")
    public List<TestView> tests() {
        return service.catalogue();
    }

    @GetMapping("/orders")
    @PreAuthorize("hasAnyRole('LAB_TECH', 'ADMIN', 'DOCTOR', 'NURSE')")
    public List<OrderSummary> orders(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "patientId", required = false) UUID patientId,
            @RequestParam(name = "admissionId", required = false) UUID admissionId) {
        return service.worklist(status, date, patientId, admissionId);
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('DOCTOR')")
    public OrderDetail order(@Valid @RequestBody OrderRequest request) {
        return service.order(request);
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAnyRole('LAB_TECH', 'DOCTOR', 'NURSE')")
    public OrderDetail detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @PostMapping("/orders/{id}/collect")
    @PreAuthorize("hasRole('LAB_TECH')")
    public OrderDetail collect(@PathVariable UUID id) {
        return service.collect(id);
    }

    @PostMapping("/orders/{id}/results")
    @PreAuthorize("hasRole('LAB_TECH')")
    public OrderDetail results(@PathVariable UUID id, @Valid @RequestBody SaveResultsRequest request) {
        return service.saveResults(id, request);
    }
}
