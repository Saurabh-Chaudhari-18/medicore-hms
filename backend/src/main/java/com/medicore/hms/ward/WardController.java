package com.medicore.hms.ward;

import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.ward.HandoverService.AmendNoteRequest;
import com.medicore.hms.ward.HandoverService.HandoverBoard;
import com.medicore.hms.ward.HandoverService.NoteRequest;
import com.medicore.hms.ward.HandoverService.NoteView;
import com.medicore.hms.ward.HandoverService.ReceiveAllRequest;
import com.medicore.hms.ward.HandoverService.TaskRequest;
import com.medicore.hms.ward.HandoverService.TaskView;
import com.medicore.hms.ward.HandoverService.WardInfo;
import com.medicore.hms.ward.HandoverService.WatchItem;
import com.medicore.hms.ward.WardSupport.ShiftSettings;
import com.medicore.hms.ward.WardSupport.ShiftSettingsRequest;
import com.medicore.hms.ward.WardVitalsService.AmendFluidRequest;
import com.medicore.hms.ward.WardVitalsService.AmendVitalsRequest;
import com.medicore.hms.ward.WardVitalsService.FluidRequest;
import com.medicore.hms.ward.WardVitalsService.ScaleRequest;
import com.medicore.hms.ward.WardVitalsService.VitalsChart;
import com.medicore.hms.ward.WardVitalsService.VitalsRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ward nursing: the vitals chart with NEWS2, intake and output per shift, and the shift handover. Nurses and doctors
 * chart vitals; the SpO2 scale is the doctor's decision; handover notes are written and received by nurses.
 */
@RestController
@RequestMapping("/api/ward")
@PreAuthorize("hasAnyRole('DOCTOR', 'NURSE')")
public class WardController {

    private final WardVitalsService vitals;
    private final HandoverService handover;
    private final WardSupport support;

    public WardController(WardVitalsService vitals, HandoverService handover, WardSupport support) {
        this.vitals = vitals;
        this.handover = handover;
        this.support = support;
    }

    // ------------------------------------------------------------------ shift times and wards

    @GetMapping("/shifts")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'ADMIN')")
    public ShiftSettings shifts() {
        return support.shiftSettings();
    }

    @PutMapping("/shifts")
    @PreAuthorize("hasRole('ADMIN')")
    public ShiftSettings saveShifts(@Valid @RequestBody ShiftSettingsRequest request) {
        return support.saveShiftSettings(request);
    }

    @GetMapping("/wards")
    @PreAuthorize("hasAnyRole('DOCTOR', 'NURSE', 'ADMIN')")
    public List<WardInfo> wards() {
        return handover.wards();
    }

    // ------------------------------------------------------------------ vitals chart

    @GetMapping("/admissions/{admissionId}/vitals")
    public VitalsChart chart(@PathVariable UUID admissionId, @RequestParam(name = "days", required = false) Integer days) {
        return vitals.chart(admissionId, days);
    }

    @PostMapping("/admissions/{admissionId}/vitals")
    public VitalsChart record(@PathVariable UUID admissionId, @Valid @RequestBody VitalsRequest request) {
        return vitals.record(admissionId, request);
    }

    @PostMapping("/vitals/{entryId}/amend")
    public VitalsChart amend(@PathVariable UUID entryId, @Valid @RequestBody AmendVitalsRequest request) {
        return vitals.amend(entryId, request);
    }

    @GetMapping("/vitals/{entryId}/amendments")
    public List<AmendmentView> vitalsAmendments(@PathVariable UUID entryId) {
        return vitals.vitalsAmendments(entryId);
    }

    @PostMapping("/admissions/{admissionId}/spo2-scale")
    @PreAuthorize("hasRole('DOCTOR')")
    public VitalsChart setScale(@PathVariable UUID admissionId, @Valid @RequestBody ScaleRequest request) {
        return vitals.setScale(admissionId, request);
    }

    @PostMapping("/admissions/{admissionId}/fluids")
    public VitalsChart recordFluids(@PathVariable UUID admissionId, @Valid @RequestBody FluidRequest request) {
        return vitals.recordFluids(admissionId, request);
    }

    @PostMapping("/fluids/{fluidId}/amend")
    public VitalsChart amendFluids(@PathVariable UUID fluidId, @Valid @RequestBody AmendFluidRequest request) {
        return vitals.amendFluids(fluidId, request);
    }

    @GetMapping("/fluids/{fluidId}/amendments")
    public List<AmendmentView> fluidAmendments(@PathVariable UUID fluidId) {
        return vitals.fluidAmendments(fluidId);
    }

    /** For the nurse's home: patients with a raised NEWS2 or overdue observations. */
    @GetMapping("/watch")
    public List<WatchItem> watch() {
        return handover.watch();
    }

    // ------------------------------------------------------------------ handover

    @GetMapping("/wards/{wardId}/handover")
    public HandoverBoard board(@PathVariable UUID wardId,
                               @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                               @RequestParam(name = "shift", required = false) String shift) {
        return handover.board(wardId, date, shift);
    }

    @PostMapping("/admissions/{admissionId}/handovers")
    @PreAuthorize("hasRole('NURSE')")
    public NoteView write(@PathVariable UUID admissionId, @Valid @RequestBody NoteRequest request) {
        return handover.write(admissionId, request);
    }

    @GetMapping("/admissions/{admissionId}/handovers")
    public List<NoteView> history(@PathVariable UUID admissionId) {
        return handover.history(admissionId);
    }

    @PostMapping("/handovers/{noteId}/receive")
    @PreAuthorize("hasRole('NURSE')")
    public NoteView receive(@PathVariable UUID noteId) {
        return handover.receive(noteId);
    }

    @PostMapping("/wards/{wardId}/handover/receive-all")
    @PreAuthorize("hasRole('NURSE')")
    public Map<String, Integer> receiveAll(@PathVariable UUID wardId, @Valid @RequestBody ReceiveAllRequest request) {
        return Map.of("received", handover.receiveAll(wardId, request));
    }

    @PostMapping("/handovers/{noteId}/amend")
    @PreAuthorize("hasRole('NURSE')")
    public NoteView amendNote(@PathVariable UUID noteId, @Valid @RequestBody AmendNoteRequest request) {
        return handover.amend(noteId, request);
    }

    @GetMapping("/handovers/{noteId}/amendments")
    public List<AmendmentView> noteAmendments(@PathVariable UUID noteId) {
        return handover.noteAmendments(noteId);
    }

    @PostMapping("/admissions/{admissionId}/tasks")
    public TaskView addTask(@PathVariable UUID admissionId, @Valid @RequestBody TaskRequest request) {
        return handover.addTask(admissionId, request);
    }

    @PostMapping("/tasks/{taskId}/done")
    public TaskView doneTask(@PathVariable UUID taskId) {
        return handover.doneTask(taskId);
    }
}
