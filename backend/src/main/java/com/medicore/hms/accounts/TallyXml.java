package com.medicore.hms.accounts;

import com.medicore.hms.common.IndiaTime;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * The day's money as Tally vouchers (Import Data / Vouchers): a Receipt voucher for each payment received,
 * a Payment voucher for each refund. Debits carry ISDEEMEDPOSITIVE Yes and a negative amount, as Tally expects.
 * Ledger names are listed in the README; the accountant creates them in Tally once, or renames them here.
 */
final class TallyXml {

    static final String CASH = "Cash";
    static final String UPI = "UPI collections (bank)";
    static final String CARD = "Card collections (bank)";
    static final String BANK = "Bank account";
    static final String OPD = "OPD fees and services";
    static final String IPD_ADVANCE = "Inpatient deposits (advance)";
    static final String IPD_BILLS = "Inpatient bills";
    static final String PHARMACY = "Pharmacy sales";
    static final String CGST = "Output CGST";
    static final String SGST = "Output SGST";

    private TallyXml() {
    }

    static String vouchers(String company, List<ExportService.Receipt> list) {
        StringBuilder x = new StringBuilder();
        x.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<ENVELOPE>\n <HEADER>\n  <TALLYREQUEST>Import Data</TALLYREQUEST>\n </HEADER>\n")
                .append(" <BODY>\n  <IMPORTDATA>\n   <REQUESTDESC>\n    <REPORTNAME>Vouchers</REPORTNAME>\n    <STATICVARIABLES>\n")
                .append("     <SVCURRENTCOMPANY>").append(esc(company)).append("</SVCURRENTCOMPANY>\n")
                .append("    </STATICVARIABLES>\n   </REQUESTDESC>\n   <REQUESTDATA>\n");
        for (ExportService.Receipt r : list) {
            boolean refund = "IPD_REFUND".equals(r.type());
            String moneyLedger = switch (r.mode() == null ? "" : r.mode()) {
                case "CASH" -> CASH;
                case "UPI" -> UPI;
                case "CARD" -> CARD;
                default -> BANK;
            };
            String date = IndiaTime.dateOf(r.at()).format(ExportService.TALLY_DATE);
            String narration = ExportService.typeLabel(r) + (r.patient() == null ? "" : ", " + r.patient())
                    + (r.uhid() == null ? "" : " (" + r.uhid() + ")") + (r.reference() == null ? "" : ", ref. " + r.reference());
            String type = refund ? "Payment" : "Receipt";
            x.append("    <TALLYMESSAGE xmlns:UDF=\"TallyUDF\">\n")
                    .append("     <VOUCHER VCHTYPE=\"").append(type).append("\" ACTION=\"Create\">\n")
                    .append("      <DATE>").append(date).append("</DATE>\n")
                    .append("      <VOUCHERTYPENAME>").append(type).append("</VOUCHERTYPENAME>\n")
                    .append("      <VOUCHERNUMBER>").append(esc(r.number())).append("</VOUCHERNUMBER>\n")
                    .append("      <NARRATION>").append(esc(narration)).append("</NARRATION>\n");
            if (refund) {
                // Money goes out: the advance ledger is debited, cash or bank credited.
                entry(x, IPD_ADVANCE, true, r.amount());
                entry(x, moneyLedger, false, r.amount());
            } else {
                entry(x, moneyLedger, true, r.amount());
                switch (r.type()) {
                    case "OPD_PAYMENT" -> entry(x, OPD, false, r.amount());
                    case "IPD_DEPOSIT" -> entry(x, IPD_ADVANCE, false, r.amount());
                    case "IPD_PAYMENT" -> entry(x, IPD_BILLS, false, r.amount());
                    case "IPD_INSURER" -> entry(x, receivable(r.payerType()), false, r.amount());
                    case "PHARMACY_SALE" -> {
                        BigDecimal cgst = r.cgst() == null ? BigDecimal.ZERO : r.cgst();
                        BigDecimal sgst = r.sgst() == null ? BigDecimal.ZERO : r.sgst();
                        entry(x, PHARMACY, false, r.amount().subtract(cgst).subtract(sgst));
                        if (cgst.signum() > 0) entry(x, CGST, false, cgst);
                        if (sgst.signum() > 0) entry(x, SGST, false, sgst);
                    }
                    default -> entry(x, IPD_BILLS, false, r.amount());
                }
            }
            x.append("     </VOUCHER>\n    </TALLYMESSAGE>\n");
        }
        x.append("   </REQUESTDATA>\n  </IMPORTDATA>\n </BODY>\n</ENVELOPE>\n");
        return x.toString();
    }

    static String receivable(String payerType) {
        return switch (payerType == null ? "" : payerType) {
            case "PMJAY" -> "PM-JAY claims receivable";
            case "MJPJAY" -> "MJPJAY claims receivable";
            case "CORPORATE" -> "Corporate receivable";
            default -> "Insurance / TPA claims receivable";
        };
    }

    private static void entry(StringBuilder x, String ledger, boolean debit, BigDecimal amount) {
        BigDecimal a = amount.setScale(2, RoundingMode.HALF_UP);
        x.append("      <ALLLEDGERENTRIES.LIST>\n")
                .append("       <LEDGERNAME>").append(esc(ledger)).append("</LEDGERNAME>\n")
                .append("       <ISDEEMEDPOSITIVE>").append(debit ? "Yes" : "No").append("</ISDEEMEDPOSITIVE>\n")
                .append("       <AMOUNT>").append((debit ? a.negate() : a).toPlainString()).append("</AMOUNT>\n")
                .append("      </ALLLEDGERENTRIES.LIST>\n");
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&apos;");
                default -> {
                    if (c >= 0x20 || c == '\n' || c == '\t') b.append(c);
                }
            }
        }
        return b.toString();
    }
}
