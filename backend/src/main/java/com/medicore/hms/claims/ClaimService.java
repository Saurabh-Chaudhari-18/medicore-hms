package com.medicore.hms.claims;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.claims.ClaimCoverage.PayerShare;
import com.medicore.hms.claims.PayerService.PayerView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.ipd.IpdService;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Claims to government schemes, insurers and companies, one live claim per admission:
 * Draft, pre-authorisation submitted, approved or rejected, claim submitted, approved (with deductions)
 * or rejected, and paid. Each step is checked against the one before, kept on a timeline with who and when,
 * and the money received is recorded on the admission's bill.
 */
@Service
public class ClaimService {

    public static final Map<String, String> STATUS_LABEL = Map.of(
            "DRAFT", "Draft",
            "PREAUTH_SUBMITTED", "Pre-auth submitted",
            "PREAUTH_APPROVED", "Pre-auth approved",
            "PREAUTH_REJECTED", "Pre-auth rejected",
            "CLAIM_SUBMITTED", "Claim submitted",
            "APPROVED", "Approved",
            "PAID", "Paid",
            "REJECTED", "Rejected");

    public static final Map<String, String> DOCUMENT_LABEL = Map.of(
            "ID_CARD", "Patient's ID card (Aadhaar or other)",
            "SCHEME_CARD", "Scheme card, policy or authorisation letter",
            "DISCHARGE_SUMMARY", "Discharge summary",
            "FINAL_BILL", "Final bill with breakup",
            "INVESTIGATIONS", "Investigation reports");

    /** Where each action may start from, and where it leads. */
    private record Step(Set<String> from, String to) {
    }

    private static final Map<String, Step> STEPS = Map.of(
            "SUBMIT_PREAUTH", new Step(Set.of("DRAFT"), "PREAUTH_SUBMITTED"),
            "APPROVE_PREAUTH", new Step(Set.of("PREAUTH_SUBMITTED"), "PREAUTH_APPROVED"),
            "REJECT_PREAUTH", new Step(Set.of("PREAUTH_SUBMITTED"), "PREAUTH_REJECTED"),
            "RESUBMIT_PREAUTH", new Step(Set.of("PREAUTH_REJECTED"), "PREAUTH_SUBMITTED"),
            "SUBMIT_CLAIM", new Step(Set.of("PREAUTH_APPROVED"), "CLAIM_SUBMITTED"),
            "APPROVE_CLAIM", new Step(Set.of("CLAIM_SUBMITTED"), "APPROVED"),
            "REJECT_CLAIM", new Step(Set.of("CLAIM_SUBMITTED"), "REJECTED"),
            "RECORD_PAYMENT", new Step(Set.of("APPROVED"), "PAID"));

    private static final List<String> ACTION_ORDER = List.of("SUBMIT_PREAUTH", "APPROVE_PREAUTH", "REJECT_PREAUTH",
            "RESUBMIT_PREAUTH", "SUBMIT_CLAIM", "APPROVE_CLAIM", "REJECT_CLAIM", "RECORD_PAYMENT");

    static final Set<String> WITH_PAYER = Set.of("PREAUTH_SUBMITTED", "PREAUTH_APPROVED", "CLAIM_SUBMITTED");

    // ------------------------------------------------------------------ requests and views

    public record CreateRequest(@NotNull UUID admissionId) {
    }

    public record UpdateRequest(List<UUID> packageIds,
                                @DecimalMin("0") @DecimalMax("10000000") @Digits(integer = 10, fraction = 2) BigDecimal claimedAmount,
                                @Size(max = 60) String preauthReference) {
    }

    public record ActionRequest(@NotBlank @Pattern(regexp = "SUBMIT_PREAUTH|APPROVE_PREAUTH|REJECT_PREAUTH|RESUBMIT_PREAUTH|SUBMIT_CLAIM|APPROVE_CLAIM|REJECT_CLAIM|RECORD_PAYMENT")
                                String action,
                                @DecimalMin("0.01") @DecimalMax("10000000") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                @Size(max = 100) String reference,
                                LocalDate date,
                                @Size(max = 500) String note) {
    }

    public record DocumentRequest(boolean received) {
    }

    public record ClaimRow(UUID id, String claimNumber, UUID admissionId, String admissionNumber, String admissionStatus,
                           UUID patientId, String patientName, String uhid, String payerType, String payerLabel,
                           String payerName, String cardNumber, String status, BigDecimal claimedAmount,
                           BigDecimal preauthAmount, BigDecimal approvedAmount, BigDecimal paidAmount,
                           BigDecimal expectedAmount, Instant admittedAt, Instant dischargedAt, Instant submittedAt,
                           Integer ageDays, int documentsReceived, int documentsTotal, String packages,
                           Instant updatedAt) {
    }

    public record Totals(int count, int draft, int pendingCount, BigDecimal pendingAmount, int approvedCount,
                         BigDecimal approvedAmount, int paidCount, BigDecimal paidAmount, int rejectedCount, int over30) {
    }

    public record Board(Totals totals, List<ClaimRow> claims) {
    }

    public record PackageLine(UUID id, UUID packageId, String code, String name, BigDecimal amount) {
    }

    public record EventView(UUID id, String fromStatus, String toStatus, BigDecimal amount, String note, String byName,
                            Instant at) {
    }

    public record DocumentView(String key, String label, boolean received, String updatedByName, Instant updatedAt) {
    }

    public record ClaimDetail(ClaimRow claim, String preauthReference, BigDecimal deductionAmount, String deductionReason,
                              LocalDate paidOn, String paymentReference, String paymentReceipt, String rejectionReason,
                              Instant preauthSubmittedAt, Instant claimSubmittedAt, String doctorName, String diagnosis,
                              PayerView payer, List<PackageLine> packages, BigDecimal packageTotal,
                              List<EventView> events, List<DocumentView> documents, BigDecimal billTotal,
                              PayerShare share, List<String> actions, boolean packagesEditable,
                              boolean amountEditable) {
    }

    public record PayerLine(String payerType, String label, int open, BigDecimal outstanding) {
    }

    public record Summary(int draft, int pendingCount, BigDecimal pendingAmount, int approvedCount,
                          BigDecimal approvedAmount, int paidThisMonthCount, BigDecimal paidThisMonth, int over30,
                          Integer oldestDays, List<PayerLine> byPayer) {
    }

    private final JdbcTemplate jdbc;
    private final ClaimDrafts drafts;
    private final PayerService payers;
    private final IpdService ipd;
    private final AuditService audit;

    public ClaimService(JdbcTemplate jdbc, ClaimDrafts drafts, PayerService payers, IpdService ipd, AuditService audit) {
        this.jdbc = jdbc;
        this.drafts = drafts;
        this.payers = payers;
        this.ipd = ipd;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ board

    private static final String ROW_SQL = """
            SELECT c.id, c.claim_number, c.admission_id, a.admission_number, a.status AS admission_status, a.patient_id,
                   p.first_name || ' ' || p.last_name AS patient_name, p.uhid, c.payer_type,
                   COALESCE(ap.insurer_name, ap.tpa_name) AS payer_name, ap.card_number, c.status, c.claimed_amount,
                   c.preauth_amount, c.approved_amount, c.paid_amount, a.admitted_at, a.discharged_at,
                   COALESCE(c.claim_submitted_at, c.preauth_submitted_at) AS submitted_at, c.updated_at,
                   (SELECT count(*) FROM claim_documents d WHERE d.claim_id = c.id AND d.received) AS docs_received,
                   (SELECT count(*) FROM claim_documents d WHERE d.claim_id = c.id) AS docs_total,
                   (SELECT string_agg(cp.code, ', ' ORDER BY cp.sort_order) FROM claim_packages cp WHERE cp.claim_id = c.id) AS packages
            FROM claims c
            JOIN admissions a ON a.id = c.admission_id AND a.hospital_id = c.hospital_id
            JOIN patients p ON p.id = a.patient_id
            LEFT JOIN admission_payers ap ON ap.admission_id = c.admission_id AND ap.hospital_id = c.hospital_id
            """;

    @Transactional(readOnly = true)
    public Board board(String payer, String status, String q) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder(ROW_SQL).append(" WHERE c.hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (payer != null && !payer.isBlank()) {
            sql.append(" AND c.payer_type = ?");
            args.add(payer);
        }
        if ("OPEN".equals(status)) {
            sql.append(" AND c.status IN ('DRAFT', 'PREAUTH_SUBMITTED', 'PREAUTH_APPROVED', 'CLAIM_SUBMITTED', 'APPROVED')");
        } else if ("WITH_PAYER".equals(status)) {
            sql.append(" AND c.status IN ('PREAUTH_SUBMITTED', 'PREAUTH_APPROVED', 'CLAIM_SUBMITTED')");
        } else if ("CLOSED".equals(status)) {
            sql.append(" AND c.status IN ('PAID', 'REJECTED', 'PREAUTH_REJECTED')");
        } else if (status != null && STATUS_LABEL.containsKey(status)) {
            sql.append(" AND c.status = ?");
            args.add(status);
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(p.first_name || ' ' || p.last_name) LIKE ? ESCAPE '\\' OR lower(p.uhid) LIKE ? ESCAPE '\\'"
                    + " OR lower(c.claim_number) LIKE ? ESCAPE '\\' OR lower(ap.card_number) LIKE ? ESCAPE '\\')");
            String like = com.medicore.hms.common.Like.contains(q.trim().toLowerCase());
            args.addAll(List.of(like, like, like, like));
        }
        sql.append("""
                 ORDER BY CASE c.status WHEN 'APPROVED' THEN 0 WHEN 'CLAIM_SUBMITTED' THEN 1 WHEN 'PREAUTH_SUBMITTED' THEN 2
                     WHEN 'PREAUTH_APPROVED' THEN 3 WHEN 'DRAFT' THEN 4 WHEN 'PREAUTH_REJECTED' THEN 5 ELSE 6 END,
                     COALESCE(c.claim_submitted_at, c.preauth_submitted_at, c.created_at) LIMIT 500
                """);
        List<ClaimRow> rows = jdbc.query(sql.toString(), (rs, i) -> row(rs), args.toArray());
        // The figures at the top cover every claim of the chosen payer, whatever the status filter.
        List<ClaimRow> all = payer == null || payer.isBlank()
                ? jdbc.query(ROW_SQL + " WHERE c.hospital_id = ?", (rs, i) -> row(rs), h)
                : jdbc.query(ROW_SQL + " WHERE c.hospital_id = ? AND c.payer_type = ?", (rs, i) -> row(rs), h, payer);
        return new Board(totals(all), rows);
    }

    private static Totals totals(List<ClaimRow> rows) {
        int draft = 0, pending = 0, approved = 0, paid = 0, rejected = 0, over30 = 0;
        BigDecimal pendingAmount = BigDecimal.ZERO, approvedAmount = BigDecimal.ZERO, paidAmount = BigDecimal.ZERO;
        for (ClaimRow r : rows) {
            switch (r.status()) {
                case "DRAFT" -> draft++;
                case "PREAUTH_SUBMITTED", "PREAUTH_APPROVED", "CLAIM_SUBMITTED" -> {
                    pending++;
                    pendingAmount = pendingAmount.add(r.expectedAmount());
                }
                case "APPROVED" -> {
                    approved++;
                    approvedAmount = approvedAmount.add(r.approvedAmount());
                }
                case "PAID" -> {
                    paid++;
                    paidAmount = paidAmount.add(r.paidAmount());
                }
                default -> rejected++;
            }
            if (r.ageDays() != null && r.ageDays() > 30) over30++;
        }
        return new Totals(rows.size(), draft, pending, scale(pendingAmount), approved, scale(approvedAmount), paid,
                scale(paidAmount), rejected, over30);
    }

    private static ClaimRow row(java.sql.ResultSet rs) throws java.sql.SQLException {
        String status = rs.getString("status");
        BigDecimal claimed = Db.money(rs, "claimed_amount");
        BigDecimal preauth = rs.getBigDecimal("preauth_amount");
        BigDecimal approved = rs.getBigDecimal("approved_amount");
        BigDecimal paid = rs.getBigDecimal("paid_amount");
        BigDecimal expected = switch (status) {
            case "PREAUTH_APPROVED" -> preauth == null ? claimed : preauth;
            case "CLAIM_SUBMITTED" -> preauth == null ? claimed : preauth.min(claimed);
            case "APPROVED" -> approved;
            case "PAID" -> paid;
            case "REJECTED", "PREAUTH_REJECTED" -> BigDecimal.ZERO;
            default -> claimed;
        };
        Instant submitted = Db.instant(rs, "submitted_at");
        Integer age = submitted != null && (WITH_PAYER.contains(status) || "APPROVED".equals(status))
                ? (int) ChronoUnit.DAYS.between(IndiaTime.dateOf(submitted), IndiaTime.today()) : null;
        String type = rs.getString("payer_type");
        return new ClaimRow(Db.uuid(rs, "id"), rs.getString("claim_number"), Db.uuid(rs, "admission_id"),
                rs.getString("admission_number"), rs.getString("admission_status"), Db.uuid(rs, "patient_id"),
                rs.getString("patient_name"), rs.getString("uhid"), type, Payers.label(type), rs.getString("payer_name"),
                rs.getString("card_number"), status, claimed, scaleOrNull(preauth), scaleOrNull(approved), scaleOrNull(paid),
                scale(expected == null ? BigDecimal.ZERO : expected), Db.instant(rs, "admitted_at"),
                Db.instant(rs, "discharged_at"), submitted, age, rs.getInt("docs_received"), rs.getInt("docs_total"),
                rs.getString("packages"), Db.instant(rs, "updated_at"));
    }

    // ------------------------------------------------------------------ one claim

    @Transactional(readOnly = true)
    public ClaimDetail detail(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<ClaimRow> rows = jdbc.query(ROW_SQL + " WHERE c.id = ? AND c.hospital_id = ?", (rs, i) -> row(rs), id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Claim not found");
        }
        ClaimRow row = rows.get(0);
        Map<String, Object> c = jdbc.queryForMap("""
                SELECT c.*, ip.receipt_number AS payment_receipt, d.full_name AS doctor_name,
                       COALESCE(a.final_diagnosis, a.provisional_diagnosis, a.reason) AS diagnosis
                FROM claims c JOIN admissions a ON a.id = c.admission_id JOIN doctors d ON d.id = a.doctor_id
                LEFT JOIN ipd_payments ip ON ip.id = c.payment_id
                WHERE c.id = ? AND c.hospital_id = ?
                """, id, h);
        List<PackageLine> packages = packages(h, id);
        BigDecimal packageTotal = scale(packages.stream().map(PackageLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        List<EventView> events = jdbc.query("""
                SELECT e.id, e.from_status, e.to_status, e.amount, e.note, u.full_name, e.created_at FROM claim_events e
                LEFT JOIN user_accounts u ON u.id = e.created_by WHERE e.claim_id = ? AND e.hospital_id = ? ORDER BY e.created_at, e.id
                """, (rs, i) -> new EventView(Db.uuid(rs, "id"), rs.getString("from_status"), rs.getString("to_status"),
                scaleOrNull(rs.getBigDecimal("amount")), rs.getString("note"), rs.getString("full_name"),
                Db.instant(rs, "created_at")), id, h);
        Map<String, DocumentView> docs = new LinkedHashMap<>();
        for (String key : ClaimDrafts.DOCUMENTS) {
            docs.put(key, new DocumentView(key, DOCUMENT_LABEL.get(key), false, null, null));
        }
        jdbc.query("""
                SELECT d.doc_key, d.received, u.full_name, d.updated_at FROM claim_documents d
                LEFT JOIN user_accounts u ON u.id = d.updated_by WHERE d.claim_id = ? AND d.hospital_id = ?
                """, rs -> {
            String key = rs.getString("doc_key");
            docs.put(key, new DocumentView(key, DOCUMENT_LABEL.get(key), rs.getBoolean("received"),
                    rs.getString("full_name"), Db.instant(rs, "updated_at")));
        }, id, h);
        var bill = ipd.bill(h, row.admissionId());
        String status = row.status();
        return new ClaimDetail(row, (String) c.get("preauth_reference"), scaleOrNull((BigDecimal) c.get("deduction_amount")),
                (String) c.get("deduction_reason"), c.get("paid_on") == null ? null : ((java.sql.Date) c.get("paid_on")).toLocalDate(),
                (String) c.get("payment_reference"), (String) c.get("payment_receipt"), (String) c.get("rejection_reason"),
                toInstant(c.get("preauth_submitted_at")), toInstant(c.get("claim_submitted_at")), (String) c.get("doctor_name"),
                (String) c.get("diagnosis"), payers.view(h, row.admissionId(), PayerService.EDIT_ROLES.contains(me.role())),
                packages, packageTotal, events, new ArrayList<>(docs.values()), bill.total(),
                bill.payer().claimId() != null && bill.payer().claimId().equals(id) ? bill.payer() : null,
                actions(status, row.payerType()), Set.of("DRAFT", "PREAUTH_REJECTED").contains(status),
                Set.of("DRAFT", "PREAUTH_REJECTED", "PREAUTH_APPROVED").contains(status));
    }

    static List<String> actions(String status, String payerType) {
        List<String> out = new ArrayList<>();
        for (String a : ACTION_ORDER) {
            if (STEPS.get(a).from().contains(status)) out.add(a);
        }
        if ("DRAFT".equals(status) && Payers.CORPORATE.equals(payerType)) {
            out.add("SUBMIT_CLAIM"); // companies settle on the final bill, usually without pre-authorisation
        }
        return out;
    }

    @Transactional
    public ClaimDetail create(CreateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<String> type = jdbc.queryForList("""
                SELECT ap.payer_type FROM admissions a LEFT JOIN admission_payers ap ON ap.admission_id = a.id
                WHERE a.id = ? AND a.hospital_id = ? FOR UPDATE OF a
                """, String.class, r.admissionId(), h);
        if (type.isEmpty()) {
            throw new NotFoundException("Admission not found");
        }
        if (type.get(0) == null || Payers.SELF.equals(type.get(0))) {
            throw new BadRequestException("This patient is self pay. Set the scheme or insurer on the admission first.");
        }
        if (drafts.liveClaim(h, r.admissionId()) != null) {
            throw new ConflictException("This admission already has a claim in progress");
        }
        return detail(drafts.open(h, me.userId(), r.admissionId(), type.get(0), Instant.now()));
    }

    @Transactional
    public ClaimDetail update(UUID id, UpdateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> c = lock(h, id);
        String status = (String) c.get("status");
        String payerType = (String) c.get("payer_type");
        List<String> changes = new ArrayList<>();
        if (r.packageIds() != null) {
            if (!Set.of("DRAFT", "PREAUTH_REJECTED").contains(status)) {
                throw new ConflictException("Packages can be changed only before the pre-authorisation is submitted");
            }
            jdbc.update("DELETE FROM claim_packages WHERE claim_id = ? AND hospital_id = ?", id, h);
            int order = 0;
            for (UUID packageId : new LinkedHashSet<>(r.packageIds())) {
                List<Map<String, Object>> p = jdbc.queryForList(
                        "SELECT code, name, amount, scheme FROM scheme_packages WHERE id = ? AND hospital_id = ? AND active",
                        packageId, h);
                if (p.isEmpty()) {
                    throw new NotFoundException("Package not found");
                }
                if (!payerType.equals(p.get(0).get("scheme"))) {
                    throw new BadRequestException("Package " + p.get(0).get("code") + " is not a " + Payers.label(payerType) + " package");
                }
                jdbc.update("""
                        INSERT INTO claim_packages (id, hospital_id, claim_id, package_id, code, name, amount, sort_order)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, id, packageId, p.get(0).get("code"), p.get(0).get("name"), p.get(0).get("amount"), order++);
            }
            changes.add(order + " package(s)");
        }
        BigDecimal packageTotal = packageTotal(h, id);
        BigDecimal claimed = r.claimedAmount();
        if (claimed == null && r.packageIds() != null && Payers.isScheme(payerType)) {
            claimed = packageTotal; // a scheme pays the package rate
        }
        if (claimed != null) {
            if (!Set.of("DRAFT", "PREAUTH_REJECTED", "PREAUTH_APPROVED").contains(status)) {
                throw new ConflictException("The claimed amount cannot change once the claim is submitted");
            }
            checkClaimedAmount(h, (UUID) c.get("admission_id"), payerType, claimed, packageTotal, false);
            jdbc.update("UPDATE claims SET claimed_amount = ? WHERE id = ?", claimed.setScale(2, RoundingMode.HALF_UP), id);
            changes.add("claimed ₹" + claimed);
        }
        if (r.preauthReference() != null) {
            if (!Set.of("DRAFT", "PREAUTH_SUBMITTED", "PREAUTH_APPROVED", "PREAUTH_REJECTED").contains(status)) {
                throw new ConflictException("The pre-authorisation number cannot change once the claim is submitted");
            }
            jdbc.update("UPDATE claims SET preauth_reference = ? WHERE id = ?", blank(r.preauthReference()), id);
            changes.add("pre-auth no. " + r.preauthReference());
        }
        jdbc.update("UPDATE claims SET updated_at = ?, version = version + 1 WHERE id = ?", Db.ts(Instant.now()), id);
        audit.record(h, me.userId(), "CLAIM_CHANGED", "CLAIM", id, c.get("claim_number") + ": " + String.join(", ", changes));
        return detail(id);
    }

    @Transactional
    public ClaimDetail setDocument(UUID id, String key, DocumentRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> c = lock(h, id);
        if (!ClaimDrafts.DOCUMENTS.contains(key)) {
            throw new NotFoundException("Document not found");
        }
        if (Set.of("PAID", "REJECTED").contains(c.get("status"))) {
            throw new ConflictException("This claim is closed");
        }
        jdbc.update("""
                INSERT INTO claim_documents (claim_id, doc_key, hospital_id, received, updated_by, updated_at) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (claim_id, doc_key) DO UPDATE SET received = EXCLUDED.received, updated_by = EXCLUDED.updated_by,
                    updated_at = EXCLUDED.updated_at
                """, id, key, h, r.received(), me.userId(), Db.ts(Instant.now()));
        // The ticks decide when a claim may be sent, so each one is on the audit log.
        audit.record(h, me.userId(), r.received() ? "CLAIM_DOCUMENT_MARKED" : "CLAIM_DOCUMENT_UNMARKED", "CLAIM", id,
                c.get("claim_number") + ": " + key);
        return detail(id);
    }

    // ------------------------------------------------------------------ the status flow

    @Transactional
    public ClaimDetail act(UUID id, ActionRequest r) {
        CurrentUser me = CurrentUser.get();
        return detail(act(me.hospitalId(), me.userId(), id, r, Instant.now()));
    }

    /** Applies one step. Also used by the demo data, with a time in the past. */
    @Transactional
    public UUID act(UUID h, UUID userId, UUID id, ActionRequest r, Instant now) {
        Map<String, Object> c = lock(h, id);
        String from = (String) c.get("status");
        String payerType = (String) c.get("payer_type");
        UUID admissionId = (UUID) c.get("admission_id");
        String action = r.action();
        if (!actions(from, payerType).contains(action)) {
            throw new ConflictException("A claim that is " + STATUS_LABEL.get(from).toLowerCase() + " cannot be "
                    + verb(action) + ". Next step: " + nextStepHint(from, payerType) + ".");
        }
        String to = STEPS.get(action).to();
        BigDecimal claimed = (BigDecimal) c.get("claimed_amount");
        String note = blank(r.note());
        BigDecimal eventAmount = null;
        switch (action) {
            case "SUBMIT_PREAUTH" -> {
                if (r.amount() != null) claimed = r.amount();
                BigDecimal packageTotal = packageTotal(h, id);
                if (Payers.isScheme(payerType) && packageTotal.signum() == 0) {
                    throw new BadRequestException("Choose the package(s) before submitting the pre-authorisation");
                }
                checkClaimedAmount(h, admissionId, payerType, claimed, packageTotal, false);
                jdbc.update("UPDATE claims SET claimed_amount = ?, preauth_submitted_at = ?, preauth_reference = COALESCE(?, preauth_reference) WHERE id = ?",
                        claimed.setScale(2, RoundingMode.HALF_UP), Db.ts(now), blank(r.reference()), id);
                eventAmount = claimed;
            }
            case "APPROVE_PREAUTH" -> {
                BigDecimal amount = required(r.amount(), "Enter the amount the payer pre-authorised");
                if (amount.compareTo(claimed) > 0) {
                    throw new BadRequestException("The pre-authorised amount cannot be more than the amount asked for (₹" + scale(claimed) + ")");
                }
                jdbc.update("UPDATE claims SET preauth_amount = ?, preauth_reference = COALESCE(?, preauth_reference) WHERE id = ?",
                        amount, blank(r.reference()), id);
                eventAmount = amount;
            }
            case "REJECT_PREAUTH", "REJECT_CLAIM" -> {
                if (note == null) throw new BadRequestException("Write the reason the payer gave for rejecting");
                jdbc.update("UPDATE claims SET rejection_reason = ? WHERE id = ?", note, id);
            }
            case "RESUBMIT_PREAUTH" -> {
                if (note == null) throw new BadRequestException("Write what was added or corrected for the new request");
                if (drafts.liveClaim(h, admissionId) != null) {
                    throw new ConflictException("This admission already has another claim in progress");
                }
                jdbc.update("UPDATE claims SET rejection_reason = NULL, preauth_amount = NULL, preauth_submitted_at = ? WHERE id = ?",
                        Db.ts(now), id);
            }
            case "SUBMIT_CLAIM" -> {
                Map<String, Object> adm = jdbc.queryForMap("SELECT status FROM admissions WHERE id = ? AND hospital_id = ?", admissionId, h);
                if (!"DISCHARGED".equals(adm.get("status"))) {
                    throw new BadRequestException("Submit the claim after the patient is discharged, with the discharge summary and final bill");
                }
                Integer missing = jdbc.queryForObject("SELECT count(*) FROM claim_documents WHERE claim_id = ? AND NOT received",
                        Integer.class, id);
                if (missing != null && missing > 0) {
                    throw new BadRequestException("Tick all the documents in the checklist before submitting the claim (" + missing + " still missing)");
                }
                if (r.amount() != null) claimed = r.amount();
                checkClaimedAmount(h, admissionId, payerType, claimed, packageTotal(h, id), true);
                jdbc.update("UPDATE claims SET claimed_amount = ?, claim_submitted_at = ? WHERE id = ?",
                        claimed.setScale(2, RoundingMode.HALF_UP), Db.ts(now), id);
                eventAmount = claimed;
            }
            case "APPROVE_CLAIM" -> {
                BigDecimal amount = required(r.amount(), "Enter the amount the payer approved");
                if (amount.compareTo(claimed) > 0) {
                    throw new BadRequestException("The approved amount cannot be more than the amount claimed (₹" + scale(claimed) + ")");
                }
                BigDecimal deduction = claimed.subtract(amount);
                if (deduction.signum() > 0 && note == null) {
                    throw new BadRequestException("The payer deducted ₹" + scale(deduction) + ". Write the reason they gave.");
                }
                jdbc.update("UPDATE claims SET approved_amount = ?, deduction_amount = ?, deduction_reason = ? WHERE id = ?",
                        amount, deduction, deduction.signum() > 0 ? note : null, id);
                eventAmount = amount;
            }
            case "RECORD_PAYMENT" -> {
                BigDecimal amount = required(r.amount(), "Enter the amount received in the bank");
                BigDecimal approved = (BigDecimal) c.get("approved_amount");
                if (amount.compareTo(approved) > 0) {
                    throw new BadRequestException("The amount received cannot be more than the approved amount (₹" + scale(approved) + ")");
                }
                if (amount.compareTo(approved) < 0 && note == null) {
                    throw new BadRequestException("₹" + scale(approved.subtract(amount)) + " less than approved was received. "
                            + "Write why (for example TDS deducted).");
                }
                String reference = blank(r.reference());
                if (reference == null) throw new BadRequestException("Enter the UTR or cheque number of the payment");
                LocalDate paidOn = r.date();
                if (paidOn == null) throw new BadRequestException("Enter the date the money reached the bank");
                if (paidOn.isAfter(IndiaTime.dateOf(now))) throw new BadRequestException("The payment date cannot be in the future");
                Instant submitted = toInstant(c.get("claim_submitted_at"));
                if (submitted != null && paidOn.isBefore(IndiaTime.dateOf(submitted))) {
                    throw new BadRequestException("The payment date cannot be before the claim was submitted");
                }
                Instant receivedAt = paidOn.equals(IndiaTime.dateOf(now)) ? now : IndiaTime.startOf(paidOn).plus(Duration.ofHours(12));
                UUID paymentId = ipd.recordInsurerPayment(h, userId, admissionId, id, amount, reference, receivedAt);
                jdbc.update("UPDATE claims SET paid_amount = ?, paid_on = ?, payment_reference = ?, payment_id = ? WHERE id = ?",
                        amount, paidOn, reference, paymentId, id);
                eventAmount = amount;
                if (note == null) note = "UTR " + reference;
                else note = note + " (UTR " + reference + ")";
            }
            default -> throw new BadRequestException("Unknown step");
        }
        jdbc.update("UPDATE claims SET status = ?, updated_at = ?, version = version + 1 WHERE id = ? AND hospital_id = ?",
                to, Db.ts(now), id, h);
        jdbc.update("""
                INSERT INTO claim_events (id, hospital_id, claim_id, from_status, to_status, amount, note, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, id, from, to, eventAmount == null ? null : eventAmount.setScale(2, RoundingMode.HALF_UP),
                note, userId, Db.ts(now));
        audit.record(h, userId, "CLAIM_" + action, "CLAIM", id, c.get("claim_number") + ": " + STATUS_LABEL.get(from) + " -> "
                + STATUS_LABEL.get(to) + (eventAmount == null ? "" : " ₹" + scale(eventAmount)));
        return id;
    }

    /**
     * A scheme pays at most the package rate; an insurer or company at most the bill. The final claim, sent after
     * discharge, must be for more than nothing.
     */
    private void checkClaimedAmount(UUID h, UUID admissionId, String payerType, BigDecimal claimed, BigDecimal packageTotal,
                                    boolean finalClaim) {
        if (claimed == null || claimed.signum() <= 0) {
            throw new BadRequestException("Enter the amount to claim");
        }
        if (Payers.isScheme(payerType)) {
            if (packageTotal.signum() > 0 && claimed.compareTo(packageTotal) > 0) {
                throw new BadRequestException("A scheme pays the package rate. The claim cannot be more than ₹" + packageTotal);
            }
        } else if (finalClaim) {
            BigDecimal total = ipd.bill(h, admissionId).total();
            if (claimed.compareTo(total) > 0) {
                throw new BadRequestException("The claim cannot be more than the final bill (₹" + total + ")");
            }
        }
    }

    // ------------------------------------------------------------------ owner's summary

    @Transactional(readOnly = true)
    public Summary summary() {
        UUID h = CurrentUser.get().hospitalId();
        List<ClaimRow> rows = jdbc.query(ROW_SQL + " WHERE c.hospital_id = ?", (rs, i) -> row(rs), h);
        LocalDate monthStart = IndiaTime.today().withDayOfMonth(1);
        int draft = 0, pending = 0, approved = 0, paidCount = 0, over30 = 0;
        Integer oldest = null;
        BigDecimal pendingAmount = BigDecimal.ZERO, approvedAmount = BigDecimal.ZERO, paid = BigDecimal.ZERO;
        Map<String, int[]> openByPayer = new LinkedHashMap<>();
        Map<String, BigDecimal> outstandingByPayer = new LinkedHashMap<>();
        Map<UUID, LocalDate> paidOn = new LinkedHashMap<>();
        jdbc.query("SELECT id, paid_on FROM claims WHERE hospital_id = ? AND status = 'PAID'",
                rs -> { paidOn.put(Db.uuid(rs, "id"), Db.date(rs, "paid_on")); }, h);
        for (ClaimRow r : rows) {
            switch (r.status()) {
                case "DRAFT" -> draft++;
                case "PREAUTH_SUBMITTED", "PREAUTH_APPROVED", "CLAIM_SUBMITTED" -> {
                    pending++;
                    pendingAmount = pendingAmount.add(r.expectedAmount());
                }
                case "APPROVED" -> {
                    approved++;
                    approvedAmount = approvedAmount.add(r.approvedAmount());
                }
                case "PAID" -> {
                    LocalDate on = paidOn.get(r.id());
                    if (on != null && !on.isBefore(monthStart)) {
                        paidCount++;
                        paid = paid.add(r.paidAmount());
                    }
                }
                default -> { }
            }
            if (WITH_PAYER.contains(r.status()) || "APPROVED".equals(r.status())) {
                openByPayer.computeIfAbsent(r.payerType(), k -> new int[1])[0]++;
                outstandingByPayer.merge(r.payerType(), r.expectedAmount(), BigDecimal::add);
                if (r.ageDays() != null) {
                    if (r.ageDays() > 30) over30++;
                    oldest = oldest == null ? r.ageDays() : Math.max(oldest, r.ageDays());
                }
            }
        }
        List<PayerLine> byPayer = new ArrayList<>();
        for (String t : Payers.ALL) {
            if (openByPayer.containsKey(t)) {
                byPayer.add(new PayerLine(t, Payers.label(t), openByPayer.get(t)[0], scale(outstandingByPayer.get(t))));
            }
        }
        return new Summary(draft, pending, scale(pendingAmount), approved, scale(approvedAmount), paidCount, scale(paid),
                over30, oldest, byPayer);
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> lock(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM claims WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Claim not found");
        }
        return rows.get(0);
    }

    private List<PackageLine> packages(UUID h, UUID claimId) {
        return jdbc.query("""
                SELECT id, package_id, code, name, amount FROM claim_packages WHERE claim_id = ? AND hospital_id = ? ORDER BY sort_order
                """, (rs, i) -> new PackageLine(Db.uuid(rs, "id"), Db.uuid(rs, "package_id"), rs.getString("code"),
                rs.getString("name"), Db.money(rs, "amount")), claimId, h);
    }

    private BigDecimal packageTotal(UUID h, UUID claimId) {
        return scale(packages(h, claimId).stream().map(PackageLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static String verb(String action) {
        return switch (action) {
            case "SUBMIT_PREAUTH", "RESUBMIT_PREAUTH" -> "sent for pre-authorisation";
            case "APPROVE_PREAUTH" -> "marked pre-auth approved";
            case "REJECT_PREAUTH" -> "marked pre-auth rejected";
            case "SUBMIT_CLAIM" -> "submitted as a claim";
            case "APPROVE_CLAIM" -> "marked approved";
            case "REJECT_CLAIM" -> "marked rejected";
            default -> "marked paid";
        };
    }

    private static String nextStepHint(String status, String payerType) {
        List<String> next = actions(status, payerType);
        if (next.isEmpty()) return "none, the claim is closed";
        return String.join(" or ", next.stream().map(a -> switch (a) {
            case "SUBMIT_PREAUTH" -> "submit the pre-authorisation";
            case "APPROVE_PREAUTH" -> "record the pre-auth approval";
            case "REJECT_PREAUTH" -> "record the pre-auth rejection";
            case "RESUBMIT_PREAUTH" -> "send the pre-authorisation again";
            case "SUBMIT_CLAIM" -> "submit the claim";
            case "APPROVE_CLAIM" -> "record the approval";
            case "REJECT_CLAIM" -> "record the rejection";
            default -> "record the payment";
        }).toList());
    }

    private static BigDecimal required(BigDecimal amount, String message) {
        if (amount == null || amount.signum() <= 0) throw new BadRequestException(message);
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scale(BigDecimal v) {
        return v == null ? BigDecimal.ZERO.setScale(2) : v.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scaleOrNull(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static Instant toInstant(Object o) {
        if (o == null) return null;
        if (o instanceof java.sql.Timestamp t) return t.toInstant();
        if (o instanceof java.time.OffsetDateTime t) return t.toInstant();
        return (Instant) o;
    }
}
