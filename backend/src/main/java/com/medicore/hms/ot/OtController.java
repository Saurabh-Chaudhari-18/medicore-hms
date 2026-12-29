package com.medicore.hms.ot;

import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.ot.OtService.BookRequest;
import com.medicore.hms.ot.OtService.CancelRequest;
import com.medicore.hms.ot.OtService.ChargeUpdateRequest;
import com.medicore.hms.ot.OtService.ChecklistPhaseSpec;
import com.medicore.hms.ot.OtService.ChecklistRequest;
import com.medicore.hms.ot.OtService.ConsentRequest;
import com.medicore.hms.ot.OtService.NoteRequest;
import com.medicore.hms.ot.OtService.ProcedureRequest;
import com.medicore.hms.ot.OtService.ProcedureView;
import com.medicore.hms.ot.OtService.RoomRequest;
import com.medicore.hms.ot.OtService.RoomView;
import com.medicore.hms.ot.OtService.Schedule;
import com.medicore.hms.ot.OtService.StartRequest;
import com.medicore.hms.ot.OtService.SurgeryDetail;
import com.medicore.hms.ot.OtService.SurgerySummary;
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
 * Operation theatre. Doctors and nurses run it; reception and the admin see the schedule board. The admin keeps the
 * theatre and procedure lists and the charges. Consent, checklist and operation notes are clinical: doctors and nurses only.
 */
@RestController
@RequestMapping("/api/ot")
@PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE')")
public class OtController {

    private final OtService service;

    public OtController(OtService service) {
        this.service = service;
    }

    @GetMapping("/rooms")
    public List<RoomView> rooms(@RequestParam(name = "all", defaultValue = "false") boolean all) {
        return service.rooms(all);
    }

    @PostMapping("/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public RoomView addRoom(@Valid @RequestBody RoomRequest request) {
        return service.saveRoom(null, request);
    }

    @PutMapping("/rooms/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public RoomView updateRoom(@PathVariable UUID id, @Valid @RequestBody RoomRequest request) {
        return service.saveRoom(id, request);
    }

    @GetMapping("/procedures")
    public List<ProcedureView> procedures(@RequestParam(name = "all", defaultValue = "false") boolean all) {
        return service.procedures(all);
    }

    @PostMapping("/procedures")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ProcedureView addProcedure(@Valid @RequestBody ProcedureRequest request) {
        return service.saveProcedure(null, request);
    }

    @PutMapping("/procedures/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ProcedureView updateProcedure(@PathVariable UUID id, @Valid @RequestBody ProcedureRequest request) {
        return service.saveProcedure(id, request);
    }

    @GetMapping("/checklist")
    public List<ChecklistPhaseSpec> checklist() {
        return OtService.CHECKLIST;
    }

    /** The day's board: every theatre with its surgeries in time order. */
    @GetMapping("/schedule")
    public Schedule schedule(@RequestParam(name = "date", required = false)
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.schedule(date);
    }

    /** One patient's or one admission's surgeries; with neither, everything still to come. */
    @GetMapping("/surgeries")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public List<SurgerySummary> list(@RequestParam(name = "patientId", required = false) UUID patientId,
                                     @RequestParam(name = "admissionId", required = false) UUID admissionId) {
        return service.list(patientId, admissionId);
    }

    @PostMapping("/surgeries")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail book(@Valid @RequestBody BookRequest request) {
        return service.book(request);
    }

    @GetMapping("/surgeries/{id}")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @PutMapping("/surgeries/{id}")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail reschedule(@PathVariable UUID id, @Valid @RequestBody BookRequest request) {
        return service.reschedule(id, request);
    }

    @PostMapping("/surgeries/{id}/consent")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail consent(@PathVariable UUID id, @Valid @RequestBody ConsentRequest request) {
        return service.recordConsent(id, request);
    }

    /** Needs the signed surgery and anaesthesia consents, or the surgeon's emergency override with a reason. */
    @PostMapping("/surgeries/{id}/start")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail start(@PathVariable UUID id, @Valid @RequestBody(required = false) StartRequest request) {
        return service.start(id, request);
    }

    @PostMapping("/surgeries/{id}/checklist/{phase}")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail checklist(@PathVariable UUID id, @PathVariable String phase,
                                   @Valid @RequestBody ChecklistRequest request) {
        return service.recordChecklist(id, phase.toUpperCase(), request);
    }

    @PostMapping("/surgeries/{id}/complete")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail complete(@PathVariable UUID id) {
        return service.complete(id);
    }

    @PostMapping("/surgeries/{id}/cancel")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public SurgeryDetail cancel(@PathVariable UUID id, @Valid @RequestBody CancelRequest request) {
        return service.cancel(id, request);
    }

    @PutMapping("/surgeries/{id}/charge")
    @PreAuthorize("hasRole('ADMIN')")
    public SurgerySummary charge(@PathVariable UUID id, @Valid @RequestBody ChargeUpdateRequest request) {
        return service.updateCharge(id, request);
    }

    @PutMapping("/surgeries/{id}/note")
    @PreAuthorize("hasRole('DOCTOR')")
    public SurgeryDetail saveNote(@PathVariable UUID id, @Valid @RequestBody NoteRequest request) {
        return service.saveNote(id, request);
    }

    @PostMapping("/surgeries/{id}/note/sign")
    @PreAuthorize("hasRole('DOCTOR')")
    public SurgeryDetail signNote(@PathVariable UUID id) {
        return service.signNote(id);
    }

    @GetMapping("/surgeries/{id}/amendments")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
    public List<AmendmentView> amendments(@PathVariable UUID id) {
        return service.noteAmendments(id);
    }
}
