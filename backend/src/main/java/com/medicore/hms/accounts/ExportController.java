package com.medicore.hms.accounts;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.identity.CurrentUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/** Downloads for the accountant: CSV registers for a date range and Tally XML for one day. Admin and cashier only. */
@RestController
@RequestMapping("/api/exports")
@PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
public class ExportController {

    private final ExportService exports;
    private final AuditService audit;

    public ExportController(ExportService exports, AuditService audit) {
        this.exports = exports;
        this.audit = audit;
    }

    /** kind: receipts, refunds, pharmacy-gst or claims. */
    @GetMapping("/{kind}.csv")
    public ResponseEntity<byte[]> csv(@PathVariable String kind,
                                      @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        String body = switch (kind) {
            case "receipts" -> exports.receiptsCsv(from, to);
            case "refunds" -> exports.refundsCsv(from, to);
            case "pharmacy-gst" -> exports.pharmacyGstCsv(from, to);
            case "claims" -> exports.claimsCsv(from, to);
            default -> throw new com.medicore.hms.common.NotFoundException("No such export");
        };
        String name = kind + "_" + from.format(ExportService.DATE) + "_to_" + to.format(ExportService.DATE) + ".csv";
        record(kind + " " + from + " to " + to);
        return file(body, name, "text/csv;charset=UTF-8");
    }

    @GetMapping("/tally-receipts.xml")
    public ResponseEntity<byte[]> tally(@RequestParam(name = "date", required = false)
                                        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate day = date == null ? IndiaTime.today() : date;
        record("tally " + day);
        return file(exports.tallyXml(day), "tally_receipts_" + day.format(ExportService.DATE) + ".xml", "application/xml;charset=UTF-8");
    }

    private void record(String detail) {
        CurrentUser me = CurrentUser.get();
        audit.record(me.hospitalId(), me.userId(), "ACCOUNTS_EXPORTED", "EXPORT", null, detail);
    }

    private static ResponseEntity<byte[]> file(String body, String name, String type) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType(type))
                .body(body.getBytes(StandardCharsets.UTF_8));
    }
}
