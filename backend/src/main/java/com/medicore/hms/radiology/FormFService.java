package com.medicore.hms.radiology;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicore.hms.audit.AuditService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.maternity.PregnancyMaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * PC&PNDT Form F, one for every ultrasound on a pregnant woman. Section A (her details) and her declaration come
 * before the scan; Section B (what was done, why and the result) and the doctor's declaration after it. A finished
 * Form F is never changed or deleted: a correction is an amendment with a reason, keeping the version it replaced.
 * Creating, finishing, amending and printing are all in the audit log.
 */
@Service
public class FormFService {

    public static final String SEX_NOTICE = "Disclosure of the sex of the foetus is prohibited by law "
            + "(PC&PNDT Act, 1994). Sex determination is not done at this centre.";

    public record Child(@NotNull @Pattern(regexp = "SON|DAUGHTER") String sex,
                        @NotNull @Min(0) @Max(40) Integer ageYears,
                        @Min(0) @Max(11) Integer ageMonths) {
    }

    public record SectionA(@Size(max = 200) String patientName,
                           @Min(10) @Max(70) Integer patientAge,
                           @Pattern(regexp = "HUSBAND|FATHER") String relativeRelation,
                           @Size(max = 200) String relativeName,
                           @Size(max = 400) String address,
                           @Size(max = 15) String phone,
                           @Valid @Size(max = 15) List<@NotNull @Valid Child> children,
                           boolean selfReferred,
                           @Size(max = 200) String referringDoctorName,
                           @Size(max = 300) String referringDoctorAddress,
                           LocalDate lmp,
                           @Min(0) @Max(45) Integer weeksOfPregnancy,
                           @Min(0) @Max(6) Integer daysOfPregnancy) {
    }

    public record SectionB(@Size(max = 23) List<@NotNull @Min(1) @Max(23) Integer> indications,
                           @Size(max = 200) String procedureDone,
                           @Size(max = 2000) String result,
                           Boolean mtpAdvised) {
    }

    public record ConsentRequest(@NotNull Boolean signedOnPaper, @NotNull Instant declaredAt,
                                 @NotBlank @Size(max = 200) String witnessName,
                                 @Pattern(regexp = "en|mr") String language) {
    }

    public record FinishRequest(boolean doctorDeclaration) {
    }

    public record AmendRequest(@NotBlank @Size(max = 500) String reason,
                               @NotNull @Valid SectionA sectionA,
                               @NotNull @Valid SectionB sectionB) {
    }

    public record FormFView(UUID id, UUID orderId, String orderNumber, String orderStatus, String studyName,
                            UUID patientId, String uhid, String serialNumber, String status,
                            String hospitalName, String hospitalAddress, String pcpndtRegistrationNumber,
                            String patientName, Integer patientAge, String relativeRelation, String relativeName,
                            String address, String phone, Integer livingSons, Integer livingDaughters, List<Child> children,
                            boolean selfReferred, String referringDoctorName, String referringDoctorAddress,
                            LocalDate lmp, Integer weeksOfPregnancy, Integer daysOfPregnancy,
                            boolean declarationSigned, Instant declarationAt, String declarationWitness,
                            String declarationLanguage, String declarationRecordedByName,
                            UUID performingDoctorId, String performingDoctorName, String performingDoctorRegistration,
                            List<Integer> indications, String procedureDone, LocalDate performedOn, String result,
                            Boolean mtpAdvised, boolean doctorDeclaration, Instant doctorDeclarationAt,
                            Instant createdAt, Instant finishedAt, String finishedByName, int amendmentCount,
                            List<String> missingBeforeScan, List<String> missingBeforeFinish, List<String> warnings,
                            String emergencyContactName, Integer pregnancyLiving, boolean linkedToPregnancy,
                            boolean canEditSectionA, boolean canRecordConsent, boolean canEditSectionB, boolean canFinish,
                            boolean canAmend, String sexNotice, List<AmendmentView> amendments) {
    }

    /** What an amendment keeps of the version it replaces. */
    public record FormFSnapshot(SectionA sectionA, SectionB sectionB, String hospitalName, String hospitalAddress,
                                String pcpndtRegistrationNumber, String performingDoctorName,
                                String performingDoctorRegistration) {
    }

    public record MonthlyRow(UUID formId, String serialNumber, String status, LocalDate declarationDate,
                             LocalDate performedOn, String patientName, Integer patientAge, String relative,
                             String address, String phone, Integer livingSons, Integer livingDaughters,
                             String children, String referredBy, LocalDate lmp, String weeksOfPregnancy,
                             List<Integer> indications, String procedureDone, String result, Boolean mtpAdvised,
                             String doctorName, String doctorRegistration, String uhid) {
    }

    public record SentRecord(LocalDate sentOn, String reference, String recordedByName, Instant recordedAt, int formCount) {
    }

    public record MonthlyReport(String month, LocalDate from, LocalDate to, LocalDate dueBy, String hospitalName,
                                String hospitalAddress, String pcpndtRegistrationNumber, String appropriateAuthority,
                                List<MonthlyRow> rows, int unfinished, SentRecord sent, String sexNotice) {
    }

    public record MonthlyStatus(String month, LocalDate dueBy, int formCount, int unfinished, long daysLeft,
                                boolean overdue, SentRecord sent) {
    }

    public record SentRequest(@NotNull LocalDate sentOn, @Size(max = 200) String reference) {
    }

    private static final String FORM_SQL = """
            SELECT f.*, o.order_number, o.status AS order_status, o.study_name, p.uhid, p.emergency_contact_name,
                   ud.full_name AS declaration_recorded_by_name, uf.full_name AS finished_by_name, preg.living AS pregnancy_living
            FROM form_f f
            JOIN imaging_orders o ON o.id = f.order_id AND o.hospital_id = f.hospital_id
            JOIN patients p ON p.id = f.patient_id AND p.hospital_id = f.hospital_id
            LEFT JOIN user_accounts ud ON ud.id = f.declaration_recorded_by
            LEFT JOIN user_accounts uf ON uf.id = f.finished_by
            LEFT JOIN pregnancies preg ON preg.id = f.pregnancy_id
            """;

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final ClinicalAmendments amendments;
    private final ObjectMapper json;

    public FormFService(JdbcTemplate jdbc, CounterService counters, AuditService audit, ClinicalAmendments amendments,
                        ObjectMapper json) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.amendments = amendments;
        this.json = json;
    }

    // ------------------------------------------------------------------ created with the order

    /**
     * Starts the Form F for an obstetric ultrasound, filled in from the patient's record, the ongoing pregnancy in the
     * maternity module and the referral. Part of the order's transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID createFor(UUID h, UUID userId, UUID orderId, UUID patientId, String referringName, String referringAddress,
                          boolean selfReferred) {
        Map<String, Object> p = jdbc.queryForMap("""
                SELECT first_name, last_name, date_of_birth, phone, address, city FROM patients WHERE id = ? AND hospital_id = ?
                """, patientId, h);
        Map<String, Object> hospital = hospital(h);
        LocalDate today = IndiaTime.today();
        int age = Db.ageOn(toDate(p.get("date_of_birth")), today);
        List<Map<String, Object>> preg = jdbc.queryForList("""
                SELECT id, lmp, edd_by_usg FROM pregnancies WHERE hospital_id = ? AND patient_id = ? AND status = 'ONGOING'
                """, h, patientId);
        UUID pregnancyId = null;
        LocalDate lmp = null;
        Integer weeks = null;
        Integer days = null;
        if (!preg.isEmpty()) {
            pregnancyId = (UUID) preg.get(0).get("id");
            lmp = toDate(preg.get(0).get("lmp"));
            int ga = PregnancyMaths.gestationalAgeDays(lmp, toDate(preg.get(0).get("edd_by_usg")), today);
            if (ga >= 0 && ga <= 45 * 7) {
                weeks = ga / 7;
                days = ga % 7;
            }
        }
        String address = joinAddress((String) p.get("address"), (String) p.get("city"));
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO form_f (id, hospital_id, order_id, patient_id, pregnancy_id, hospital_name, hospital_address,
                    pcpndt_registration_number, patient_name, patient_age, address, phone, self_referred,
                    referring_doctor_name, referring_doctor_address, lmp, weeks_of_pregnancy, days_of_pregnancy, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, orderId, patientId, pregnancyId, hospital.get("name"), hospital.get("address"),
                hospital.get("registration"), p.get("first_name") + " " + p.get("last_name"),
                age >= 10 && age <= 70 ? age : null, address, p.get("phone"), selfReferred,
                selfReferred ? null : referringName, selfReferred ? null : referringAddress, lmp, weeks, days, userId);
        audit.record(h, userId, "FORM_F_CREATED", "FORM_F", id, "For imaging order " + orderId);
        return id;
    }

    /** Throws, saying what is missing, unless Section A is complete and her declaration is recorded. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID requireReadyForScan(UUID h, UUID orderId) {
        Map<String, Object> f = lockByOrder(h, orderId);
        List<String> missing = missingBeforeScan(f);
        if (!missing.isEmpty()) {
            throw new BadRequestException("Form F is not ready for the scan. Still needed: " + String.join("; ", missing) + ".");
        }
        return (UUID) f.get("id");
    }

    /** The scan is done: the doctor performing it goes into Section B. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordPerformed(UUID h, UUID orderId, UUID doctorId, LocalDate on) {
        Map<String, Object> d = jdbc.queryForMap(
                "SELECT full_name, registration_number FROM doctors WHERE id = ? AND hospital_id = ?", doctorId, h);
        jdbc.update("""
                UPDATE form_f SET performing_doctor_id = ?, performing_doctor_name = ?, performing_doctor_registration = ?,
                    performed_on = ?, updated_at = ?, version = version + 1
                WHERE order_id = ? AND hospital_id = ?
                """, doctorId, d.get("full_name"), d.get("registration_number"), on, Db.ts(Instant.now()), orderId, h);
    }

    /** The report of an obstetric ultrasound is signed only after the doctor's declaration (a finished Form F). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireFinished(UUID h, UUID orderId) {
        Map<String, Object> f = lockByOrder(h, orderId);
        if (!"FINISHED".equals(f.get("status"))) {
            throw new BadRequestException("Tick the doctor's declaration on Form F (" + serialOr(f)
                    + ") and finish it before signing this report.");
        }
    }

    /** Id, status and serial of the Form F for each of these orders. */
    public Map<UUID, Map<String, Object>> byOrders(UUID h, List<UUID> orderIds) {
        if (orderIds.isEmpty()) return Map.of();
        String in = String.join(",", java.util.Collections.nCopies(orderIds.size(), "?"));
        List<Object> args = new ArrayList<>(orderIds);
        args.add(h);
        return jdbc.queryForList("SELECT id, order_id, status, serial_number, declaration_signed FROM form_f WHERE order_id IN ("
                        + in + ") AND hospital_id = ?", args.toArray()).stream()
                .collect(Collectors.toMap(r -> (UUID) r.get("order_id"), r -> r));
    }

    // ------------------------------------------------------------------ the screens

    @Transactional(readOnly = true)
    public FormFView get(UUID id) {
        return view(CurrentUser.get(), id);
    }

    /** The printed Form F; every print is in the audit log. */
    @Transactional
    public FormFView print(UUID id) {
        CurrentUser me = CurrentUser.get();
        FormFView v = view(me, id);
        audit.record(me.hospitalId(), me.userId(), "FORM_F_PRINTED", "FORM_F", id,
                v.serialNumber() == null ? "Draft, no serial yet" : v.serialNumber());
        return v;
    }

    @Transactional
    public FormFView saveSectionA(UUID id, SectionA a) {
        CurrentUser me = CurrentUser.get();
        Map<String, Object> f = lock(me.hospitalId(), id);
        requireDraft(f);
        if ("REPORTED".equals(orderStatus(me.hospitalId(), (UUID) f.get("order_id")))) {
            throw new BadRequestException("The report is already signed. Correct Form F by amendment.");
        }
        SectionA clean = checkSectionA(a);
        writeSectionA(me.hospitalId(), id, clean);
        refreshHospital(me.hospitalId(), id);
        // After her declaration, Section A must stay complete: she signed what it says.
        if (Boolean.TRUE.equals(f.get("declaration_signed"))) {
            List<String> missing = missingBeforeScan(lock(me.hospitalId(), id));
            if (!missing.isEmpty()) {
                throw new BadRequestException("Her declaration is already recorded, so Section A must stay complete. Still needed: "
                        + String.join("; ", missing) + ".");
            }
        }
        return view(me, id);
    }

    /**
     * Records that the woman signed her declaration on the printed form, when, and who witnessed it. Section A must be
     * complete first. The Form F gets its serial number now.
     */
    @Transactional
    public FormFView recordConsent(UUID id, ConsentRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> f = lock(h, id);
        requireDraft(f);
        if (!Boolean.TRUE.equals(r.signedOnPaper())) {
            throw new BadRequestException("Her declaration must be signed (or thumb-impressed) on the printed Form F before the scan.");
        }
        if (!"ORDERED".equals(orderStatus(h, (UUID) f.get("order_id")))) {
            throw new BadRequestException("The scan is already done. Her declaration had to be recorded before it.");
        }
        Instant now = Instant.now();
        if (r.declaredAt().isAfter(now.plus(Duration.ofMinutes(5)))) {
            throw new BadRequestException("The time of her declaration cannot be in the future.");
        }
        Instant ordered = jdbc.queryForObject("SELECT ordered_at FROM imaging_orders WHERE id = ?",
                (rs, i) -> Db.instant(rs, "ordered_at"), f.get("order_id"));
        if (ordered != null && r.declaredAt().isBefore(ordered.minus(Duration.ofDays(1)))) {
            throw new BadRequestException("Her declaration is taken for this scan, so it cannot be dated before the scan was booked.");
        }
        List<String> missing = missingBeforeScan(f, false);
        if (!missing.isEmpty()) {
            throw new BadRequestException("Complete Section A before recording her declaration. Still needed: "
                    + String.join("; ", missing) + ".");
        }
        String serial = (String) f.get("serial_number");
        if (serial == null) {
            String fy = IndiaTime.financialYear(IndiaTime.dateOf(r.declaredAt()));
            serial = "FF/" + fy + "/" + String.format("%04d", counters.next(h, "FORMF:" + fy));
        }
        jdbc.update("""
                UPDATE form_f SET declaration_signed = TRUE, declaration_at = ?, declaration_witness = ?,
                    declaration_language = ?, declaration_recorded_by = ?, serial_number = ?, updated_at = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(r.declaredAt()), r.witnessName().trim(), r.language() == null ? "en" : r.language(),
                me.userId(), serial, Db.ts(now), id, h);
        audit.record(h, me.userId(), "FORM_F_DECLARATION_RECORDED", "FORM_F", id,
                serial + ", witnessed by " + r.witnessName().trim());
        return view(me, id);
    }

    @Transactional
    public FormFView saveSectionB(UUID id, SectionB b) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> f = lock(h, id);
        requireDraft(f);
        requirePerformingDoctor(me, f);
        writeSectionB(h, id, checkSectionB(b));
        return view(me, id);
    }

    /** The doctor's declaration, after the scan. Everything must be complete; after this the form is never edited. */
    @Transactional
    public FormFView finish(UUID id, FinishRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> f = lock(h, id);
        requireDraft(f);
        requirePerformingDoctor(me, f);
        if (!r.doctorDeclaration()) {
            throw new BadRequestException("Tick the declaration: \"I have neither detected nor disclosed the sex of her "
                    + "foetus to anybody in any manner.\"");
        }
        List<String> missing = new ArrayList<>(missingBeforeScan(f));
        missing.addAll(missingBeforeFinish(f));
        if (!missing.isEmpty()) {
            throw new BadRequestException("Form F cannot be finished yet. Still needed: " + String.join("; ", missing) + ".");
        }
        refreshHospital(h, id);
        Map<String, Object> d = jdbc.queryForMap(
                "SELECT full_name, registration_number FROM doctors WHERE id = ? AND hospital_id = ?", f.get("performing_doctor_id"), h);
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE form_f SET status = 'FINISHED', doctor_declaration = TRUE, doctor_declaration_at = ?, finished_at = ?,
                    finished_by = ?, performing_doctor_name = ?, performing_doctor_registration = ?, updated_at = ?,
                    version = version + 1
                WHERE id = ? AND hospital_id = ? AND status = 'DRAFT'
                """, Db.ts(now), Db.ts(now), me.userId(), d.get("full_name"), d.get("registration_number"), Db.ts(now), id, h);
        audit.record(h, me.userId(), "FORM_F_FINISHED", "FORM_F", id, (String) f.get("serial_number"));
        return view(me, id);
    }

    /** A correction to a finished Form F: needs a reason, keeps the whole previous version and is audited. */
    @Transactional
    public FormFView amend(UUID id, AmendRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> f = lock(h, id);
        if (!"FINISHED".equals(f.get("status"))) {
            throw new BadRequestException("This Form F is not finished yet: change it directly instead.");
        }
        String reason = ClinicalAmendments.requireReason(r.reason(), "Form F");
        SectionA a = checkSectionA(r.sectionA());
        SectionB b = checkSectionB(r.sectionB());
        FormFSnapshot previous = snapshot(f);
        amendments.record(me, "FORM_F", id, reason, previous);
        writeSectionA(h, id, a);
        writeSectionB(h, id, b);
        List<String> missing = new ArrayList<>(missingBeforeScan(lock(h, id)));
        missing.addAll(missingBeforeFinish(lock(h, id)));
        if (!missing.isEmpty()) {
            throw new BadRequestException("A finished Form F must stay complete. Still needed: " + String.join("; ", missing) + ".");
        }
        jdbc.update("UPDATE form_f SET amendment_count = amendment_count + 1, updated_at = ? WHERE id = ? AND hospital_id = ?",
                Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "FORM_F_AMENDED", "FORM_F", id, f.get("serial_number") + ": " + reason);
        return view(me, id);
    }

    // ------------------------------------------------------------------ monthly report

    @Transactional
    public MonthlyReport monthly(YearMonth month, boolean forPrint) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> hospital = hospital(h);
        List<MonthlyRow> rows = jdbc.query(FORM_SQL + """
                 WHERE f.hospital_id = ? AND f.declaration_at >= ? AND f.declaration_at < ?
                ORDER BY f.serial_number
                """, (rs, i) -> row(rs), h, Db.ts(IndiaTime.startOf(month.atDay(1))),
                Db.ts(IndiaTime.startOf(month.plusMonths(1).atDay(1))));
        int unfinished = (int) rows.stream().filter(x -> !"FINISHED".equals(x.status())).count();
        if (forPrint) {
            audit.record(h, me.userId(), "FORM_F_MONTHLY_PRINTED", "FORM_F_MONTHLY", null, month + ": " + rows.size() + " forms");
        }
        return new MonthlyReport(month.toString(), month.atDay(1), month.atEndOfMonth(), dueBy(month),
                (String) hospital.get("name"), (String) hospital.get("address"), (String) hospital.get("registration"),
                (String) hospital.get("authority"), rows, unfinished, sent(h, month), SEX_NOTICE);
    }

    @Transactional
    public String monthlyCsv(YearMonth month) {
        MonthlyReport m = monthly(month, false);
        CurrentUser me = CurrentUser.get();
        com.medicore.hms.accounts.Csv csv = new com.medicore.hms.accounts.Csv("Serial no.", "Status", "Date of declaration",
                "Date of procedure", "Name of the pregnant woman", "Age", "Husband's/father's name", "Address", "Phone",
                "Living sons", "Living daughters", "Sex and age of living children", "Referred by", "LMP",
                "Weeks of pregnancy", "Indications (Form F numbers)", "Procedure", "Result", "MTP advised",
                "Doctor performing", "Doctor's registration no.");
        for (MonthlyRow r : m.rows()) {
            csv.row(r.serialNumber(), "FINISHED".equals(r.status()) ? "Finished" : "Not finished", fmt(r.declarationDate()),
                    fmt(r.performedOn()), r.patientName(), r.patientAge(), r.relative(), r.address(), r.phone(),
                    r.livingSons(), r.livingDaughters(), r.children(), r.referredBy(), fmt(r.lmp()), r.weeksOfPregnancy(),
                    r.indications().stream().map(String::valueOf).collect(Collectors.joining("; ")), r.procedureDone(),
                    r.result(), r.mtpAdvised() == null ? "" : r.mtpAdvised() ? "Yes" : "No", r.doctorName(), r.doctorRegistration());
        }
        audit.record(me.hospitalId(), me.userId(), "FORM_F_MONTHLY_EXPORTED", "FORM_F_MONTHLY", null,
                month + ": " + m.rows().size() + " forms (CSV)");
        return csv.toString();
    }

    /** Last month's report: how many forms, whether it has been sent, and how long is left before the 5th. */
    @Transactional(readOnly = true)
    public MonthlyStatus status() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        YearMonth month = YearMonth.from(today).minusMonths(1);
        Map<String, Object> counts = jdbc.queryForMap("""
                SELECT count(*) AS total, count(*) FILTER (WHERE status <> 'FINISHED') AS unfinished FROM form_f
                WHERE hospital_id = ? AND declaration_at >= ? AND declaration_at < ?
                """, h, Db.ts(IndiaTime.startOf(month.atDay(1))), Db.ts(IndiaTime.startOf(month.plusMonths(1).atDay(1))));
        LocalDate due = dueBy(month);
        SentRecord sent = sent(h, month);
        long daysLeft = ChronoUnit.DAYS.between(today, due);
        return new MonthlyStatus(month.toString(), due, ((Number) counts.get("total")).intValue(),
                ((Number) counts.get("unfinished")).intValue(), daysLeft, sent == null && daysLeft < 0, sent);
    }

    /** The admin records that the month's report went to the Appropriate Authority. Once per month. */
    @Transactional
    public MonthlyReport markSent(YearMonth month, SentRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        counters.lock("form-f-monthly:" + h + ":" + month);
        LocalDate today = IndiaTime.today();
        if (!month.isBefore(YearMonth.from(today))) {
            throw new BadRequestException("A month's report is sent after the month ends.");
        }
        if (r.sentOn().isBefore(month.plusMonths(1).atDay(1)) || r.sentOn().isAfter(today)) {
            throw new BadRequestException("The date sent must be after the month ended and not in the future.");
        }
        if (sent(h, month) != null) {
            throw new ConflictException("This month's report is already recorded as sent.");
        }
        MonthlyReport m = monthly(month, false);
        if (m.unfinished() > 0) {
            throw new BadRequestException("Finish the " + m.unfinished() + " Form F still open for this month before "
                    + "recording the report as sent.");
        }
        jdbc.update("""
                INSERT INTO form_f_monthly_reports (id, hospital_id, report_month, form_count, sent_on, reference, recorded_by)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, month.atDay(1), m.rows().size(), r.sentOn(), blankToNull(r.reference()), me.userId());
        audit.record(h, me.userId(), "FORM_F_MONTHLY_SENT", "FORM_F_MONTHLY", null,
                month + ": " + m.rows().size() + " forms, sent on " + r.sentOn());
        return monthly(month, false);
    }

    public static LocalDate dueBy(YearMonth month) {
        return month.plusMonths(1).atDay(5);
    }

    // ------------------------------------------------------------------ rules

    private List<String> missingBeforeScan(Map<String, Object> f) {
        return missingBeforeScan(f, true);
    }

    private List<String> missingBeforeScan(Map<String, Object> f, boolean withDeclaration) {
        List<String> m = new ArrayList<>();
        if (blank(f.get("patient_name"))) m.add("the woman's name");
        if (f.get("patient_age") == null) m.add("her age");
        if (f.get("relative_relation") == null || blank(f.get("relative_name"))) m.add("husband's or father's name");
        if (blank(f.get("address"))) m.add("her full address");
        if (blank(f.get("phone"))) m.add("her phone number");
        if (f.get("living_sons") == null || f.get("living_daughters") == null) {
            m.add("number of living children, with the sex and age of each (enter none if she has none)");
        }
        if (!Boolean.TRUE.equals(f.get("self_referred"))
                && (blank(f.get("referring_doctor_name")) || blank(f.get("referring_doctor_address")))) {
            m.add("the referring doctor's name and address, or self-referral");
        }
        if (f.get("lmp") == null) m.add("last menstrual period");
        if (f.get("weeks_of_pregnancy") == null) m.add("weeks of pregnancy");
        if (withDeclaration && !Boolean.TRUE.equals(f.get("declaration_signed"))) {
            m.add("her declaration, signed on the printed form, with the date, time and witness");
        }
        return m;
    }

    private List<String> missingBeforeFinish(Map<String, Object> f) {
        List<String> m = new ArrayList<>();
        if (f.get("performing_doctor_id") == null) m.add("the scan, marked done by the doctor performing it");
        if (PcpndtIndications.parse((String) f.get("indications")).isEmpty()) m.add("indication(s) for the scan");
        if (blank(f.get("procedure_done"))) m.add("the procedure done");
        if (blank(f.get("result"))) m.add("the result of the scan");
        if (f.get("mtp_advised") == null) m.add("whether MTP is advised");
        return m;
    }

    private List<String> warnings(Map<String, Object> f) {
        List<String> w = new ArrayList<>();
        if (blank(f.get("pcpndt_registration_number"))) {
            w.add("The hospital's PC&PNDT registration number is not entered. The admin adds it under Hospital setup: Imaging list & PC&PNDT.");
        }
        if (f.get("performing_doctor_id") != null && blank(f.get("performing_doctor_registration"))) {
            w.add("The registration number of " + f.get("performing_doctor_name")
                    + " is not entered. The admin adds it under Hospital setup: Doctors.");
        }
        return w;
    }

    private SectionA checkSectionA(SectionA a) {
        if (a.phone() != null && !a.phone().isBlank() && !a.phone().trim().matches("\\+?[0-9 ]{10,15}")) {
            throw new BadRequestException("Enter the phone number as 10 digits, for example 9876543210.");
        }
        if (a.lmp() != null) {
            LocalDate today = IndiaTime.today();
            if (a.lmp().isAfter(today)) {
                throw new BadRequestException("The last menstrual period cannot be in the future.");
            }
            if (a.lmp().isBefore(today.minusWeeks(46))) {
                throw new BadRequestException("The last menstrual period is more than 45 weeks ago. Check the date.");
            }
        }
        if (a.relativeName() != null && !a.relativeName().isBlank() && a.relativeRelation() == null) {
            throw new BadRequestException("Choose whether the name given is her husband's or her father's.");
        }
        if (!a.selfReferred() && blank(a.referringDoctorName()) && !blank(a.referringDoctorAddress())) {
            throw new BadRequestException("Enter the referring doctor's name with the address.");
        }
        return a;
    }

    private SectionB checkSectionB(SectionB b) {
        List<Integer> codes = b.indications() == null ? List.of() : b.indications();
        if (codes.stream().distinct().count() != codes.size()) {
            throw new BadRequestException("Each indication can be chosen once.");
        }
        return b;
    }

    private void writeSectionA(UUID h, UUID id, SectionA a) {
        List<Child> children = a.children() == null ? List.of() : a.children();
        int sons = (int) children.stream().filter(c -> "SON".equals(c.sex())).count();
        int daughters = children.size() - sons;
        Integer weeks = a.weeksOfPregnancy();
        Integer days = a.daysOfPregnancy();
        if (weeks == null && a.lmp() != null) {
            int ga = (int) ChronoUnit.DAYS.between(a.lmp(), IndiaTime.today());
            weeks = ga / 7;
            days = ga % 7;
        }
        jdbc.update("""
                UPDATE form_f SET patient_name = ?, patient_age = ?, relative_relation = ?, relative_name = ?, address = ?,
                    phone = ?, living_sons = ?, living_daughters = ?, children = ?, self_referred = ?,
                    referring_doctor_name = ?, referring_doctor_address = ?, lmp = ?, weeks_of_pregnancy = ?,
                    days_of_pregnancy = ?, updated_at = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, blankToNull(a.patientName()), a.patientAge(), a.relativeRelation(), blankToNull(a.relativeName()),
                blankToNull(a.address()), blankToNull(a.phone()), sons, daughters, toJson(children), a.selfReferred(),
                a.selfReferred() ? null : blankToNull(a.referringDoctorName()),
                a.selfReferred() ? null : blankToNull(a.referringDoctorAddress()), a.lmp(), weeks, days,
                Db.ts(Instant.now()), id, h);
    }

    private void writeSectionB(UUID h, UUID id, SectionB b) {
        List<Integer> codes = b.indications() == null ? List.of() : b.indications().stream().sorted().toList();
        jdbc.update("""
                UPDATE form_f SET indications = ?, procedure_done = ?, result = ?, mtp_advised = ?, updated_at = ?,
                    version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, codes.isEmpty() ? null : codes.stream().map(String::valueOf).collect(Collectors.joining(",")),
                blankToNull(b.procedureDone()), blankToNull(b.result()), b.mtpAdvised(), Db.ts(Instant.now()), id, h);
    }

    private void refreshHospital(UUID h, UUID id) {
        Map<String, Object> hospital = hospital(h);
        jdbc.update("UPDATE form_f SET hospital_name = ?, hospital_address = ?, pcpndt_registration_number = ? "
                        + "WHERE id = ? AND hospital_id = ?",
                hospital.get("name"), hospital.get("address"), hospital.get("registration"), id, h);
    }

    private void requireDraft(Map<String, Object> f) {
        if ("FINISHED".equals(f.get("status"))) {
            throw new BadRequestException("This Form F is finished and cannot be edited. Correct it by amendment, with a reason.");
        }
    }

    private void requirePerformingDoctor(CurrentUser me, Map<String, Object> f) {
        UUID doctor = myDoctorId(me);
        if (f.get("performing_doctor_id") == null) {
            throw new BadRequestException("Section B is filled in after the scan. Mark the scan done first.");
        }
        if (!f.get("performing_doctor_id").equals(doctor)) {
            throw new AccessDeniedException("Section B and the declaration are completed by the doctor who did the scan, "
                    + f.get("performing_doctor_name") + ".");
        }
    }

    private UUID myDoctorId(CurrentUser me) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM doctors WHERE user_id = ? AND hospital_id = ?", UUID.class,
                me.userId(), me.hospitalId());
        if (ids.isEmpty()) {
            throw new AccessDeniedException("No doctor profile is linked to your account");
        }
        return ids.get(0);
    }

    // ------------------------------------------------------------------ reading

    private FormFView view(CurrentUser me, UUID id) {
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList(FORM_SQL + " WHERE f.id = ? AND f.hospital_id = ?", id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Form F not found");
        }
        Map<String, Object> f = rows.get(0);
        boolean draft = "DRAFT".equals(f.get("status"));
        String orderStatus = (String) f.get("order_status");
        boolean desk = me.role() == com.medicore.hms.identity.Role.DOCTOR || me.role() == com.medicore.hms.identity.Role.NURSE
                || me.role() == com.medicore.hms.identity.Role.RECEPTIONIST;
        boolean doctor = me.role() == com.medicore.hms.identity.Role.DOCTOR;
        boolean performer = false;
        if (doctor && f.get("performing_doctor_id") != null) {
            List<UUID> mine = jdbc.queryForList("SELECT id FROM doctors WHERE user_id = ? AND hospital_id = ?", UUID.class,
                    me.userId(), h);
            performer = !mine.isEmpty() && mine.get(0).equals(f.get("performing_doctor_id"));
        }
        return new FormFView(id, (UUID) f.get("order_id"), (String) f.get("order_number"), orderStatus,
                (String) f.get("study_name"), (UUID) f.get("patient_id"), (String) f.get("uhid"),
                (String) f.get("serial_number"), (String) f.get("status"),
                (String) f.get("hospital_name"), (String) f.get("hospital_address"), (String) f.get("pcpndt_registration_number"),
                (String) f.get("patient_name"), (Integer) f.get("patient_age"), (String) f.get("relative_relation"),
                (String) f.get("relative_name"), (String) f.get("address"), (String) f.get("phone"),
                (Integer) f.get("living_sons"), (Integer) f.get("living_daughters"), children((String) f.get("children")),
                Boolean.TRUE.equals(f.get("self_referred")), (String) f.get("referring_doctor_name"),
                (String) f.get("referring_doctor_address"), toDate(f.get("lmp")), (Integer) f.get("weeks_of_pregnancy"),
                (Integer) f.get("days_of_pregnancy"), Boolean.TRUE.equals(f.get("declaration_signed")),
                toInstant(f.get("declaration_at")), (String) f.get("declaration_witness"),
                (String) f.get("declaration_language"), (String) f.get("declaration_recorded_by_name"),
                (UUID) f.get("performing_doctor_id"), (String) f.get("performing_doctor_name"),
                (String) f.get("performing_doctor_registration"), PcpndtIndications.parse((String) f.get("indications")),
                (String) f.get("procedure_done"), toDate(f.get("performed_on")), (String) f.get("result"),
                (Boolean) f.get("mtp_advised"), Boolean.TRUE.equals(f.get("doctor_declaration")),
                toInstant(f.get("doctor_declaration_at")), toInstant(f.get("created_at")), toInstant(f.get("finished_at")),
                (String) f.get("finished_by_name"), ((Number) f.get("amendment_count")).intValue(),
                missingBeforeScan(f), draft ? missingBeforeFinish(f) : List.of(), warnings(f),
                (String) f.get("emergency_contact_name"), (Integer) f.get("pregnancy_living"), f.get("pregnancy_id") != null,
                draft && desk && !"REPORTED".equals(orderStatus),
                draft && desk && "ORDERED".equals(orderStatus),
                draft && performer, draft && performer, !draft && doctor, SEX_NOTICE,
                amendments.list(h, "FORM_F", id));
    }

    private MonthlyRow row(java.sql.ResultSet rs) throws java.sql.SQLException {
        String relation = rs.getString("relative_relation");
        String relativeName = rs.getString("relative_name");
        String relative = relativeName == null ? null
                : ("HUSBAND".equals(relation) ? "W/o " : "FATHER".equals(relation) ? "D/o " : "") + relativeName;
        List<Child> children = children(rs.getString("children"));
        String childText = children.isEmpty() ? "None" : children.stream()
                .map(c -> ("SON".equals(c.sex()) ? "Son" : "Daughter") + " " + ageText(c)).collect(Collectors.joining(", "));
        String referred = rs.getBoolean("self_referred") ? "Self-referral"
                : rs.getString("referring_doctor_name") == null ? null
                : rs.getString("referring_doctor_name") + (rs.getString("referring_doctor_address") == null ? ""
                : ", " + rs.getString("referring_doctor_address"));
        Integer weeks = Db.integer(rs, "weeks_of_pregnancy");
        Integer days = Db.integer(rs, "days_of_pregnancy");
        Instant declared = Db.instant(rs, "declaration_at");
        return new MonthlyRow(Db.uuid(rs, "id"), rs.getString("serial_number"), rs.getString("status"),
                declared == null ? null : IndiaTime.dateOf(declared), Db.date(rs, "performed_on"),
                rs.getString("patient_name"), Db.integer(rs, "patient_age"), relative, rs.getString("address"),
                rs.getString("phone"), Db.integer(rs, "living_sons"), Db.integer(rs, "living_daughters"), childText,
                referred, Db.date(rs, "lmp"), weeks == null ? null : weeks + (days == null || days == 0 ? "" : "+" + days),
                PcpndtIndications.parse(rs.getString("indications")), rs.getString("procedure_done"),
                rs.getString("result"), (Boolean) rs.getObject("mtp_advised"), rs.getString("performing_doctor_name"),
                rs.getString("performing_doctor_registration"), rs.getString("uhid"));
    }

    private static String ageText(Child c) {
        if (c.ageYears() == 0 && c.ageMonths() != null) return c.ageMonths() + " mo";
        return c.ageYears() + " y" + (c.ageMonths() == null || c.ageMonths() == 0 ? "" : " " + c.ageMonths() + " mo");
    }

    private FormFSnapshot snapshot(Map<String, Object> f) {
        SectionA a = new SectionA((String) f.get("patient_name"), (Integer) f.get("patient_age"),
                (String) f.get("relative_relation"), (String) f.get("relative_name"), (String) f.get("address"),
                (String) f.get("phone"), children((String) f.get("children")), Boolean.TRUE.equals(f.get("self_referred")),
                (String) f.get("referring_doctor_name"), (String) f.get("referring_doctor_address"), toDate(f.get("lmp")),
                (Integer) f.get("weeks_of_pregnancy"), (Integer) f.get("days_of_pregnancy"));
        SectionB b = new SectionB(PcpndtIndications.parse((String) f.get("indications")), (String) f.get("procedure_done"),
                (String) f.get("result"), (Boolean) f.get("mtp_advised"));
        return new FormFSnapshot(a, b, (String) f.get("hospital_name"), (String) f.get("hospital_address"),
                (String) f.get("pcpndt_registration_number"), (String) f.get("performing_doctor_name"),
                (String) f.get("performing_doctor_registration"));
    }

    private SentRecord sent(UUID h, YearMonth month) {
        List<SentRecord> list = jdbc.query("""
                SELECT r.sent_on, r.reference, r.recorded_at, r.form_count, u.full_name FROM form_f_monthly_reports r
                LEFT JOIN user_accounts u ON u.id = r.recorded_by
                WHERE r.hospital_id = ? AND r.report_month = ?
                """, (rs, i) -> new SentRecord(Db.date(rs, "sent_on"), rs.getString("reference"), rs.getString("full_name"),
                Db.instant(rs, "recorded_at"), rs.getInt("form_count")), h, month.atDay(1));
        return list.isEmpty() ? null : list.get(0);
    }

    /** Name and address from the hospital profile, and the PC&PNDT registration from the radiology settings. */
    private Map<String, Object> hospital(UUID h) {
        return jdbc.queryForMap("""
                SELECT h.name, h.address, s.pcpndt_registration_number AS registration, s.appropriate_authority AS authority
                FROM hospitals h LEFT JOIN radiology_settings s ON s.hospital_id = h.id WHERE h.id = ?
                """, h);
    }

    private Map<String, Object> lock(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM form_f WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Form F not found");
        }
        return rows.get(0);
    }

    private Map<String, Object> lockByOrder(UUID h, UUID orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM form_f WHERE order_id = ? AND hospital_id = ? FOR UPDATE", orderId, h);
        if (rows.isEmpty()) {
            throw new BadRequestException("This obstetric ultrasound has no Form F. Contact the admin.");
        }
        return rows.get(0);
    }

    private String orderStatus(UUID h, UUID orderId) {
        return jdbc.queryForObject("SELECT status FROM imaging_orders WHERE id = ? AND hospital_id = ?", String.class, orderId, h);
    }

    private List<Child> children(String stored) {
        if (stored == null || stored.isBlank()) return List.of();
        try {
            return json.readValue(stored, new TypeReference<List<Child>>() { });
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private String toJson(List<Child> children) {
        try {
            return json.writeValueAsString(children);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store the children", e);
        }
    }

    private static String serialOr(Map<String, Object> f) {
        return f.get("serial_number") == null ? "no serial yet" : (String) f.get("serial_number");
    }

    static String joinAddress(String address, String city) {
        if (address == null || address.isBlank()) return city;
        if (city == null || city.isBlank() || address.toLowerCase().contains(city.toLowerCase())) return address;
        return address + ", " + city;
    }

    private static String fmt(LocalDate d) {
        return d == null ? "" : d.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy"));
    }

    private static boolean blank(Object v) {
        return v == null || v.toString().isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static LocalDate toDate(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        if (value instanceof LocalDate d) return d;
        return LocalDate.parse(value.toString());
    }

    static Instant toInstant(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        if (value instanceof java.time.OffsetDateTime o) return o.toInstant();
        if (value instanceof Instant i) return i;
        return null;
    }
}
