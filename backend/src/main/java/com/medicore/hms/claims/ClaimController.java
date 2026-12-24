package com.medicore.hms.claims;

import com.medicore.hms.claims.ClaimService.ActionRequest;
import com.medicore.hms.claims.ClaimService.Board;
import com.medicore.hms.claims.ClaimService.ClaimDetail;
import com.medicore.hms.claims.ClaimService.CreateRequest;
import com.medicore.hms.claims.ClaimService.DocumentRequest;
import com.medicore.hms.claims.ClaimService.Summary;
import com.medicore.hms.claims.ClaimService.UpdateRequest;
import com.medicore.hms.claims.PackageService.PackageRequest;
import com.medicore.hms.claims.PackageService.PackageView;
import com.medicore.hms.claims.PayerService.PayerRequest;
import com.medicore.hms.claims.PayerService.PayerView;
import jakarta.validation.Valid;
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

import java.util.List;
import java.util.UUID;

/** Payers on admissions, the package list and claims. Front office and accounts: admin, cashier, reception. */
@RestController
@RequestMapping("/api/claims")
@PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'RECEPTIONIST')")
public class ClaimController {

    private final ClaimService claims;
    private final PayerService payers;
    private final PackageService packages;

    public ClaimController(ClaimService claims, PayerService payers, PackageService packages) {
        this.claims = claims;
        this.payers = payers;
        this.packages = packages;
    }

    /** status: one claim status, or OPEN, WITH_PAYER, CLOSED. */
    @GetMapping
    public Board board(@RequestParam(name = "payer", required = false) String payer,
                       @RequestParam(name = "status", required = false) String status,
                       @RequestParam(name = "q", required = false) String q) {
        return claims.board(payer, status, q);
    }

    /** Figures for the owner's dashboard card. */
    @GetMapping("/summary")
    public Summary summary() {
        return claims.summary();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ClaimDetail create(@Valid @RequestBody CreateRequest request) {
        return claims.create(request);
    }

    @GetMapping("/{id}")
    public ClaimDetail detail(@PathVariable UUID id) {
        return claims.detail(id);
    }

    @PutMapping("/{id}")
    public ClaimDetail update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest request) {
        return claims.update(id, request);
    }

    @PostMapping("/{id}/actions")
    public ClaimDetail act(@PathVariable UUID id, @Valid @RequestBody ActionRequest request) {
        return claims.act(id, request);
    }

    @PutMapping("/{id}/documents/{key}")
    public ClaimDetail document(@PathVariable UUID id, @PathVariable String key, @RequestBody DocumentRequest request) {
        return claims.setDocument(id, key, request);
    }

    // ------------------------------------------------------------------ payer on an admission

    @GetMapping("/admissions/{admissionId}/payer")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
    public PayerView payer(@PathVariable UUID admissionId) {
        return payers.get(admissionId);
    }

    @PutMapping("/admissions/{admissionId}/payer")
    public PayerView setPayer(@PathVariable UUID admissionId, @Valid @RequestBody PayerRequest request) {
        return payers.set(admissionId, request);
    }

    // ------------------------------------------------------------------ packages

    @GetMapping("/packages")
    public List<PackageView> packages(@RequestParam(name = "scheme", required = false) String scheme,
                                      @RequestParam(name = "all", defaultValue = "false") boolean all) {
        return packages.list(scheme, all);
    }

    @PostMapping("/packages")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public PackageView addPackage(@Valid @RequestBody PackageRequest request) {
        return packages.create(request);
    }

    @PutMapping("/packages/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public PackageView updatePackage(@PathVariable UUID id, @Valid @RequestBody PackageRequest request) {
        return packages.update(id, request);
    }
}
