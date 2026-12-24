package com.medicore.hms.claims;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Opens a draft claim with its document checklist. Shared by the payer screen and the claims screen. */
@Component
public class ClaimDrafts {

    public static final List<String> DOCUMENTS = List.of("ID_CARD", "SCHEME_CARD", "DISCHARGE_SUMMARY", "FINAL_BILL", "INVESTIGATIONS");

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;

    public ClaimDrafts(JdbcTemplate jdbc, CounterService counters, AuditService audit) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
    }

    /** The admission's live claim, if any (not rejected). */
    public UUID liveClaim(UUID h, UUID admissionId) {
        List<UUID> ids = jdbc.queryForList("""
                SELECT id FROM claims WHERE admission_id = ? AND hospital_id = ? AND status NOT IN ('REJECTED', 'PREAUTH_REJECTED')
                """, UUID.class, admissionId, h);
        return ids.isEmpty() ? null : ids.get(0);
    }

    @Transactional
    public UUID open(UUID h, UUID userId, UUID admissionId, String payerType, Instant at) {
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(at));
        String number = "CLM/" + fy + "/" + String.format("%05d", counters.next(h, "CLM:" + fy));
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO claims (id, hospital_id, claim_number, admission_id, payer_type, status, created_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?)
                """, id, h, number, admissionId, payerType, userId, Db.ts(at), Db.ts(at));
        for (String key : DOCUMENTS) {
            jdbc.update("INSERT INTO claim_documents (claim_id, doc_key, hospital_id, received, updated_at) VALUES (?, ?, ?, FALSE, ?)",
                    id, key, h, Db.ts(at));
        }
        jdbc.update("""
                INSERT INTO claim_events (id, hospital_id, claim_id, from_status, to_status, note, created_by, created_at)
                VALUES (?, ?, ?, NULL, 'DRAFT', ?, ?, ?)
                """, UUID.randomUUID(), h, id, "Claim opened for " + Payers.label(payerType), userId, Db.ts(at));
        audit.record(h, userId, "CLAIM_OPENED", "CLAIM", id, number + " " + payerType);
        return id;
    }

    /** A draft never left the hospital, so when the patient turns out to be self pay it is removed. */
    @Transactional
    public void discardDraft(UUID h, UUID userId, UUID claimId) {
        String number = jdbc.queryForObject("SELECT claim_number FROM claims WHERE id = ? AND hospital_id = ?", String.class, claimId, h);
        jdbc.update("DELETE FROM claim_documents WHERE claim_id = ? AND hospital_id = ?", claimId, h);
        jdbc.update("DELETE FROM claim_packages WHERE claim_id = ? AND hospital_id = ?", claimId, h);
        jdbc.update("DELETE FROM claim_events WHERE claim_id = ? AND hospital_id = ?", claimId, h);
        jdbc.update("DELETE FROM claims WHERE id = ? AND hospital_id = ? AND status = 'DRAFT'", claimId, h);
        audit.record(h, userId, "CLAIM_DRAFT_DISCARDED", "CLAIM", claimId, number + ": patient is now self pay");
    }
}
