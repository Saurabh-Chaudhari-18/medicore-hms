package com.medicore.hms.legal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;

/**
 * Consent forms. The admin keeps the wording (English and Marathi); every edit is a new version, and every consent
 * keeps the text it was made with. Staff make a consent for a patient (optionally for an admission or a booked
 * surgery), print it, and once it is signed on paper record who signed, the staff witness and the time. A signed
 * consent is locked: it can only be withdrawn, with a reason. Every step is audited.
 *
 * <p>Clinical consents (surgery, anaesthesia, high-risk, blood, DAMA, refusal) are made and recorded by doctors and
 * nurses, who explain them; reception and the admin also handle the general admission consent.
 */
@Service
public class ConsentService {

    private static final java.util.regex.Pattern BLANK = java.util.regex.Pattern.compile("\\{\\{([a-zA-Z]+)}}");
    private static final String EMPTY_LINE = "____________________";

    // ------------------------------------------------------------------ requests

    public record ConsentRequest(@NotNull UUID patientId, UUID admissionId, UUID surgeryId,
                                 @NotBlank @Pattern(regexp = "GENERAL|SURGERY|ANAESTHESIA|HIGH_RISK|BLOOD_TRANSFUSION|DAMA|REFUSAL") String kind,
                                 @NotBlank @Pattern(regexp = "en|mr") String language,
                                 @Size(max = 20) Map<@NotBlank @Size(max = 40) String, @Size(max = 2000) String> fields) {
    }

    public record ConsentUpdateRequest(@NotBlank @Pattern(regexp = "en|mr") String language,
                                       @Size(max = 20) Map<@NotBlank @Size(max = 40) String, @Size(max = 2000) String> fields) {
    }

    public record SignedRequest(@NotBlank @Size(max = 150) String signerName,
                                @NotBlank @Size(max = 40) String signerRelationship,
                                @NotNull UUID witnessUserId, @NotNull Instant signedAt,
                                @Size(max = 150) String interpreterName) {
    }

    public record WithdrawRequest(@NotBlank @Size(max = 500) String reason) {
    }

    public record TemplateRequest(@NotBlank @Size(max = 200) String titleEn, @NotBlank @Size(max = 200) String titleMr,
                                  @NotBlank @Size(max = 20000) String bodyEn, @NotBlank @Size(max = 20000) String bodyMr,
                                  @Size(max = 300) String changeNote) {
    }

    // ------------------------------------------------------------------ views

    public record TemplateView(UUID id, String kind, String kindLabel, int version, String titleEn, String titleMr,
                               String bodyEn, String bodyMr, List<String> blanks, String changeNote,
                               String createdByName, Instant createdAt, int consentsMade) {
    }

    public record ConsentSummary(UUID id, String consentNumber, String kind, String kindLabel, String title,
                                 String language, String status, UUID patientId, String patientName, String uhid,
                                 UUID admissionId, String admissionNumber, UUID surgeryId, String surgeryNumber,
                                 int templateVersion, Instant createdAt, String createdByName, Instant signedAt,
                                 String signerName, String signerRelationship, Instant withdrawnAt,
                                 String withdrawnReason, int printCount) {
    }

    public record ConsentDetail(ConsentSummary consent, String body, Map<String, String> fields, int age, String gender,
                                String patientLanguage, boolean interpreterNeeded, String witnessName,
                                String interpreterName, String signedRecordedByName, Instant signedRecordedAt,
                                String withdrawnByName, Instant firstPrintedAt, boolean canRecord, boolean canWithdraw,
                                List<String> blanks) {
    }

    public record ConsentBrief(UUID id, String consentNumber, String status, String signerName, Instant signedAt) {
    }

    /** Where a surgery stands on consent: the theatre needs a signed surgery and a signed anaesthesia consent. */
    public record SurgeryConsentGate(ConsentBrief surgeryConsent, ConsentBrief anaesthesiaConsent, boolean ready) {
    }

    public record Witness(UUID id, String fullName, String role) {
    }

    public record FieldSpec(String key, String label) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final ObjectMapper json;

    public ConsentService(JdbcTemplate jdbc, CounterService counters, AuditService audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.json = json;
    }

    // ------------------------------------------------------------------ templates

    /** The current version of every form, creating the built-in wording the first time. */
    @Transactional
    public List<TemplateView> templates() {
        UUID h = CurrentUser.get().hospitalId();
        ensureDefaults(h);
        return jdbc.query(TEMPLATE_SQL + """
                 WHERE t.hospital_id = ? AND t.version = (SELECT max(version) FROM consent_templates x
                       WHERE x.hospital_id = t.hospital_id AND x.kind = t.kind)
                """, (rs, i) -> template(rs), h).stream()
                .sorted((a, b) -> ConsentTexts.KINDS.indexOf(a.kind()) - ConsentTexts.KINDS.indexOf(b.kind())).toList();
    }

    @Transactional
    public List<TemplateView> versions(String kind) {
        UUID h = CurrentUser.get().hospitalId();
        requireKind(kind);
        ensureDefaults(h);
        return jdbc.query(TEMPLATE_SQL + " WHERE t.hospital_id = ? AND t.kind = ? ORDER BY t.version DESC",
                (rs, i) -> template(rs), h, kind);
    }

    /** Saves new wording as the next version. Consents already made keep their own text. */
    @Transactional
    public TemplateView saveTemplate(String kind, TemplateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireKind(kind);
        ensureDefaults(h);
        checkBlanks(r.bodyEn(), "English");
        checkBlanks(r.bodyMr(), "Marathi");
        counters.lock("consent-template:" + h + ":" + kind);
        Map<String, Object> current = jdbc.queryForMap("""
                SELECT version, title_en, title_mr, body_en, body_mr FROM consent_templates WHERE hospital_id = ? AND kind = ?
                ORDER BY version DESC LIMIT 1
                """, h, kind);
        if (r.titleEn().trim().equals(current.get("title_en")) && r.titleMr().trim().equals(current.get("title_mr"))
                && normalise(r.bodyEn()).equals(current.get("body_en")) && normalise(r.bodyMr()).equals(current.get("body_mr"))) {
            throw new BadRequestException("The wording is the same as the current version");
        }
        int version = (Integer) current.get("version") + 1;
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO consent_templates (id, hospital_id, kind, version, title_en, title_mr, body_en, body_mr,
                    change_note, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, kind, version, r.titleEn().trim(), r.titleMr().trim(), normalise(r.bodyEn()),
                normalise(r.bodyMr()), MlcService.clean(r.changeNote()), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "CONSENT_TEMPLATE_UPDATED", "CONSENT_TEMPLATE", id,
                ConsentTexts.KIND_LABELS.get(kind) + ", version " + version
                        + (r.changeNote() == null || r.changeNote().isBlank() ? "" : ": " + MlcService.shorten(r.changeNote().trim(), 300)));
        return jdbc.queryForObject(TEMPLATE_SQL + " WHERE t.id = ?", (rs, i) -> template(rs), id);
    }

    /** Built-in wording as version 1, for a hospital that has none yet. Safe to call at any time. */
    @Transactional
    public void ensureDefaults(UUID h) {
        Integer have = jdbc.queryForObject("SELECT count(DISTINCT kind) FROM consent_templates WHERE hospital_id = ?", Integer.class, h);
        if (have != null && have == ConsentTexts.KINDS.size()) return;
        for (String kind : ConsentTexts.KINDS) {
            ConsentTexts.Text t = ConsentTexts.defaults(kind);
            jdbc.update("""
                    INSERT INTO consent_templates (id, hospital_id, kind, version, title_en, title_mr, body_en, body_mr, change_note)
                    VALUES (?, ?, ?, 1, ?, ?, ?, ?, 'Built-in wording') ON CONFLICT (hospital_id, kind, version) DO NOTHING
                    """, UUID.randomUUID(), h, kind, t.titleEn(), t.titleMr(), t.bodyEn(), t.bodyMr());
        }
    }

    // ------------------------------------------------------------------ making a consent

    /** Suggested values for the blanks, from the patient, the admission and the surgery. */
    @Transactional(readOnly = true)
    public Map<String, String> prefill(UUID patientId, UUID admissionId, UUID surgeryId, String kind, String language) {
        UUID h = CurrentUser.get().hospitalId();
        requireKind(kind);
        boolean mr = "mr".equals(language);
        List<Map<String, Object>> p = jdbc.queryForList("""
                SELECT first_name || ' ' || last_name AS name, date_of_birth, emergency_contact_name FROM patients
                WHERE id = ? AND hospital_id = ?
                """, patientId, h);
        if (p.isEmpty()) throw new NotFoundException("Patient not found");
        Map<String, String> f = new LinkedHashMap<>();
        int age = Db.ageOn(((java.sql.Date) p.get(0).get("date_of_birth")).toLocalDate(), IndiaTime.today());
        if (age >= 18) {
            f.put("guardianName", (String) p.get(0).get("name"));
            f.put("guardianRelationship", mr ? "स्वतः" : "Self");
        } else if (p.get(0).get("emergency_contact_name") != null) {
            f.put("guardianName", (String) p.get(0).get("emergency_contact_name"));
        }
        if (admissionId != null) {
            List<Map<String, Object>> a = jdbc.queryForList("""
                    SELECT a.provisional_diagnosis, a.reason, d.full_name FROM admissions a JOIN doctors d ON d.id = a.doctor_id
                    WHERE a.id = ? AND a.hospital_id = ? AND a.patient_id = ?
                    """, admissionId, h, patientId);
            if (!a.isEmpty()) {
                Object dx = a.get(0).get("provisional_diagnosis");
                f.put("diagnosis", (String) (dx != null ? dx : a.get(0).get("reason")));
                f.put("doctorName", (String) a.get(0).get("full_name"));
            }
        }
        if (surgeryId != null) {
            List<Map<String, Object>> s = jdbc.queryForList("""
                    SELECT s.planned_procedure, s.pre_op_diagnosis, s.anaesthetist_name, s.anaesthesia_type, d.full_name
                    FROM surgeries s JOIN doctors d ON d.id = s.surgeon_id WHERE s.id = ? AND s.hospital_id = ? AND s.patient_id = ?
                    """, surgeryId, h, patientId);
            if (!s.isEmpty()) {
                Map<String, Object> x = s.get(0);
                f.put("procedure", (String) x.get("planned_procedure"));
                if (x.get("pre_op_diagnosis") != null) f.put("diagnosis", (String) x.get("pre_op_diagnosis"));
                f.put("surgeon", (String) x.get("full_name"));
                if (x.get("anaesthetist_name") != null) f.put("anaesthetist", (String) x.get("anaesthetist_name"));
                String type = (String) x.get("anaesthesia_type");
                f.put("anaesthesiaType", mr ? ConsentTexts.ANAESTHESIA_MR.getOrDefault(type, type) : anaesthesiaEn(type));
                f.put("doctorName", "ANAESTHESIA".equals(kind) && x.get("anaesthetist_name") != null
                        ? (String) x.get("anaesthetist_name") : (String) x.get("full_name"));
            }
        }
        f.put("date", IndiaTime.today().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
        return f;
    }

    @Transactional
    public ConsentDetail prepare(ConsentRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireMaker(me, r.kind());
        ensureDefaults(h);
        List<Map<String, Object>> patient = jdbc.queryForList("SELECT id FROM patients WHERE id = ? AND hospital_id = ?", r.patientId(), h);
        if (patient.isEmpty()) throw new NotFoundException("Patient not found");
        UUID admissionId = r.admissionId();
        if (r.surgeryId() != null) {
            if (!ConsentTexts.SURGERY_KINDS.contains(r.kind())) {
                throw new BadRequestException("Only surgery, anaesthesia, high-risk and blood consents belong to a surgery");
            }
            List<Map<String, Object>> s = jdbc.queryForList(
                    "SELECT patient_id, admission_id, status FROM surgeries WHERE id = ? AND hospital_id = ?", r.surgeryId(), h);
            if (s.isEmpty()) throw new NotFoundException("Surgery not found");
            if (!r.patientId().equals(s.get(0).get("patient_id"))) throw new BadRequestException("This surgery is for another patient");
            if ("CANCELLED".equals(s.get(0).get("status")) || "COMPLETED".equals(s.get(0).get("status"))) {
                throw new BadRequestException("This surgery is " + String.valueOf(s.get(0).get("status")).toLowerCase()
                        + ". Consent is taken before the operation.");
            }
            if (admissionId == null) admissionId = (UUID) s.get(0).get("admission_id");
        }
        if (admissionId != null) {
            List<UUID> a = jdbc.queryForList("SELECT patient_id FROM admissions WHERE id = ? AND hospital_id = ?", UUID.class, admissionId, h);
            if (a.isEmpty()) throw new NotFoundException("Admission not found");
            if (!a.get(0).equals(r.patientId())) throw new BadRequestException("This admission belongs to another patient");
        }
        Map<String, Object> t = jdbc.queryForMap("""
                SELECT * FROM consent_templates WHERE hospital_id = ? AND kind = ? ORDER BY version DESC LIMIT 1
                """, h, r.kind());
        Map<String, String> fields = cleanFields(r.fields());
        String fy = IndiaTime.financialYear(IndiaTime.today());
        String number = "CF/" + fy + "/" + String.format("%05d", counters.next(h, "CONSENT:" + fy));
        UUID id = UUID.randomUUID();
        boolean mr = "mr".equals(r.language());
        jdbc.update("""
                INSERT INTO patient_consents (id, hospital_id, consent_number, patient_id, admission_id, surgery_id, template_id,
                    kind, template_version, language, title, body, fields, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, r.patientId(), admissionId, r.surgeryId(), t.get("id"), r.kind(), t.get("version"),
                r.language(), mr ? t.get("title_mr") : t.get("title_en"),
                render(h, r.patientId(), (String) (mr ? t.get("body_mr") : t.get("body_en")), fields, mr), toJson(fields),
                me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "CONSENT_PREPARED", "CONSENT", id, number + " " + ConsentTexts.KIND_LABELS.get(r.kind())
                + " (" + (mr ? "Marathi" : "English") + ", version " + t.get("version") + ")");
        return detail(h, me, id);
    }

    /** Changes the blanks or the language of a consent not yet signed, with the same template version. */
    @Transactional
    public ConsentDetail update(UUID id, ConsentUpdateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> c = lock(h, id);
        requireMaker(me, (String) c.get("kind"));
        if (!"PREPARED".equals(c.get("status"))) {
            throw new ConflictException("This consent is " + String.valueOf(c.get("status")).toLowerCase()
                    + " and locked. Withdraw it with a reason and make a new one if something must change.");
        }
        Map<String, Object> t = jdbc.queryForMap("SELECT * FROM consent_templates WHERE id = ?", c.get("template_id"));
        Map<String, String> fields = cleanFields(r.fields());
        boolean mr = "mr".equals(r.language());
        jdbc.update("""
                UPDATE patient_consents SET language = ?, title = ?, body = ?, fields = ?, updated_at = ?
                WHERE id = ? AND hospital_id = ?
                """, r.language(), mr ? t.get("title_mr") : t.get("title_en"),
                render(h, (UUID) c.get("patient_id"), (String) (mr ? t.get("body_mr") : t.get("body_en")), fields, mr),
                toJson(fields), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "CONSENT_UPDATED", "CONSENT", id, (String) c.get("consent_number"));
        return detail(h, me, id);
    }

    /** Staff record the paper form as signed. From then on it is locked. */
    @Transactional
    public ConsentDetail recordSigned(UUID id, SignedRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> c = lock(h, id);
        requireMaker(me, (String) c.get("kind"));
        if ("SIGNED".equals(c.get("status"))) throw new ConflictException("This consent is already recorded as signed");
        if (!"PREPARED".equals(c.get("status"))) throw new ConflictException("This consent was withdrawn. Make a new one.");
        if (c.get("first_printed_at") == null) {
            throw new BadRequestException("Print the form first: the patient or guardian signs the printed form");
        }
        if (r.signedAt().isAfter(Instant.now().plusSeconds(300))) {
            throw new BadRequestException("The time of signing cannot be in the future");
        }
        Instant prepared = ((java.sql.Timestamp) c.get("created_at")).toInstant();
        if (r.signedAt().isBefore(prepared.minusSeconds(60))) {
            throw new BadRequestException("The form was signed after it was prepared. Check the time of signing.");
        }
        List<Map<String, Object>> w = jdbc.queryForList(
                "SELECT full_name FROM user_accounts WHERE id = ? AND hospital_id = ? AND active", r.witnessUserId(), h);
        if (w.isEmpty()) throw new BadRequestException("Choose the witness from the hospital's staff");
        boolean interpreter = interpreterNeeded(h, (UUID) c.get("patient_id"), (String) c.get("language"));
        String interpreterName = MlcService.clean(r.interpreterName());
        if (interpreter && interpreterName == null) {
            throw new BadRequestException("The form is not in the patient's language. Write the name of the person who explained it (interpreter).");
        }
        jdbc.update("""
                UPDATE patient_consents SET status = 'SIGNED', signer_name = ?, signer_relationship = ?, witness_user_id = ?,
                    witness_name = ?, interpreter_name = ?, signed_at = ?, signed_recorded_by = ?, signed_recorded_at = ?,
                    updated_at = ?
                WHERE id = ? AND hospital_id = ?
                """, r.signerName().trim(), r.signerRelationship().trim(), r.witnessUserId(), w.get(0).get("full_name"),
                interpreterName, Db.ts(r.signedAt()), me.userId(), Db.ts(Instant.now()), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "CONSENT_SIGNED_RECORDED", "CONSENT", id, c.get("consent_number") + " signed by "
                + r.signerName().trim() + " (" + r.signerRelationship().trim() + "), witness " + w.get(0).get("full_name"));
        return detail(h, me, id);
    }

    /** A consent is never deleted or changed after signing; it can be withdrawn, with a reason. */
    @Transactional
    public ConsentDetail withdraw(UUID id, WithdrawRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> c = lock(h, id);
        if (me.role() == Role.RECEPTIONIST && !"GENERAL".equals(c.get("kind"))) {
            throw new AccessDeniedException("A doctor or nurse withdraws a clinical consent");
        }
        if ("WITHDRAWN".equals(c.get("status"))) throw new ConflictException("This consent is already withdrawn");
        if (c.get("surgery_id") != null && "SIGNED".equals(c.get("status"))) {
            String status = jdbc.queryForObject("SELECT status FROM surgeries WHERE id = ?", String.class, c.get("surgery_id"));
            if ("IN_THEATRE".equals(status) || "COMPLETED".equals(status)) {
                throw new BadRequestException("The patient has already gone into theatre on this consent. It stays on record.");
            }
        }
        jdbc.update("""
                UPDATE patient_consents SET status = 'WITHDRAWN', withdrawn_reason = ?, withdrawn_by = ?, withdrawn_at = ?, updated_at = ?
                WHERE id = ? AND hospital_id = ?
                """, r.reason().trim(), me.userId(), Db.ts(Instant.now()), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "CONSENT_WITHDRAWN", "CONSENT", id, c.get("consent_number")
                + ("SIGNED".equals(c.get("status")) ? " (was signed)" : " (not signed)") + ": " + MlcService.shorten(r.reason().trim(), 400));
        return detail(h, me, id);
    }

    // ------------------------------------------------------------------ reading

    @Transactional
    public ConsentDetail view(UUID id) {
        CurrentUser me = CurrentUser.get();
        ConsentDetail d = detail(me.hospitalId(), me, id);
        audit.record(me.hospitalId(), me.userId(), "CONSENT_VIEWED", "CONSENT", id, d.consent().consentNumber());
        return d;
    }

    @Transactional
    public ConsentDetail print(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> c = lock(h, id);
        jdbc.update("""
                UPDATE patient_consents SET print_count = print_count + 1, first_printed_at = COALESCE(first_printed_at, ?)
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "CONSENT_PRINTED", "CONSENT", id, c.get("consent_number") + ", copy "
                + ((Integer) c.get("print_count") + 1) + ("PREPARED".equals(c.get("status")) ? " for signing" : " (" + c.get("status") + ")"));
        return detail(h, me, id);
    }

    @Transactional(readOnly = true)
    public List<ConsentSummary> list(UUID patientId, UUID admissionId, UUID surgeryId) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder(SUMMARY_SQL).append(" WHERE c.hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (surgeryId != null) {
            sql.append(" AND c.surgery_id = ?");
            args.add(surgeryId);
        } else if (admissionId != null) {
            sql.append(" AND (c.admission_id = ? OR c.surgery_id IN (SELECT id FROM surgeries WHERE admission_id = ?))");
            args.add(admissionId);
            args.add(admissionId);
        } else if (patientId != null) {
            sql.append(" AND c.patient_id = ?");
            args.add(patientId);
        } else {
            throw new BadRequestException("Give a patient, an admission or a surgery");
        }
        sql.append(" ORDER BY c.created_at DESC LIMIT 200");
        return jdbc.query(sql.toString(), (rs, i) -> summary(rs), args.toArray());
    }

    /** Active staff who can witness a signature. */
    @Transactional(readOnly = true)
    public List<Witness> witnesses() {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("SELECT id, full_name, role FROM user_accounts WHERE hospital_id = ? AND active ORDER BY full_name",
                (rs, i) -> new Witness(Db.uuid(rs, "id"), rs.getString("full_name"), rs.getString("role")), h);
    }

    public List<FieldSpec> fieldSpecs() {
        return ConsentTexts.FIELD_LABELS.entrySet().stream().map(e -> new FieldSpec(e.getKey(), e.getValue())).toList();
    }

    /** For the operation theatre: the signed (not withdrawn) surgery and anaesthesia consents of a surgery. */
    @Transactional(readOnly = true)
    public SurgeryConsentGate surgeryGate(UUID h, UUID surgeryId) {
        ConsentBrief surgery = null;
        ConsentBrief anaesthesia = null;
        for (Map<String, Object> c : jdbc.queryForList("""
                SELECT id, consent_number, kind, status, signer_name, signed_at FROM patient_consents
                WHERE hospital_id = ? AND surgery_id = ? AND kind IN ('SURGERY', 'ANAESTHESIA') AND status <> 'WITHDRAWN'
                ORDER BY (status = 'SIGNED') DESC, created_at DESC
                """, h, surgeryId)) {
            ConsentBrief b = new ConsentBrief((UUID) c.get("id"), (String) c.get("consent_number"), (String) c.get("status"),
                    (String) c.get("signer_name"), c.get("signed_at") == null ? null : ((java.sql.Timestamp) c.get("signed_at")).toInstant());
            if ("SURGERY".equals(c.get("kind")) && surgery == null) surgery = b;
            if ("ANAESTHESIA".equals(c.get("kind")) && anaesthesia == null) anaesthesia = b;
        }
        boolean ready = surgery != null && "SIGNED".equals(surgery.status()) && anaesthesia != null && "SIGNED".equals(anaesthesia.status());
        return new SurgeryConsentGate(surgery, anaesthesia, ready);
    }

    private ConsentDetail detail(UUID h, CurrentUser me, UUID id) {
        List<ConsentSummary> found = jdbc.query(SUMMARY_SQL + " WHERE c.id = ? AND c.hospital_id = ?", (rs, i) -> summary(rs), id, h);
        if (found.isEmpty()) throw new NotFoundException("Consent not found");
        ConsentSummary s = found.get(0);
        Map<String, Object> c = jdbc.queryForMap("""
                SELECT c.body, c.fields, c.witness_name, c.interpreter_name, c.signed_recorded_at, c.first_printed_at,
                       ru.full_name AS recorded_by_name, wu.full_name AS withdrawn_by_name,
                       p.date_of_birth, p.gender, p.preferred_language, t.body_en AS template_en, t.body_mr AS template_mr
                FROM patient_consents c JOIN patients p ON p.id = c.patient_id JOIN consent_templates t ON t.id = c.template_id
                LEFT JOIN user_accounts ru ON ru.id = c.signed_recorded_by
                LEFT JOIN user_accounts wu ON wu.id = c.withdrawn_by
                WHERE c.id = ? AND c.hospital_id = ?
                """, id, h);
        boolean clinicalRole = me.role() == Role.DOCTOR || me.role() == Role.NURSE;
        boolean mayHandle = clinicalRole || "GENERAL".equals(s.kind());
        String patientLanguage = (String) c.get("preferred_language");
        return new ConsentDetail(s, (String) c.get("body"), readFields((String) c.get("fields")),
                Db.ageOn(((java.sql.Date) c.get("date_of_birth")).toLocalDate(), IndiaTime.today()), (String) c.get("gender"),
                patientLanguage, !s.language().equals(patientLanguage), (String) c.get("witness_name"),
                (String) c.get("interpreter_name"), (String) c.get("recorded_by_name"), ts(c.get("signed_recorded_at")),
                (String) c.get("withdrawn_by_name"), ts(c.get("first_printed_at")),
                mayHandle && "PREPARED".equals(s.status()),
                !"WITHDRAWN".equals(s.status()) && (clinicalRole || me.role() == Role.ADMIN || "GENERAL".equals(s.kind())),
                blanksOf((String) c.get("template_en"), (String) c.get("template_mr")));
    }

    // ------------------------------------------------------------------ helpers

    private static final String TEMPLATE_SQL = """
            SELECT t.*, u.full_name AS created_by_name,
                   (SELECT count(*) FROM patient_consents c WHERE c.template_id = t.id) AS consents_made
            FROM consent_templates t LEFT JOIN user_accounts u ON u.id = t.created_by
            """;

    private static List<String> blanksOf(String... bodies) {
        Set<String> blanks = new LinkedHashSet<>();
        for (String body : bodies) {
            Matcher m = BLANK.matcher(body);
            while (m.find()) if (ConsentTexts.FIELD_LABELS.containsKey(m.group(1))) blanks.add(m.group(1));
        }
        return List.copyOf(blanks);
    }

    private static TemplateView template(java.sql.ResultSet rs) throws java.sql.SQLException {
        String kind = rs.getString("kind");
        List<String> blanks = blanksOf(rs.getString("body_en"), rs.getString("body_mr"));
        return new TemplateView(Db.uuid(rs, "id"), kind, ConsentTexts.KIND_LABELS.get(kind), rs.getInt("version"),
                rs.getString("title_en"), rs.getString("title_mr"), rs.getString("body_en"), rs.getString("body_mr"),
                blanks, rs.getString("change_note"), rs.getString("created_by_name"),
                Db.instant(rs, "created_at"), rs.getInt("consents_made"));
    }

    private static final String SUMMARY_SQL = """
            SELECT c.id, c.consent_number, c.kind, c.title, c.language, c.status, c.patient_id,
                   p.first_name || ' ' || p.last_name AS patient_name, p.uhid, c.admission_id, a.admission_number,
                   c.surgery_id, s.surgery_number, c.template_version, c.created_at, cu.full_name AS created_by_name,
                   c.signed_at, c.signer_name, c.signer_relationship, c.withdrawn_at, c.withdrawn_reason, c.print_count
            FROM patient_consents c
            JOIN patients p ON p.id = c.patient_id
            LEFT JOIN admissions a ON a.id = c.admission_id
            LEFT JOIN surgeries s ON s.id = c.surgery_id
            LEFT JOIN user_accounts cu ON cu.id = c.created_by
            """;

    private static ConsentSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        String kind = rs.getString("kind");
        return new ConsentSummary(Db.uuid(rs, "id"), rs.getString("consent_number"), kind, ConsentTexts.KIND_LABELS.get(kind),
                rs.getString("title"), rs.getString("language"), rs.getString("status"), Db.uuid(rs, "patient_id"),
                rs.getString("patient_name"), rs.getString("uhid"), Db.uuid(rs, "admission_id"),
                rs.getString("admission_number"), Db.uuid(rs, "surgery_id"), rs.getString("surgery_number"),
                rs.getInt("template_version"), Db.instant(rs, "created_at"), rs.getString("created_by_name"),
                Db.instant(rs, "signed_at"), rs.getString("signer_name"), rs.getString("signer_relationship"),
                Db.instant(rs, "withdrawn_at"), rs.getString("withdrawn_reason"), rs.getInt("print_count"));
    }

    private static void requireKind(String kind) {
        if (!ConsentTexts.KINDS.contains(kind)) throw new NotFoundException("Unknown consent form");
    }

    private static void requireMaker(CurrentUser me, String kind) {
        if (ConsentTexts.CLINICAL_KINDS.contains(kind) && me.role() != Role.DOCTOR && me.role() != Role.NURSE) {
            throw new AccessDeniedException("A doctor or nurse makes and records this consent, after explaining it");
        }
    }

    private static void checkBlanks(String body, String language) {
        Matcher m = BLANK.matcher(body);
        Set<String> unknown = new LinkedHashSet<>();
        while (m.find()) {
            String key = m.group(1);
            if (!ConsentTexts.FIELD_LABELS.containsKey(key) && !ConsentTexts.AUTO_FIELDS.contains(key)) unknown.add("{{" + key + "}}");
        }
        if (!unknown.isEmpty()) {
            throw new BadRequestException("The " + language + " wording has blanks the form does not know: "
                    + String.join(", ", unknown) + ". Use only the blanks listed beside the editor.");
        }
    }

    private static Map<String, String> cleanFields(Map<String, String> in) {
        Map<String, String> out = new LinkedHashMap<>();
        if (in == null) return out;
        for (Map.Entry<String, String> e : in.entrySet()) {
            if (!ConsentTexts.FIELD_LABELS.containsKey(e.getKey())) {
                throw new BadRequestException("Unknown blank on the form: " + e.getKey());
            }
            String v = MlcService.clean(e.getValue());
            if (v != null) out.put(e.getKey(), v);
        }
        return out;
    }

    /** Fills the blanks: typed values, the patient's own details from the record, and a line for anything left empty. */
    public String render(UUID h, UUID patientId, String body, Map<String, String> fields, boolean mr) {
        Map<String, Object> p = jdbc.queryForMap("""
                SELECT p.first_name || ' ' || p.last_name AS name, p.uhid, p.date_of_birth, p.gender, hp.name AS hospital_name
                FROM patients p JOIN hospitals hp ON hp.id = p.hospital_id WHERE p.id = ? AND p.hospital_id = ?
                """, patientId, h);
        Map<String, String> values = new LinkedHashMap<>(fields);
        values.put("patientName", (String) p.get("name"));
        values.put("uhid", (String) p.get("uhid"));
        values.put("age", String.valueOf(Db.ageOn(((java.sql.Date) p.get("date_of_birth")).toLocalDate(), IndiaTime.today())));
        String g = (String) p.get("gender");
        values.put("gender", switch (g) {
            case "MALE" -> mr ? "पुरुष" : "male";
            case "FEMALE" -> mr ? "स्त्री" : "female";
            default -> mr ? "इतर" : "other";
        });
        values.put("hospitalName", (String) p.get("hospital_name"));
        Matcher m = BLANK.matcher(body);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String v = values.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null || v.isBlank() ? EMPTY_LINE : v));
        }
        m.appendTail(out);
        return out.toString();
    }

    private boolean interpreterNeeded(UUID h, UUID patientId, String language) {
        String preferred = jdbc.queryForObject("SELECT preferred_language FROM patients WHERE id = ? AND hospital_id = ?",
                String.class, patientId, h);
        return !language.equals(preferred);
    }

    private static String normalise(String body) {
        return body.replace("\r\n", "\n").strip();
    }

    private static String anaesthesiaEn(String type) {
        return switch (type) {
            case "GENERAL" -> "general";
            case "SPINAL" -> "spinal";
            case "EPIDURAL" -> "epidural";
            case "COMBINED_SPINAL_EPIDURAL" -> "combined spinal-epidural";
            case "REGIONAL_BLOCK" -> "regional block";
            case "LOCAL" -> "local";
            case "SEDATION" -> "sedation";
            default -> type;
        };
    }

    private Map<String, Object> lock(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM patient_consents WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Consent not found");
        return rows.get(0);
    }

    private Map<String, String> readFields(String value) {
        try {
            return json.readValue(value, new TypeReference<LinkedHashMap<String, String>>() { });
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Instant ts(Object o) {
        return o == null ? null : ((java.sql.Timestamp) o).toInstant();
    }
}
