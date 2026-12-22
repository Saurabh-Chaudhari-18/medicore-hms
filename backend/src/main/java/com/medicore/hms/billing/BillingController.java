package com.medicore.hms.billing;

import com.medicore.hms.billing.BillingService.AddLineRequest;
import com.medicore.hms.billing.BillingService.DecisionRequest;
import com.medicore.hms.billing.BillingService.DiscountRequest;
import com.medicore.hms.billing.BillingService.InvoiceDetail;
import com.medicore.hms.billing.BillingService.InvoiceSummary;
import com.medicore.hms.billing.BillingService.PaymentRequest;
import com.medicore.hms.common.IndiaTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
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

/** OPD billing for cashiers and admins. Discount approval is admin only. */
@RestController
@RequestMapping("/api/invoices")
@PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
public class BillingController {

    public record CreateInvoiceRequest(@NotNull UUID appointmentId) {
    }

    private final BillingService service;

    public BillingController(BillingService service) {
        this.service = service;
    }

    /** Invoices raised on a day (default today, IST), newest first. */
    @GetMapping
    public List<InvoiceSummary> list(
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.forDay(date == null ? IndiaTime.today() : date);
    }

    @GetMapping("/pending-discounts")
    @PreAuthorize("hasRole('ADMIN')")
    public List<InvoiceSummary> pendingDiscounts() {
        return service.pendingDiscounts();
    }

    @PostMapping
    public InvoiceDetail create(@Valid @RequestBody CreateInvoiceRequest request) {
        return service.createForAppointment(request.appointmentId());
    }

    @GetMapping("/{id}")
    public InvoiceDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/lines")
    public InvoiceDetail addLine(@PathVariable UUID id, @Valid @RequestBody AddLineRequest request) {
        return service.addLine(id, request);
    }

    @DeleteMapping("/{id}/lines/{lineId}")
    public InvoiceDetail removeLine(@PathVariable UUID id, @PathVariable UUID lineId) {
        return service.removeLine(id, lineId);
    }

    @PostMapping("/{id}/discount")
    public InvoiceDetail discount(@PathVariable UUID id, @Valid @RequestBody DiscountRequest request) {
        return service.requestDiscount(id, request);
    }

    @PostMapping("/{id}/discount/decision")
    @PreAuthorize("hasRole('ADMIN')")
    public InvoiceDetail decide(@PathVariable UUID id, @RequestBody DecisionRequest request) {
        return service.decideDiscount(id, request.approve());
    }

    @PostMapping("/{id}/payments")
    public InvoiceDetail pay(@PathVariable UUID id, @Valid @RequestBody PaymentRequest request) {
        return service.pay(id, request);
    }
}
