package com.medicore.hms.scheduling;

import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.scheduling.AppointmentService.AppointmentView;
import com.medicore.hms.scheduling.AppointmentService.CancelRequest;
import com.medicore.hms.scheduling.AppointmentService.CreateAppointmentRequest;
import com.medicore.hms.scheduling.AppointmentService.RescheduleRequest;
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

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private final AppointmentService service;

    public AppointmentController(AppointmentService service) {
        this.service = service;
    }

    /**
     * The day's queue (date defaults to today in IST), optionally for one doctor, or only the signed-in
     * doctor's (mine=true). With patientId, that patient's visit history instead.
     */
    // Lab and pharmacy work from their own lists; the OPD queue and visit history with phone numbers are not theirs.
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE', 'CASHIER')")
    public List<AppointmentView> list(
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "doctorId", required = false) UUID doctorId,
            @RequestParam(name = "mine", defaultValue = "false") boolean mine,
            @RequestParam(name = "patientId", required = false) UUID patientId) {
        if (patientId != null) {
            return service.forPatient(patientId);
        }
        return service.forDay(date == null ? IndiaTime.today() : date, doctorId, mine);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public AppointmentView create(@Valid @RequestBody CreateAppointmentRequest request) {
        return service.create(request);
    }

    @PostMapping("/{id}/check-in")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public AppointmentView checkIn(@PathVariable UUID id) {
        return service.checkIn(id);
    }

    @PostMapping("/{id}/reschedule")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public AppointmentView reschedule(@PathVariable UUID id, @Valid @RequestBody RescheduleRequest request) {
        return service.reschedule(id, request);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public AppointmentView cancel(@PathVariable UUID id, @Valid @RequestBody(required = false) CancelRequest request) {
        return service.cancel(id, request);
    }
}
