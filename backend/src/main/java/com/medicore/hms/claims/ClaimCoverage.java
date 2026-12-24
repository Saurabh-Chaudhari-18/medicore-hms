package com.medicore.hms.claims;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Splits an inpatient bill between the payer (scheme, insurer or company) and the patient.
 * Used by the IPD bill; it reads only payer, claim and payment rows, so it never calls back into IPD.
 *
 * What the payer is expected to pay depends on how far the claim has gone: the amount claimed (an estimate)
 * while it is a draft or the pre-authorisation is pending, the pre-authorised amount once approved, and the
 * approved amount once the claim is settled. For a government scheme the patient pays nothing and any part
 * of the bill above the package is not recoverable. For insurance and corporate payers the patient pays what
 * the payer does not cover (non-payable items, deductions, co-pay).
 */
@Component
public class ClaimCoverage {

    public record PayerShare(String payerType, String payerLabel, String payerName, UUID claimId, String claimNumber,
                             String claimStatus, String basis, boolean amountFinal, BigDecimal expected,
                             BigDecimal covered, BigDecimal notRecoverable, BigDecimal patientShare,
                             BigDecimal payerPaid, BigDecimal payerBalance, BigDecimal shortPaid) {
    }

    /** Claim states in which the payer's amount is still an estimate. */
    static final Set<String> OPEN_ESTIMATE = Set.of("DRAFT", "PREAUTH_SUBMITTED", "PREAUTH_APPROVED", "CLAIM_SUBMITTED");

    private final JdbcTemplate jdbc;

    public ClaimCoverage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PayerShare share(UUID h, UUID admissionId, BigDecimal billTotal) {
        BigDecimal total = billTotal.setScale(2, RoundingMode.HALF_UP);
        List<Map<String, Object>> payer = jdbc.queryForList(
                "SELECT payer_type, insurer_name, tpa_name FROM admission_payers WHERE admission_id = ? AND hospital_id = ?",
                admissionId, h);
        String type = payer.isEmpty() ? Payers.SELF : (String) payer.get(0).get("payer_type");
        String name = payer.isEmpty() ? null : firstNonBlank((String) payer.get(0).get("insurer_name"), (String) payer.get(0).get("tpa_name"));
        BigDecimal payerPaid = jdbc.queryForObject("""
                SELECT COALESCE(sum(amount), 0) FROM ipd_payments WHERE admission_id = ? AND hospital_id = ? AND kind = 'INSURER'
                """, BigDecimal.class, admissionId, h).setScale(2, RoundingMode.HALF_UP);
        List<Map<String, Object>> claim = jdbc.queryForList("""
                SELECT id, claim_number, status, claimed_amount, preauth_amount, approved_amount, paid_amount FROM claims
                WHERE admission_id = ? AND hospital_id = ? AND status NOT IN ('REJECTED', 'PREAUTH_REJECTED')
                ORDER BY created_at DESC LIMIT 1
                """, admissionId, h);
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        if (Payers.SELF.equals(type) && claim.isEmpty()) {
            return new PayerShare(Payers.SELF, Payers.label(Payers.SELF), null, null, null, null, "NONE", true, zero, zero,
                    zero, total, payerPaid, zero, zero);
        }
        String basis = "NONE";
        BigDecimal expected = zero;
        UUID claimId = null;
        String claimNumber = null, status = null;
        BigDecimal shortPaid = zero;
        if (!claim.isEmpty()) {
            Map<String, Object> c = claim.get(0);
            claimId = (UUID) c.get("id");
            claimNumber = (String) c.get("claim_number");
            status = (String) c.get("status");
            BigDecimal claimed = money(c.get("claimed_amount"));
            switch (status) {
                case "DRAFT", "PREAUTH_SUBMITTED" -> { basis = "ESTIMATE"; expected = claimed; }
                case "PREAUTH_APPROVED", "CLAIM_SUBMITTED" -> {
                    basis = "PREAUTH";
                    expected = c.get("preauth_amount") == null ? claimed : money(c.get("preauth_amount"));
                    if ("CLAIM_SUBMITTED".equals(status) && c.get("preauth_amount") != null) {
                        // The final claim may be lower than the pre-authorisation.
                        expected = expected.min(claimed);
                    }
                }
                case "APPROVED" -> { basis = "APPROVED"; expected = money(c.get("approved_amount")); }
                case "PAID" -> {
                    basis = "PAID";
                    expected = money(c.get("approved_amount"));
                    shortPaid = expected.subtract(money(c.get("paid_amount"))).max(zero);
                }
                default -> { }
            }
        }
        // Cashless only while a claim is live; with no claim (or a rejected one) the patient pays the bill.
        boolean scheme = claimId != null && Payers.isScheme(type);
        BigDecimal covered = expected.min(total).max(zero);
        BigDecimal notRecoverable = scheme ? total.subtract(covered) : zero;
        BigDecimal patientShare = scheme ? zero : total.subtract(covered);
        BigDecimal payerBalance = "PAID".equals(status) ? zero : expected.subtract(payerPaid).max(zero);
        return new PayerShare(type, Payers.label(type), name, claimId, claimNumber, status, basis,
                status != null && !OPEN_ESTIMATE.contains(status), expected, covered, notRecoverable, patientShare,
                payerPaid, payerBalance, shortPaid);
    }

    /**
     * A refund to the patient waits until the payer's figure is firm: refunding against an estimate could leave
     * the patient owing money after going home. For an insurer or company that is when the claim is approved or
     * rejected; for a scheme (cashless) it is once the pre-authorisation is approved.
     */
    public String refundBlockedReason(UUID h, UUID admissionId) {
        List<String> type = jdbc.queryForList("SELECT payer_type FROM admission_payers WHERE admission_id = ? AND hospital_id = ?",
                String.class, admissionId, h);
        if (type.isEmpty() || Payers.SELF.equals(type.get(0))) {
            return null;
        }
        if (Payers.isScheme(type.get(0))) {
            List<String> early = jdbc.queryForList("""
                    SELECT status FROM claims WHERE admission_id = ? AND hospital_id = ? AND status IN ('DRAFT', 'PREAUTH_SUBMITTED')
                    """, String.class, admissionId, h);
            return early.isEmpty() ? null
                    : "The " + Payers.label(type.get(0)) + " pre-authorisation is not approved yet, so the patient's share may still change. "
                    + "Refund the deposit after the pre-authorisation is approved or rejected.";
        }
        List<String> open = jdbc.queryForList("""
                SELECT status FROM claims WHERE admission_id = ? AND hospital_id = ?
                  AND status IN ('DRAFT', 'PREAUTH_SUBMITTED', 'PREAUTH_APPROVED', 'CLAIM_SUBMITTED')
                """, String.class, admissionId, h);
        return open.isEmpty() ? null
                : "The " + Payers.label(type.get(0)).toLowerCase() + " claim is not settled yet, so the patient's share may still change. "
                + "Refund after the claim is approved or rejected.";
    }

    /** True if this user recorded a pre-authorisation or claim approval on the stay's claim. */
    public boolean recordedApproval(UUID h, UUID admissionId, UUID userId) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM claim_events e JOIN claims c ON c.id = e.claim_id
                WHERE c.admission_id = ? AND c.hospital_id = ? AND e.created_by = ? AND e.to_status IN ('PREAUTH_APPROVED', 'APPROVED')
                """, Integer.class, admissionId, h, userId);
        return n != null && n > 0;
    }

    private static BigDecimal money(Object o) {
        return o == null ? BigDecimal.ZERO.setScale(2) : ((BigDecimal) o).setScale(2, RoundingMode.HALF_UP);
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        return b == null || b.isBlank() ? null : b;
    }
}
