package com.medicore.hms.pharmacy;

import com.medicore.hms.pharmacy.PharmacyService.Alerts;
import com.medicore.hms.pharmacy.PharmacyService.Proposal;
import com.medicore.hms.pharmacy.PharmacyService.QueueEntry;
import com.medicore.hms.pharmacy.PharmacyService.ReceiveRequest;
import com.medicore.hms.pharmacy.PharmacyService.SaleRequest;
import com.medicore.hms.pharmacy.PharmacyService.SaleView;
import com.medicore.hms.pharmacy.PharmacyService.StockItem;
import com.medicore.hms.pharmacy.PharmacyService.TaxRateRequest;
import com.medicore.hms.pharmacy.PharmacyService.TaxRateView;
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

@RestController
@RequestMapping("/api/pharmacy")
@PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN')")
public class PharmacyController {

    private final PharmacyService service;

    public PharmacyController(PharmacyService service) {
        this.service = service;
    }

    @GetMapping("/stock")
    public List<StockItem> stock() {
        return service.stock();
    }

    @GetMapping("/alerts")
    public Alerts alerts() {
        return service.alerts();
    }

    @PostMapping("/batches")
    @ResponseStatus(HttpStatus.CREATED)
    public StockItem receive(@Valid @RequestBody ReceiveRequest request) {
        return service.receive(request);
    }

    /** Today's finalized prescriptions, the ones still to dispense first. */
    @GetMapping("/prescriptions")
    @PreAuthorize("hasRole('PHARMACIST')")
    public List<QueueEntry> queue(
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.queue(date);
    }

    @GetMapping("/prescriptions/{consultationId}")
    @PreAuthorize("hasRole('PHARMACIST')")
    public Proposal proposal(@PathVariable UUID consultationId) {
        return service.proposal(consultationId);
    }

    @PostMapping("/sales")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PHARMACIST')")
    public SaleView sell(@Valid @RequestBody SaleRequest request) {
        return service.sell(request);
    }

    @GetMapping("/sales")
    @PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN', 'CASHIER', 'NURSE', 'DOCTOR')")
    public List<SaleView> sales(
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "admissionId", required = false) UUID admissionId) {
        return service.sales(date, admissionId);
    }

    @GetMapping("/sales/{id}")
    @PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN', 'CASHIER')")
    public SaleView sale(@PathVariable UUID id) {
        return service.sale(id);
    }

    /** HSN code and GST rate of each medicine, used on counter bills. */
    @GetMapping("/tax-rates")
    public List<TaxRateView> taxRates() {
        return service.taxRates();
    }

    @PutMapping("/tax-rates/{medicineId}")
    public TaxRateView setTaxRate(@PathVariable UUID medicineId, @Valid @RequestBody TaxRateRequest request) {
        return service.setTaxRate(medicineId, request);
    }
}
