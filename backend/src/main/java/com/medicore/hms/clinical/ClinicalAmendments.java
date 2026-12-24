package com.medicore.hms.clinical;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.identity.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Corrections to finalised clinical records outside the OPD consultation (operation notes, delivery records,
 * antenatal visits, ICU chart entries). Same rule as a finalised consultation: a change needs a reason, and the
 * whole previous version is kept.
 */
@Service
public class ClinicalAmendments {

    public record AmendmentView(UUID id, String amendedByName, String reason, Instant createdAt, JsonNode previous) {
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ClinicalAmendments(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Checks the reason and returns it trimmed; throws if there is none. */
    public static String requireReason(String reason, String what) {
        String r = reason == null ? "" : reason.trim();
        if (r.isEmpty()) {
            throw new BadRequestException("This " + what + " is already recorded. Give a reason for the correction.");
        }
        return r;
    }

    /** Keeps the version being replaced. Joins the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(CurrentUser me, String entityType, UUID entityId, String reason, Object previous) {
        String body;
        try {
            body = json.writeValueAsString(previous);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not record the previous version", e);
        }
        jdbc.update("""
                INSERT INTO clinical_amendments (id, hospital_id, entity_type, entity_id, amended_by, amended_by_name,
                    reason, previous_version, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), me.hospitalId(), entityType, entityId, me.userId(),
                me.fullName() == null ? "" : me.fullName(), reason, body, Db.ts(Instant.now()));
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> list(UUID hospitalId, String entityType, UUID entityId) {
        return jdbc.query("""
                SELECT id, amended_by_name, reason, created_at, previous_version FROM clinical_amendments
                WHERE hospital_id = ? AND entity_type = ? AND entity_id = ? ORDER BY created_at DESC
                """, (rs, i) -> new AmendmentView(Db.uuid(rs, "id"), rs.getString("amended_by_name"),
                rs.getString("reason"), Db.instant(rs, "created_at"), read(rs.getString("previous_version"))),
                hospitalId, entityType, entityId);
    }

    private JsonNode read(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            return json.createObjectNode();
        }
    }
}
