package com.medicore.hms.booking;

import com.medicore.hms.booking.OnlineBookingService.Availability;
import com.medicore.hms.booking.OnlineBookingService.BookingRequest;
import com.medicore.hms.booking.OnlineBookingService.Confirmation;
import com.medicore.hms.booking.OnlineBookingService.PhoneRequest;
import com.medicore.hms.booking.OnlineBookingService.PublicHospital;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The hospital's public booking page. No sign-in: it shows only what the hospital already
 * publishes (doctors, OPD days, fees, free slots) and never returns anything about other
 * patients. A booking can be read back or cancelled only with its reference and the mobile
 * number it was made with.
 */
@RestController
@RequestMapping("/api/public/hospitals/{code}")
public class PublicBookingController {

    private static final int BOOKINGS_PER_HOUR = 6;
    private static final int LOOKUPS_PER_HOUR = 30;
    private static final int LOOKUPS_PER_PHONE_PER_HOUR = 10;

    private final OnlineBookingService service;
    private final BookingRateLimiter limiter;

    public PublicBookingController(OnlineBookingService service, BookingRateLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }

    @GetMapping
    public PublicHospital hospital(@PathVariable String code) {
        return service.hospital(code);
    }

    @GetMapping("/doctors/{doctorId}/availability")
    public Availability availability(@PathVariable String code, @PathVariable UUID doctorId) {
        return service.availability(code, doctorId);
    }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    public Confirmation book(@PathVariable String code, @Valid @RequestBody BookingRequest request,
                             HttpServletRequest http) {
        limiter.check(http, "book", BOOKINGS_PER_HOUR);
        return service.book(code, request);
    }

    @PostMapping("/bookings/{reference}/lookup")
    public Confirmation lookup(@PathVariable String code, @PathVariable String reference,
                               @Valid @RequestBody PhoneRequest request, HttpServletRequest http) {
        limiter.check(http, "lookup", LOOKUPS_PER_HOUR);
        // Guessing the reference for a known mobile number is slowed down whatever address it comes from.
        limiter.checkKey("lookup-phone", request.phone(), LOOKUPS_PER_PHONE_PER_HOUR);
        return service.lookup(code, reference, request.phone());
    }

    @PostMapping("/bookings/{reference}/cancel")
    public Confirmation cancel(@PathVariable String code, @PathVariable String reference,
                               @Valid @RequestBody PhoneRequest request, HttpServletRequest http) {
        limiter.check(http, "lookup", LOOKUPS_PER_HOUR);
        limiter.checkKey("lookup-phone", request.phone(), LOOKUPS_PER_PHONE_PER_HOUR);
        return service.cancelByPatient(code, reference, request.phone());
    }
}
