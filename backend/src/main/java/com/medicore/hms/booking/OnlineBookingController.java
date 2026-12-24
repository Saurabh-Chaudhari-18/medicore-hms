package com.medicore.hms.booking;

import com.medicore.hms.booking.OnlineBookingService.ArriveRequest;
import com.medicore.hms.booking.OnlineBookingService.StaffBooking;
import com.medicore.hms.booking.OnlineBookingService.StaffCancelRequest;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.scheduling.AppointmentService.AppointmentView;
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

/** Online booking requests as reception sees them. */
@RestController
@RequestMapping("/api/online-bookings")
@PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
public class OnlineBookingController {

    private final OnlineBookingService service;

    public OnlineBookingController(OnlineBookingService service) {
        this.service = service;
    }

    @GetMapping
    public List<StaffBooking> list(
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.forDay(date == null ? IndiaTime.today() : date);
    }

    public record BookingSettings(boolean enabled) {
    }

    @GetMapping("/settings")
    public BookingSettings settings() {
        return new BookingSettings(service.onlineBookingEnabled(com.medicore.hms.identity.CurrentUser.get().hospitalId()));
    }

    @org.springframework.web.bind.annotation.PutMapping("/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public BookingSettings changeSettings(@RequestBody BookingSettings request) {
        return new BookingSettings(service.setOnlineBookingEnabled(request.enabled()));
    }

    @GetMapping("/{id}")
    public StaffBooking one(@PathVariable UUID id) {
        return service.one(id);
    }

    @PostMapping("/{id}/arrive")
    public AppointmentView arrive(@PathVariable UUID id, @Valid @RequestBody ArriveRequest request) {
        return service.arrive(id, request);
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable UUID id, @Valid @RequestBody(required = false) StaffCancelRequest request) {
        service.cancelByHospital(id, request);
    }
}
