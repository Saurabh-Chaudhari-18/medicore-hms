package com.medicore.hms.claims;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Who pays for an admission: set at admission, changed later by reception, cashier or admin. */
@Service
public class PayerService {

    public record PayerRequest(@NotBlank @Pattern(regexp = "SELF|PMJAY|MJPJAY|INSURANCE|CORPORATE") String payerType,
                               @Size(max = 40) String cardNumber,
                               @Size(max = 150) String insurerName,
                               @Size(max = 150) String tpaName,
                               @Size(max = 150) String contactName,
                               @Pattern(regexp = "^$|[6-9][0-9]{9}|0[0-9]{9,11}", message = "Enter a 10-digit mobile or a landline with STD code")
                               String contactPhone,
                               @Size(max = 300) String notes) {
    }

    public record ClaimBrief(UUID id, String claimNumber, String status) {
    }

    public record PayerView(UUID admissionId, String payerType, String payerLabel, String cardNumber, String insurerName,
                            String tpaName, String contactName, String contactPhone, String notes, String updatedByName,
                            Instant updatedAt, ClaimBrief claim, boolean canEdit) {
    }

    static final Set<Role> EDIT_ROLES = Set.of(Role.ADMIN, Role.RECEPTIONIST, Role.CASHIER);

    private final JdbcTemplate jdbc;
    private final ClaimDrafts drafts;
    private final AuditService audit;

    public PayerService(JdbcTemplate jdbc, ClaimDrafts drafts, AuditService audit) {
        this.jdbc = jdbc;
        this.drafts = drafts;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PayerView get(UUID admissionId) {
        CurrentUser me = CurrentUser.get();
        requireAdmission(me.hospitalId(), admissionId);
        return view(me.hospitalId(), admissionId, EDIT_ROLES.contains(me.role()));
    }

    @Transactional
    public PayerView set(UUID admissionId, PayerRequest r) {
        CurrentUser me = CurrentUser.get();
        guardChange(me, admissionId, r.payerType());
        apply(me.hospitalId(), me.userId(), admissionId, r, Instant.now());
        return view(me.hospitalId(), admissionId, true);
    }

    /**
     * Saves the payer. A scheme, insurer or company payer opens a draft claim if the stay has no live claim.
     * The payer cannot change once a claim has gone to the payer; reject or settle that claim first.
     */
    @Transactional
    public void apply(UUID h, UUID userId, UUID admissionId, PayerRequest r, Instant at) {
        jdbc.queryForList("SELECT id FROM admissions WHERE id = ? AND hospital_id = ? FOR UPDATE", admissionId, h)
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Admission not found"));
        String type = r.payerType();
        String card = trim(r.cardNumber());
        String insurer = trim(r.insurerName());
        if (!Payers.SELF.equals(type) && card == null) {
            throw new BadRequestException(switch (type) {
                case Payers.INSURANCE -> "Enter the policy number";
                case Payers.CORPORATE -> "Enter the employee ID or authorisation letter number";
                default -> "Enter the patient's scheme card number";
            });
        }
        if (Payers.INSURANCE.equals(type) && insurer == null) {
            throw new BadRequestException("Enter the insurance company");
        }
        if (Payers.CORPORATE.equals(type) && insurer == null) {
            throw new BadRequestException("Enter the company that is paying");
        }
        String previous = currentType(h, admissionId);
        UUID live = drafts.liveClaim(h, admissionId);
        if (live != null && !type.equals(previous)) {
            String status = jdbc.queryForObject("SELECT status FROM claims WHERE id = ?", String.class, live);
            if (!"DRAFT".equals(status)) {
                throw new ConflictException("A " + Payers.label(previous) + " claim is already with the payer. "
                        + "Record its outcome on the claim before changing who pays.");
            }
            if (Payers.SELF.equals(type)) {
                drafts.discardDraft(h, userId, live);
            } else {
                jdbc.update("UPDATE claims SET payer_type = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                        type, Db.ts(at), live);
            }
        }
        if (Payers.SELF.equals(type)) {
            jdbc.update("DELETE FROM admission_payers WHERE admission_id = ? AND hospital_id = ?", admissionId, h);
        } else {
            jdbc.update("""
                    INSERT INTO admission_payers (admission_id, hospital_id, payer_type, card_number, insurer_name, tpa_name,
                        contact_name, contact_phone, notes, updated_by, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (admission_id) DO UPDATE SET payer_type = EXCLUDED.payer_type, card_number = EXCLUDED.card_number,
                        insurer_name = EXCLUDED.insurer_name, tpa_name = EXCLUDED.tpa_name, contact_name = EXCLUDED.contact_name,
                        contact_phone = EXCLUDED.contact_phone, notes = EXCLUDED.notes, updated_by = EXCLUDED.updated_by,
                        updated_at = EXCLUDED.updated_at
                    """, admissionId, h, type, card, insurer, Payers.isScheme(type) ? null : trim(r.tpaName()),
                    trim(r.contactName()), trim(r.contactPhone()), trim(r.notes()), userId, Db.ts(at));
            if (drafts.liveClaim(h, admissionId) == null) {
                drafts.open(h, userId, admissionId, type, at);
            }
        }
        if (!type.equals(previous) || !Payers.SELF.equals(type)) {
            audit.record(h, userId, "ADMISSION_PAYER_SET", "ADMISSION", admissionId,
                    Payers.label(type) + (card == null ? "" : ", card/policy " + card)
                            + (previous.equals(type) ? "" : " (was " + Payers.label(previous) + ")"));
        }
    }

    /**
     * Who pays decides how much of the deposit can go back to the patient, so it cannot be switched to free up
     * a refund: once money has been refunded on the stay it stays as it is, and after discharge only the admin
     * may change it.
     */
    private void guardChange(CurrentUser me, UUID admissionId, String newType) {
        UUID h = me.hospitalId();
        List<String> status = jdbc.queryForList("SELECT status FROM admissions WHERE id = ? AND hospital_id = ?",
                String.class, admissionId, h);
        if (status.isEmpty()) {
            throw new NotFoundException("Admission not found");
        }
        if (newType.equals(currentType(h, admissionId))) {
            return;
        }
        Integer refunds = jdbc.queryForObject("SELECT count(*) FROM ipd_payments WHERE admission_id = ? AND hospital_id = ? AND kind = 'REFUND'",
                Integer.class, admissionId, h);
        if (refunds != null && refunds > 0) {
            throw new ConflictException("Money has already been refunded on this stay, so who pays cannot be changed now.");
        }
        if ("DISCHARGED".equals(status.get(0)) && me.role() != Role.ADMIN) {
            throw new ConflictException("The patient has gone home. Only the hospital admin can change who pays now.");
        }
    }

    private String currentType(UUID h, UUID admissionId) {
        List<String> t = jdbc.queryForList("SELECT payer_type FROM admission_payers WHERE admission_id = ? AND hospital_id = ?",
                String.class, admissionId, h);
        return t.isEmpty() ? Payers.SELF : t.get(0);
    }

    PayerView view(UUID h, UUID admissionId, boolean canEdit) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT p.*, u.full_name AS updated_by_name FROM admission_payers p LEFT JOIN user_accounts u ON u.id = p.updated_by
                WHERE p.admission_id = ? AND p.hospital_id = ?
                """, admissionId, h);
        List<ClaimBrief> claims = jdbc.query("""
                SELECT id, claim_number, status FROM claims WHERE admission_id = ? AND hospital_id = ?
                ORDER BY (status IN ('REJECTED', 'PREAUTH_REJECTED')), created_at DESC LIMIT 1
                """, (rs, i) -> new ClaimBrief(Db.uuid(rs, "id"), rs.getString("claim_number"), rs.getString("status")),
                admissionId, h);
        ClaimBrief claim = claims.isEmpty() ? null : claims.get(0);
        if (rows.isEmpty()) {
            return new PayerView(admissionId, Payers.SELF, Payers.label(Payers.SELF), null, null, null, null, null, null,
                    null, null, claim, canEdit);
        }
        Map<String, Object> p = rows.get(0);
        String type = (String) p.get("payer_type");
        Object updated = p.get("updated_at");
        return new PayerView(admissionId, type, Payers.label(type), (String) p.get("card_number"), (String) p.get("insurer_name"),
                (String) p.get("tpa_name"), (String) p.get("contact_name"), (String) p.get("contact_phone"), (String) p.get("notes"),
                (String) p.get("updated_by_name"), updated instanceof java.sql.Timestamp t ? t.toInstant() : null, claim, canEdit);
    }

    private void requireAdmission(UUID h, UUID admissionId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM admissions WHERE id = ? AND hospital_id = ?", Integer.class, admissionId, h);
        if (n == null || n == 0) {
            throw new NotFoundException("Admission not found");
        }
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
