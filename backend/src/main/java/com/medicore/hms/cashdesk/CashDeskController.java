package com.medicore.hms.cashdesk;

import com.medicore.hms.cashdesk.CashDeskService.CloseRequest;
import com.medicore.hms.cashdesk.CashDeskService.DayReport;
import com.medicore.hms.cashdesk.CashDeskService.ReopenRequest;
import com.medicore.hms.cashdesk.CashDeskService.StaffDay;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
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

/** Day-end cash report and closing. Everyone who takes money closes their own day; the admin sees all and reopens. */
@RestController
@RequestMapping("/api/cash")
@PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'RECEPTIONIST', 'PHARMACIST')")
public class CashDeskController {

    private final CashDeskService service;

    public CashDeskController(CashDeskService service) {
        this.service = service;
    }

    /** One person's day; your own unless you are the admin and pass userId. */
    @GetMapping("/day")
    public DayReport day(@RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         @RequestParam(name = "userId", required = false) UUID userId) {
        return service.day(date, userId);
    }

    @GetMapping("/overview")
    @PreAuthorize("hasRole('ADMIN')")
    public List<StaffDay> overview(@RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.overview(date);
    }

    @PostMapping("/close")
    public DayReport close(@Valid @RequestBody CloseRequest request) {
        return service.close(request);
    }

    @PostMapping("/closes/{id}/reopen")
    @PreAuthorize("hasRole('ADMIN')")
    public DayReport reopen(@PathVariable UUID id, @Valid @RequestBody ReopenRequest request) {
        return service.reopen(id, request);
    }
}
