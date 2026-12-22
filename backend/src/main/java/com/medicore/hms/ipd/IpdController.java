package com.medicore.hms.ipd;

import com.medicore.hms.ipd.IpdService.AdmissionDetail;
import com.medicore.hms.ipd.IpdService.AdmissionSummary;
import com.medicore.hms.ipd.IpdService.AdmitRequest;
import com.medicore.hms.ipd.IpdService.BedStatusRequest;
import com.medicore.hms.ipd.IpdService.Board;
import com.medicore.hms.ipd.IpdService.ChargeRequest;
import com.medicore.hms.ipd.IpdService.DischargeRequest;
import com.medicore.hms.ipd.IpdService.NoteRequest;
import com.medicore.hms.ipd.IpdService.PaymentRequest;
import com.medicore.hms.ipd.IpdService.TransferRequest;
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

@RestController
@RequestMapping("/api/ipd")
@PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE', 'CASHIER')")
public class IpdController {

    private final IpdService service;

    public IpdController(IpdService service) {
        this.service = service;
    }

    @GetMapping("/board")
    public Board board() {
        return service.board();
    }

    @PutMapping("/beds/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'NURSE')")
    public void bedStatus(@PathVariable UUID id, @Valid @RequestBody BedStatusRequest request) {
        service.setBedStatus(id, request);
    }

    /** Current inpatients by default; status=DISCHARGED for the last 30 days; patientId for one patient's stays. */
    @GetMapping("/admissions")
    public List<AdmissionSummary> list(@RequestParam(name = "status", required = false) String status,
                                       @RequestParam(name = "patientId", required = false) UUID patientId) {
        return service.list(status, patientId);
    }

    @PostMapping("/admissions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR')")
    public AdmissionDetail admit(@Valid @RequestBody AdmitRequest request) {
        return service.admit(request);
    }

    @GetMapping("/admissions/{id}")
    public AdmissionDetail detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @PostMapping("/admissions/{id}/transfer")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'NURSE')")
    public AdmissionDetail transfer(@PathVariable UUID id, @Valid @RequestBody TransferRequest request) {
        return service.transfer(id, request);
    }

    @PostMapping("/admissions/{id}/notes")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public AdmissionDetail note(@PathVariable UUID id, @Valid @RequestBody NoteRequest request) {
        return service.addNote(id, request);
    }

    @PostMapping("/admissions/{id}/charges")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'NURSE')")
    public AdmissionDetail charge(@PathVariable UUID id, @Valid @RequestBody ChargeRequest request) {
        return service.addCharge(id, request);
    }

    @PostMapping("/admissions/{id}/payments")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'RECEPTIONIST')")
    public AdmissionDetail pay(@PathVariable UUID id, @Valid @RequestBody PaymentRequest request) {
        return service.recordPayment(id, request);
    }

    @PostMapping("/admissions/{id}/discharge")
    @PreAuthorize("hasRole('DOCTOR')")
    public AdmissionDetail discharge(@PathVariable UUID id, @Valid @RequestBody DischargeRequest request) {
        return service.discharge(id, request);
    }
}
