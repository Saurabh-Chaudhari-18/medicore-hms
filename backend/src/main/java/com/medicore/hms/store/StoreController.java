package com.medicore.hms.store;

import com.medicore.hms.store.StoreService.AdmissionPick;
import com.medicore.hms.store.StoreService.Alerts;
import com.medicore.hms.store.StoreService.BatchView;
import com.medicore.hms.store.StoreService.IssueRequest;
import com.medicore.hms.store.StoreService.IssueView;
import com.medicore.hms.store.StoreService.ItemLedger;
import com.medicore.hms.store.StoreService.ItemRequest;
import com.medicore.hms.store.StoreService.ItemView;
import com.medicore.hms.store.StoreService.ReceiptRequest;
import com.medicore.hms.store.StoreService.ReceiptView;
import com.medicore.hms.store.StoreService.ReturnRequest;
import com.medicore.hms.store.StoreService.SurgeryPick;
import com.medicore.hms.store.StoreService.Ward;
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
 * OT and ward consumables store. Run by the pharmacist and the admin; nurses see the stock and use what is on their
 * ward or in the theatre (issue to a patient or a surgery, ward use, returns of those). The service enforces which
 * place a nurse may issue from.
 */
@RestController
@RequestMapping("/api/store")
@PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN', 'NURSE')")
public class StoreController {

    private final StoreService service;

    public StoreController(StoreService service) {
        this.service = service;
    }

    @GetMapping("/items")
    public List<ItemView> items(@RequestParam(name = "all", defaultValue = "false") boolean all) {
        return service.items(all);
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN')")
    public ItemView addItem(@Valid @RequestBody ItemRequest request) {
        return service.saveItem(null, request);
    }

    @PutMapping("/items/{id}")
    @PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN')")
    public ItemView saveItem(@PathVariable UUID id, @Valid @RequestBody ItemRequest request) {
        return service.saveItem(id, request);
    }

    @GetMapping("/items/{id}/batches")
    public List<BatchView> batches(@PathVariable UUID id) {
        return service.batches(id);
    }

    @GetMapping("/items/{id}/ledger")
    public ItemLedger ledger(@PathVariable UUID id,
                             @RequestParam(name = "scope", defaultValue = "ALL") String scope,
                             @RequestParam(name = "wardId", required = false) UUID wardId,
                             @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.ledger(id, scope, wardId, from, to);
    }

    @PostMapping("/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN')")
    public ReceiptView receive(@Valid @RequestBody ReceiptRequest request) {
        return service.receive(request);
    }

    @PostMapping("/issues")
    @ResponseStatus(HttpStatus.CREATED)
    public IssueView issue(@Valid @RequestBody IssueRequest request) {
        return service.issue(request);
    }

    @GetMapping("/issues")
    public List<IssueView> issues(
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "admissionId", required = false) UUID admissionId,
            @RequestParam(name = "surgeryId", required = false) UUID surgeryId) {
        return service.issues(date, admissionId, surgeryId);
    }

    @GetMapping("/issues/{id}")
    public IssueView issue(@PathVariable UUID id) {
        return service.issue(id);
    }

    @PostMapping("/issues/{id}/returns")
    public IssueView returnItems(@PathVariable UUID id, @Valid @RequestBody ReturnRequest request) {
        return service.returnItems(id, request);
    }

    @GetMapping("/alerts")
    public Alerts alerts() {
        return service.alerts();
    }

    @GetMapping("/wards")
    public List<Ward> wards() {
        return service.wards();
    }

    @GetMapping("/admissions")
    public List<AdmissionPick> admissions() {
        return service.admissions();
    }

    @GetMapping("/surgeries")
    public List<SurgeryPick> surgeries() {
        return service.surgeries();
    }
}
