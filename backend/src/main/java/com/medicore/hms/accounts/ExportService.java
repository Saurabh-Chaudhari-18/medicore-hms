package com.medicore.hms.accounts;

import com.medicore.hms.claims.ClaimService;
import com.medicore.hms.claims.Payers;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.identity.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Files for the hospital's accountant: CSV registers that open in Excel, and the day's receipts as Tally XML.
 * Built by hand (no extra libraries). Every query is scoped to the signed-in user's hospital.
 */
@Service
public class ExportService {

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    static final DateTimeFormatter TALLY_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    static final int MAX_DAYS = 366;

    /** One money movement for the registers and Tally. Amount is positive; refunds are marked by type. */
    record Receipt(Instant at, String number, String type, String patient, String uhid, String mode, String reference,
                   BigDecimal amount, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, String payerType, String by) {
    }

    private final JdbcTemplate jdbc;

    public ExportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    static void checkRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) throw new BadRequestException("Choose the from and to dates");
        if (to.isBefore(from)) throw new BadRequestException("The to date is before the from date");
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) throw new BadRequestException("Export at most one year at a time");
    }

    // ------------------------------------------------------------------ data

    List<Receipt> receipts(UUID h, LocalDate from, LocalDate to, boolean refundsOnly) {
        Object a = Db.ts(IndiaTime.startOf(from));
        Object b = Db.ts(IndiaTime.startOf(to.plusDays(1)));
        String ipdKinds = refundsOnly ? "p.kind = 'REFUND'" : "p.kind <> 'REFUND'";
        String sql = """
                SELECT p.received_at AS at, p.receipt_number AS number, 'IPD_' || p.kind AS type,
                       pt.first_name || ' ' || pt.last_name AS patient, pt.uhid, p.mode, p.reference, p.amount,
                       NULL::numeric AS taxable, NULL::numeric AS cgst, NULL::numeric AS sgst, c.payer_type, u.full_name AS by
                FROM ipd_payments p JOIN admissions ad ON ad.id = p.admission_id JOIN patients pt ON pt.id = ad.patient_id
                LEFT JOIN claims c ON c.id = p.claim_id LEFT JOIN user_accounts u ON u.id = p.received_by
                WHERE p.hospital_id = ? AND p.received_at >= ? AND p.received_at < ?""" + " AND " + ipdKinds;
        List<Object> args = new ArrayList<>(List.of(h, a, b));
        if (!refundsOnly) {
            sql += """

                    UNION ALL
                    SELECT p.received_at, p.receipt_number, 'OPD_PAYMENT', pt.first_name || ' ' || pt.last_name, pt.uhid, p.mode,
                           p.reference, p.amount, NULL, NULL, NULL, NULL, u.full_name
                    FROM payments p JOIN invoices i ON i.id = p.invoice_id JOIN patients pt ON pt.id = i.patient_id
                    LEFT JOIN user_accounts u ON u.id = p.received_by
                    WHERE p.hospital_id = ? AND p.received_at >= ? AND p.received_at < ?
                    UNION ALL
                    SELECT s.created_at, s.sale_number, 'PHARMACY_SALE', COALESCE(pt.first_name || ' ' || pt.last_name, s.customer_name),
                           pt.uhid, s.payment_mode, s.payment_reference, s.total,
                           (SELECT sum(COALESCE(l.taxable_value, l.amount)) FROM pharmacy_sale_lines l WHERE l.sale_id = s.id),
                           (SELECT COALESCE(sum(l.cgst), 0) FROM pharmacy_sale_lines l WHERE l.sale_id = s.id),
                           (SELECT COALESCE(sum(l.sgst), 0) FROM pharmacy_sale_lines l WHERE l.sale_id = s.id),
                           NULL, u.full_name
                    FROM pharmacy_sales s LEFT JOIN patients pt ON pt.id = s.patient_id LEFT JOIN user_accounts u ON u.id = s.created_by
                    WHERE s.hospital_id = ? AND s.payment_mode IS NOT NULL AND s.created_at >= ? AND s.created_at < ?""";
            args.addAll(List.of(h, a, b, h, a, b));
        }
        sql += "\nORDER BY 1, 2";
        return jdbc.query(sql, (rs, i) -> new Receipt(Db.instant(rs, "at"), rs.getString("number"), rs.getString("type"),
                rs.getString("patient"), rs.getString("uhid"), rs.getString("mode"), rs.getString("reference"),
                Db.money(rs, "amount"), rs.getBigDecimal("taxable"), rs.getBigDecimal("cgst"), rs.getBigDecimal("sgst"),
                rs.getString("payer_type"), rs.getString("by")), args.toArray());
    }

    // ------------------------------------------------------------------ CSV files

    @Transactional(readOnly = true)
    public String receiptsCsv(LocalDate from, LocalDate to) {
        checkRange(from, to);
        Csv csv = new Csv("Date", "Time", "Receipt / bill no.", "Type", "Patient or customer", "UHID", "Mode", "Reference",
                "Amount (Rs)", "Taxable value (Rs)", "CGST (Rs)", "SGST (Rs)", "Received by");
        BigDecimal total = BigDecimal.ZERO;
        for (Receipt r : receipts(CurrentUser.get().hospitalId(), from, to, false)) {
            csv.row(date(r.at()), time(r.at()), r.number(), typeLabel(r), r.patient(), r.uhid(), modeLabel(r.mode()), r.reference(),
                    r.amount(), r.taxable(), r.cgst(), r.sgst(), r.by());
            total = total.add(r.amount());
        }
        csv.row("Total", null, null, null, null, null, null, null, total, null, null, null, null);
        return csv.toString();
    }

    @Transactional(readOnly = true)
    public String refundsCsv(LocalDate from, LocalDate to) {
        checkRange(from, to);
        Csv csv = new Csv("Date", "Time", "Receipt no.", "Patient", "UHID", "Mode", "Reference", "Amount refunded (Rs)", "Paid out by");
        BigDecimal total = BigDecimal.ZERO;
        for (Receipt r : receipts(CurrentUser.get().hospitalId(), from, to, true)) {
            csv.row(date(r.at()), time(r.at()), r.number(), r.patient(), r.uhid(), modeLabel(r.mode()), r.reference(), r.amount(), r.by());
            total = total.add(r.amount());
        }
        csv.row("Total", null, null, null, null, null, null, total, null);
        return csv.toString();
    }

    /** Counter sales only: medicines issued to inpatients are part of the treatment bill and carry no separate GST. */
    @Transactional(readOnly = true)
    public String pharmacyGstCsv(LocalDate from, LocalDate to) {
        checkRange(from, to);
        UUID h = CurrentUser.get().hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT COALESCE(l.hsn_code, '') AS hsn, COALESCE(l.gst_rate, 0) AS gst_rate, sum(l.quantity) AS qty,
                       sum(COALESCE(l.taxable_value, l.amount)) AS taxable, sum(COALESCE(l.cgst, 0)) AS cgst,
                       sum(COALESCE(l.sgst, 0)) AS sgst, sum(l.amount) AS total, count(DISTINCT s.id) AS bills
                FROM pharmacy_sale_lines l JOIN pharmacy_sales s ON s.id = l.sale_id
                WHERE s.hospital_id = ? AND NOT s.charged_to_admission AND s.created_at >= ? AND s.created_at < ?
                GROUP BY 1, 2 ORDER BY 2, 1
                """, h, Db.ts(IndiaTime.startOf(from)), Db.ts(IndiaTime.startOf(to.plusDays(1))));
        Csv csv = new Csv("GST rate (%)", "HSN code", "Bills", "Quantity", "Taxable value (Rs)", "CGST (Rs)", "SGST (Rs)",
                "Total tax (Rs)", "Value incl. GST (Rs)");
        BigDecimal[] sum = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        BigDecimal rateTaxable = BigDecimal.ZERO, rateCgst = BigDecimal.ZERO, rateSgst = BigDecimal.ZERO, rateTotal = BigDecimal.ZERO;
        BigDecimal currentRate = null;
        for (Map<String, Object> r : rows) {
            BigDecimal rate = ((BigDecimal) r.get("gst_rate")).setScale(0, RoundingMode.HALF_UP);
            if (currentRate != null && rate.compareTo(currentRate) != 0) {
                csv.row(currentRate + "% subtotal", null, null, null, rateTaxable, rateCgst, rateSgst, rateCgst.add(rateSgst), rateTotal);
                rateTaxable = rateCgst = rateSgst = rateTotal = BigDecimal.ZERO;
            }
            currentRate = rate;
            BigDecimal taxable = (BigDecimal) r.get("taxable"), cgst = (BigDecimal) r.get("cgst"), sgst = (BigDecimal) r.get("sgst"),
                    total = (BigDecimal) r.get("total");
            csv.row(rate, r.get("hsn"), r.get("bills"), r.get("qty"), taxable, cgst, sgst, cgst.add(sgst), total);
            rateTaxable = rateTaxable.add(taxable);
            rateCgst = rateCgst.add(cgst);
            rateSgst = rateSgst.add(sgst);
            rateTotal = rateTotal.add(total);
            sum[0] = sum[0].add(taxable);
            sum[1] = sum[1].add(cgst);
            sum[2] = sum[2].add(sgst);
            sum[3] = sum[3].add(total);
        }
        if (currentRate != null) {
            csv.row(currentRate + "% subtotal", null, null, null, rateTaxable, rateCgst, rateSgst, rateCgst.add(rateSgst), rateTotal);
        }
        csv.row("Total", null, null, null, sum[0], sum[1], sum[2], sum[1].add(sum[2]), sum[3]);
        return csv.toString();
    }

    /** Claims opened in the period, or still open, with where each stands. */
    @Transactional(readOnly = true)
    public String claimsCsv(LocalDate from, LocalDate to) {
        checkRange(from, to);
        UUID h = CurrentUser.get().hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT c.claim_number, c.payer_type, c.status, ap.insurer_name, ap.tpa_name, ap.card_number, a.admission_number,
                       p.first_name || ' ' || p.last_name AS patient, p.uhid, a.admitted_at, a.discharged_at,
                       (SELECT string_agg(cp.code, ' + ' ORDER BY cp.sort_order) FROM claim_packages cp WHERE cp.claim_id = c.id) AS packages,
                       c.claimed_amount, c.preauth_reference, c.preauth_amount, c.approved_amount, c.deduction_amount, c.deduction_reason,
                       c.paid_amount, c.paid_on, c.payment_reference, c.rejection_reason, c.preauth_submitted_at, c.claim_submitted_at
                FROM claims c JOIN admissions a ON a.id = c.admission_id JOIN patients p ON p.id = a.patient_id
                LEFT JOIN admission_payers ap ON ap.admission_id = c.admission_id
                WHERE c.hospital_id = ? AND (c.created_at >= ? AND c.created_at < ?
                   OR c.status NOT IN ('PAID', 'REJECTED', 'PREAUTH_REJECTED')
                   OR (c.paid_on >= ? AND c.paid_on <= ?))
                ORDER BY c.claim_number
                """, h, Db.ts(IndiaTime.startOf(from)), Db.ts(IndiaTime.startOf(to.plusDays(1))), from, to);
        Csv csv = new Csv("Claim no.", "Payer", "Insurer / company", "TPA", "Card or policy no.", "Status", "Admission no.", "Patient",
                "UHID", "Admitted", "Discharged", "Packages", "Pre-auth sent", "Pre-auth no.", "Pre-auth amount (Rs)", "Claim sent",
                "Claimed (Rs)", "Approved (Rs)", "Deduction (Rs)", "Deduction reason", "Paid (Rs)", "Paid on", "UTR",
                "Days since sent", "Rejection reason");
        for (Map<String, Object> r : rows) {
            Instant sent = ts(r.get("claim_submitted_at"));
            Instant pre = ts(r.get("preauth_submitted_at"));
            Instant since = sent != null ? sent : pre;
            String status = (String) r.get("status");
            boolean open = !List.of("PAID", "REJECTED", "PREAUTH_REJECTED", "DRAFT").contains(status);
            csv.row(r.get("claim_number"), Payers.label((String) r.get("payer_type")), r.get("insurer_name"), r.get("tpa_name"),
                    r.get("card_number"), ClaimService.STATUS_LABEL.get(status), r.get("admission_number"), r.get("patient"), r.get("uhid"),
                    date(ts(r.get("admitted_at"))), date(ts(r.get("discharged_at"))), r.get("packages"), date(pre), r.get("preauth_reference"),
                    r.get("preauth_amount"), date(sent), r.get("claimed_amount"), r.get("approved_amount"), r.get("deduction_amount"),
                    r.get("deduction_reason"), r.get("paid_amount"),
                    r.get("paid_on") == null ? null : ((java.sql.Date) r.get("paid_on")).toLocalDate().format(DATE),
                    r.get("payment_reference"),
                    open && since != null ? ChronoUnit.DAYS.between(IndiaTime.dateOf(since), IndiaTime.today()) : null,
                    r.get("rejection_reason"));
        }
        return csv.toString();
    }

    // ------------------------------------------------------------------ Tally

    @Transactional(readOnly = true)
    public String tallyXml(LocalDate day) {
        UUID h = CurrentUser.get().hospitalId();
        String company = jdbc.queryForObject("SELECT name FROM hospitals WHERE id = ?", String.class, h);
        List<Receipt> list = new ArrayList<>(receipts(h, day, day, false));
        list.addAll(receipts(h, day, day, true));
        return TallyXml.vouchers(company, list);
    }

    // ------------------------------------------------------------------ helpers

    static String typeLabel(Receipt r) {
        return switch (r.type()) {
            case "OPD_PAYMENT" -> "OPD bill";
            case "IPD_DEPOSIT" -> "IPD deposit";
            case "IPD_PAYMENT" -> "IPD bill payment";
            case "IPD_REFUND" -> "IPD refund";
            case "IPD_INSURER" -> "Claim settlement, " + Payers.label(r.payerType() == null ? "INSURANCE" : r.payerType());
            case "PHARMACY_SALE" -> "Pharmacy counter sale";
            default -> r.type();
        };
    }

    static String modeLabel(String mode) {
        if (mode == null) return null;
        return switch (mode) {
            case "CASH" -> "Cash";
            case "UPI" -> "UPI";
            case "CARD" -> "Card";
            case "BANK" -> "Bank transfer";
            default -> mode;
        };
    }

    static String date(Instant i) {
        return i == null ? null : IndiaTime.dateOf(i).format(DATE);
    }

    static String time(Instant i) {
        return i == null ? null : i.atZone(IndiaTime.ZONE).format(TIME);
    }

    private static Instant ts(Object o) {
        if (o == null) return null;
        if (o instanceof java.sql.Timestamp t) return t.toInstant();
        if (o instanceof java.time.OffsetDateTime t) return t.toInstant();
        return (Instant) o;
    }
}
