package com.medicore.hms.pharmacy;

import com.medicore.hms.pharmacy.ControlledDrugService.CountRequest;
import com.medicore.hms.pharmacy.ControlledDrugService.CountView;
import com.medicore.hms.pharmacy.ControlledDrugService.DestructionRequest;
import com.medicore.hms.pharmacy.ControlledDrugService.H1Register;
import com.medicore.hms.pharmacy.ControlledDrugService.Ledger;
import com.medicore.hms.pharmacy.ControlledDrugService.ScheduleRequest;
import com.medicore.hms.pharmacy.ControlledDrugService.ScheduleView;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Medicine schedules and the controlled-drug registers. Pharmacist and admin only. */
@RestController
@RequestMapping("/api/pharmacy/controlled")
@PreAuthorize("hasAnyRole('PHARMACIST', 'ADMIN')")
public class ControlledDrugController {

    private final ControlledDrugService service;

    public ControlledDrugController(ControlledDrugService service) {
        this.service = service;
    }

    @GetMapping("/schedules")
    public List<ScheduleView> schedules() {
        return service.schedules();
    }

    @PutMapping("/schedules/{medicineId}")
    public ScheduleView setSchedule(@PathVariable UUID medicineId, @Valid @RequestBody ScheduleRequest request) {
        return service.setSchedule(medicineId, request);
    }

    /** Schedule H1 register for one month (YYYY-MM), built from the sales. */
    @GetMapping("/h1-register")
    public H1Register h1Register(@RequestParam(name = "month", required = false) String month) {
        return service.h1Register(month);
    }

    @GetMapping("/h1-register.csv")
    public ResponseEntity<byte[]> h1Csv(@RequestParam(name = "month", required = false) String month) {
        String body = service.h1Csv(month);
        String name = "schedule-h1-register_" + ControlledDrugService.month(month).format(ControlledDrugService.MONTH) + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body.getBytes(StandardCharsets.UTF_8));
    }

    /** Narcotics / Schedule X register of one medicine for one month. */
    @GetMapping("/ledger/{medicineId}")
    public Ledger ledger(@PathVariable UUID medicineId, @RequestParam(name = "month", required = false) String month) {
        return service.ledger(medicineId, month);
    }

    @PostMapping("/destructions")
    @ResponseStatus(HttpStatus.CREATED)
    public Ledger destroy(@Valid @RequestBody DestructionRequest request) {
        return service.destroy(request);
    }

    @PostMapping("/counts")
    @ResponseStatus(HttpStatus.CREATED)
    public CountView count(@Valid @RequestBody CountRequest request) {
        return service.count(request);
    }

    /** Called by the print pages, so each printed copy of a register is in the audit log. */
    @PostMapping("/printed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void printed(@RequestParam(name = "register") String register,
                        @RequestParam(name = "medicineId", required = false) UUID medicineId,
                        @RequestParam(name = "month", required = false) String month) {
        service.recordPrint(register, medicineId, month);
    }
}
