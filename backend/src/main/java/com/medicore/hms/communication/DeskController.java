package com.medicore.hms.communication;

import com.medicore.hms.communication.DailySummaryService.DailySummary;
import com.medicore.hms.communication.FollowUpDeskService.Desk;
import com.medicore.hms.communication.FollowUpDeskService.MarkRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reception's follow-ups and reminders desk, and the owner's daily summary. */
@RestController
public class DeskController {

    private final FollowUpDeskService desk;
    private final DailySummaryService summary;

    public DeskController(FollowUpDeskService desk, DailySummaryService summary) {
        this.desk = desk;
        this.summary = summary;
    }

    @GetMapping("/api/follow-up-desk")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public Desk desk(@RequestParam(name = "overdueDays", required = false) Integer overdueDays) {
        return desk.desk(overdueDays);
    }

    /** What happened when reception tried to reach the patient. */
    @PostMapping("/api/follow-up-desk/marks")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST')")
    public void mark(@Valid @RequestBody MarkRequest request) {
        desk.mark(request);
    }

    @GetMapping("/api/daily-summary")
    @PreAuthorize("hasRole('ADMIN')")
    public DailySummary summary() {
        return summary.summary();
    }

    @PostMapping("/api/daily-summary/send")
    @PreAuthorize("hasRole('ADMIN')")
    public WhatsAppService.SendResult send() {
        return summary.send();
    }
}
