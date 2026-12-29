package com.medicore.hms.radiology;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.billing.BillingService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.ipd.IpdService;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * X-ray and ultrasound: the catalogue with its normal-report templates, orders (from an OPD consultation, on an
 * admission, or booked at reception), the worklist, marking a study done, and the report. A signed report is never
 * overwritten: a correction is an amendment with a reason. Every obstetric ultrasound has a Form F
 * ({@link FormFService}), and the scan and its report wait for it.
 */
@Service
public class RadiologyService {

    public record StudyView(UUID id, String name, String modality, BigDecimal price, boolean obstetric,
                            String templateFindings, String templateImpression, boolean active, int sortOrder) {
    }

    public record StudyRequest(@NotBlank @Size(max = 150) String name,
                               @NotNull @Pattern(regexp = "XRAY|USG|OTHER") String modality,
                               @NotNull @DecimalMin("0.00") @DecimalMax("999999.99") @Digits(integer = 6, fraction = 2) BigDecimal price,
                               boolean obstetric,
                               @Size(max = 4000) String templateFindings,
                               @Size(max = 1000) String templateImpression,
                               Boolean active,
                               @Min(0) @Max(999) Integer sortOrder) {
    }

    public record TemplateRequest(@Size(max = 4000) String templateFindings, @Size(max = 1000) String templateImpression) {
    }

    public record SettingsView(String hospitalName, String hospitalAddress, String pcpndtRegistrationNumber,
                               String appropriateAuthority) {
    }

    public record SettingsRequest(@Size(max = 60) String pcpndtRegistrationNumber, @Size(max = 300) String appropriateAuthority) {
    }

    public record OrderRequest(@NotNull UUID patientId,
                               @NotEmpty @Size(max = 10) List<@NotNull UUID> studyIds,
                               UUID consultationId,
                               UUID admissionId,
                               @Size(max = 200) String referringDoctorName,
                               @Size(max = 300) String referringDoctorAddress,
                               boolean selfReferred,
                               @Size(max = 500) String clinicalNote,
                               boolean urgent) {
    }

    public record OrderSummary(UUID id, String orderNumber, String status, String modality, boolean obstetric,
                               String studyName, BigDecimal price, UUID patientId, String patientName, String uhid, int age,
                               String gender, String source, String bedCode, String orderingDoctorName, String referredBy,
                               boolean urgent, Instant orderedAt, Instant performedAt, String performedByName,
                               Instant signedAt, String reportedByName, UUID formFId, String formFStatus,
                               String formFSerial, boolean formFDeclarationRecorded, boolean billed, String invoiceNumber,
                               int amendmentCount) {
    }

    public record OrderResult(List<OrderSummary> orders, String billedTo, String invoiceNumber, BigDecimal billTotal,
                              String message) {
    }

    public record OrderDetail(OrderSummary order, UUID consultationId, UUID admissionId, String clinicalNote,
                              String referringDoctorName, String referringDoctorAddress, boolean selfReferred,
                              String findings, String impression, Instant reportSavedAt, String templateFindings,
                              String templateImpression, String reportingDoctorName, String reportingDoctorQualification,
                              String reportingDoctorRegistration, String performingDoctorName, boolean canPerform,
                              boolean canReport, boolean canAmend, String sexNotice, List<AmendmentView> amendments) {
    }

    public record ReportRequest(@Size(max = 8000) String findings, @Size(max = 2000) String impression) {
    }

    public record AmendRequest(@Size(max = 8000) String findings, @Size(max = 2000) String impression,
                               @NotBlank @Size(max = 500) String reason) {
    }

    /** What an amendment keeps of the signed report it replaces. */
    public record ReportSnapshot(String findings, String impression, Instant signedAt, String reportedByName) {
    }

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;
    private final IpdService ipd;
    private final BillingService billing;
    private final ClinicalAmendments amendments;
    private final FormFService formF;

    public RadiologyService(JdbcTemplate jdbc, CounterService counters, AuditService audit, IpdService ipd,
                            BillingService billing, ClinicalAmendments amendments, FormFService formF) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
        this.ipd = ipd;
        this.billing = billing;
        this.amendments = amendments;
        this.formF = formF;
    }

    // ------------------------------------------------------------------ catalogue

    @Transactional(readOnly = true)
    public List<StudyView> studies(boolean all) {
        UUID h = CurrentUser.get().hospitalId();
        return jdbc.query("SELECT * FROM imaging_studies WHERE hospital_id = ?" + (all ? "" : " AND active")
                + " ORDER BY CASE modality WHEN 'XRAY' THEN 0 WHEN 'USG' THEN 1 ELSE 2 END, sort_order, name",
                (rs, i) -> new StudyView(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("modality"),
                        Db.money(rs, "price"), rs.getBoolean("obstetric"), rs.getString("template_findings"),
                        rs.getString("template_impression"), rs.getBoolean("active"), rs.getInt("sort_order")), h);
    }

    @Transactional
    public StudyView createStudy(StudyRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        checkStudy(r);
        requireUniqueName(h, r.name().trim(), null);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO imaging_studies (id, hospital_id, name, modality, price, obstetric, template_findings,
                    template_impression, active, sort_order)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, r.name().trim(), r.modality(), r.price(), r.obstetric(), blankToNull(r.templateFindings()),
                blankToNull(r.templateImpression()), r.active() == null || r.active(), r.sortOrder() == null ? 0 : r.sortOrder());
        audit.record(h, me.userId(), "IMAGING_STUDY_ADDED", "IMAGING_STUDY", id, r.name().trim() + ", Rs " + r.price());
        return study(h, id);
    }

    @Transactional
    public StudyView updateStudy(UUID id, StudyRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        StudyView before = study(h, id);
        checkStudy(r);
        requireUniqueName(h, r.name().trim(), id);
        jdbc.update("""
                UPDATE imaging_studies SET name = ?, modality = ?, price = ?, obstetric = ?, template_findings = ?,
                    template_impression = ?, active = ?, sort_order = ?, updated_at = ?
                WHERE id = ? AND hospital_id = ?
                """, r.name().trim(), r.modality(), r.price(), r.obstetric(), blankToNull(r.templateFindings()),
                blankToNull(r.templateImpression()), r.active() == null || r.active(),
                r.sortOrder() == null ? before.sortOrder() : r.sortOrder(), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "IMAGING_STUDY_CHANGED", "IMAGING_STUDY", id, before.name() + ": Rs "
                + before.price() + " -> Rs " + r.price() + (before.obstetric() != r.obstetric() ? ", obstetric " + r.obstetric() : ""));
        return study(h, id);
    }

    /** Doctors keep the normal-report templates; a template only fills an empty report, it never changes one. */
    @Transactional
    public StudyView updateTemplate(UUID id, TemplateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        StudyView before = study(h, id);
        jdbc.update("UPDATE imaging_studies SET template_findings = ?, template_impression = ?, updated_at = ? "
                        + "WHERE id = ? AND hospital_id = ?",
                blankToNull(r.templateFindings()), blankToNull(r.templateImpression()), Db.ts(Instant.now()), id, h);
        audit.record(h, me.userId(), "IMAGING_TEMPLATE_CHANGED", "IMAGING_STUDY", id, before.name());
        return study(h, id);
    }

    private void checkStudy(StudyRequest r) {
        if (r.obstetric() && !"USG".equals(r.modality())) {
            throw new BadRequestException("Only an ultrasound can be marked as an obstetric ultrasound (Form F).");
        }
    }

    private void requireUniqueName(UUID h, String name, UUID except) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM imaging_studies WHERE hospital_id = ? AND lower(name) = lower(?) "
                + "AND id IS DISTINCT FROM CAST(? AS uuid)", Integer.class, h, name, except);
        if (n != null && n > 0) {
            throw new ConflictException("A study with this name is already in the list.");
        }
    }

    private StudyView study(UUID h, UUID id) {
        List<StudyView> list = jdbc.query("SELECT * FROM imaging_studies WHERE id = ? AND hospital_id = ?",
                (rs, i) -> new StudyView(Db.uuid(rs, "id"), rs.getString("name"), rs.getString("modality"),
                        Db.money(rs, "price"), rs.getBoolean("obstetric"), rs.getString("template_findings"),
                        rs.getString("template_impression"), rs.getBoolean("active"), rs.getInt("sort_order")), id, h);
        if (list.isEmpty()) {
            throw new NotFoundException("Study not found");
        }
        return list.get(0);
    }

    // ------------------------------------------------------------------ settings

    @Transactional(readOnly = true)
    public SettingsView settings() {
        UUID h = CurrentUser.get().hospitalId();
        Map<String, Object> r = jdbc.queryForMap("""
                SELECT h.name, h.address, s.pcpndt_registration_number, s.appropriate_authority
                FROM hospitals h LEFT JOIN radiology_settings s ON s.hospital_id = h.id WHERE h.id = ?
                """, h);
        return new SettingsView((String) r.get("name"), (String) r.get("address"),
                (String) r.get("pcpndt_registration_number"), (String) r.get("appropriate_authority"));
    }

    @Transactional
    public SettingsView saveSettings(SettingsRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        SettingsView before = settings();
        jdbc.update("""
                INSERT INTO radiology_settings (hospital_id, pcpndt_registration_number, appropriate_authority, updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (hospital_id) DO UPDATE SET pcpndt_registration_number = EXCLUDED.pcpndt_registration_number,
                    appropriate_authority = EXCLUDED.appropriate_authority, updated_by = EXCLUDED.updated_by,
                    updated_at = EXCLUDED.updated_at
                """, h, blankToNull(r.pcpndtRegistrationNumber()), blankToNull(r.appropriateAuthority()), me.userId(),
                Db.ts(Instant.now()));
        audit.record(h, me.userId(), "PCPNDT_SETTINGS_CHANGED", "HOSPITAL", h, "Registration "
                + before.pcpndtRegistrationNumber() + " -> " + blankToNull(r.pcpndtRegistrationNumber()));
        return settings();
    }

    // ------------------------------------------------------------------ ordering

    /**
     * A doctor orders from an OPD consultation (billed on the visit's OPD bill) or on an admission (charged to the
     * inpatient bill). Reception and the admin book a walk-in or referred study, which gets its own bill.
     */
    @Transactional
    public OrderResult order(OrderRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        if (r.studyIds().stream().distinct().count() != r.studyIds().size()) {
            throw new BadRequestException("Each study can be ordered once at a time.");
        }
        Map<String, Object> patient = jdbc.queryForList(
                "SELECT id, gender FROM patients WHERE id = ? AND hospital_id = ?", r.patientId(), h).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Patient not found"));
        String source;
        UUID doctorId = null;
        UUID appointmentId = null;
        if (me.role() == Role.DOCTOR) {
            doctorId = myDoctorId(me);
            if ((r.consultationId() == null) == (r.admissionId() == null)) {
                throw new BadRequestException("Order imaging from the patient's consultation or admission.");
            }
            if (r.consultationId() != null) {
                List<Map<String, Object>> c = jdbc.queryForList(
                        "SELECT patient_id, doctor_id, appointment_id FROM consultations WHERE id = ? AND hospital_id = ?",
                        r.consultationId(), h);
                if (c.isEmpty()) throw new NotFoundException("Consultation not found");
                if (!r.patientId().equals(c.get(0).get("patient_id"))) {
                    throw new BadRequestException("This consultation is for another patient.");
                }
                if (!doctorId.equals(c.get(0).get("doctor_id"))) {
                    throw new AccessDeniedException("Only the treating doctor can order from this consultation");
                }
                appointmentId = (UUID) c.get(0).get("appointment_id");
                source = "OPD";
            } else {
                Integer open = jdbc.queryForObject("""
                        SELECT count(*) FROM admissions WHERE id = ? AND hospital_id = ? AND patient_id = ? AND status = 'ADMITTED'
                        """, Integer.class, r.admissionId(), h, r.patientId());
                if (open == null || open == 0) {
                    throw new BadRequestException("Imaging can only be ordered on a current admission.");
                }
                source = "IPD";
            }
        } else {
            if (r.consultationId() != null || r.admissionId() != null) {
                throw new AccessDeniedException("Only a doctor orders imaging from a consultation or an admission");
            }
            List<String> beds = jdbc.queryForList("""
                    SELECT b.code FROM admissions a JOIN beds b ON b.id = a.bed_id
                    WHERE a.hospital_id = ? AND a.patient_id = ? AND a.status = 'ADMITTED'
                    """, String.class, h, r.patientId());
            if (!beds.isEmpty()) {
                throw new BadRequestException("This patient is admitted (bed " + beds.get(0) + "). The ward doctor orders the "
                        + "study from the admission, so it goes on the inpatient bill.");
            }
            if (!r.selfReferred() && blank(r.referringDoctorName())) {
                throw new BadRequestException("Enter the referring doctor's name and address, or tick self-referred.");
            }
            source = "WALK_IN";
        }
        List<Map<String, Object>> studies = new ArrayList<>();
        for (UUID studyId : r.studyIds()) {
            List<Map<String, Object>> s = jdbc.queryForList(
                    "SELECT id, name, modality, price, obstetric FROM imaging_studies WHERE id = ? AND hospital_id = ? AND active",
                    studyId, h);
            if (s.isEmpty()) {
                throw new NotFoundException("Study not found");
            }
            if (Boolean.TRUE.equals(s.get(0).get("obstetric")) && !"FEMALE".equals(patient.get("gender"))) {
                throw new BadRequestException("An obstetric ultrasound is only for a pregnant woman.");
            }
            studies.add(s.get(0));
        }

        Instant now = Instant.now();
        List<UUID> ids = new ArrayList<>();
        List<RadiologyBilling.Billable> billables = new ArrayList<>();
        for (Map<String, Object> s : studies) {
            UUID id = insertOrder(h, r.patientId(), s, source, r.consultationId(), r.admissionId(), doctorId,
                    "WALK_IN".equals(source) && !r.selfReferred() ? blankToNull(r.referringDoctorName()) : null,
                    "WALK_IN".equals(source) && !r.selfReferred() ? blankToNull(r.referringDoctorAddress()) : null,
                    "WALK_IN".equals(source) && r.selfReferred(), blankToNull(r.clinicalNote()), r.urgent(), me.userId(), now);
            ids.add(id);
            billables.add(new RadiologyBilling.Billable(id, RadiologyBilling.lineText((String) s.get("name")),
                    (BigDecimal) s.get("price")));
            audit.record(h, me.userId(), "IMAGING_ORDERED", "IMAGING_ORDER", id, s.get("name") + " (" + source + ")");
            if (Boolean.TRUE.equals(s.get("obstetric"))) {
                String[] referral = referral(h, source, doctorId, r);
                formF.createFor(h, me.userId(), id, r.patientId(), referral[0], referral[1],
                        "WALK_IN".equals(source) && r.selfReferred());
            }
        }

        String billedTo;
        String invoiceNumber = null;
        BigDecimal total = billables.stream().map(RadiologyBilling.Billable::price).reduce(BigDecimal.ZERO, BigDecimal::add);
        String message;
        switch (source) {
            case "IPD" -> {
                for (RadiologyBilling.Billable b : billables) {
                    ipd.chargeFromModule(h, r.admissionId(), "RADIOLOGY", b.description(), 1, b.price(), b.orderId(), me.userId());
                    jdbc.update("UPDATE imaging_orders SET ipd_charged = TRUE WHERE id = ? AND hospital_id = ?", b.orderId(), h);
                }
                billedTo = "ADMISSION";
                message = "Charged to the inpatient bill.";
            }
            case "OPD" -> {
                billing.addOrderedImaging(h, me.userId(), appointmentId);
                List<String> numbers = jdbc.queryForList("""
                        SELECT i.invoice_number FROM imaging_orders o JOIN invoices i ON i.id = o.invoice_id
                        WHERE o.id = ? AND o.hospital_id = ?
                        """, String.class, ids.get(0), h);
                invoiceNumber = numbers.isEmpty() ? null : numbers.get(0);
                billedTo = invoiceNumber == null ? "OPD_BILL_PENDING" : "OPD_BILL";
                message = invoiceNumber == null ? "Goes on the visit's OPD bill when the cashier makes it."
                        : "Added to the visit's OPD bill " + invoiceNumber + ".";
            }
            default -> {
                BillingService.ImagingBill bill = billing.createImagingBill(h, me.userId(), r.patientId(), billables);
                invoiceNumber = bill.invoiceNumber();
                total = bill.total();
                billedTo = "WALK_IN_BILL";
                message = "Bill " + bill.invoiceNumber() + " made. Send the patient to the cash counter.";
            }
        }
        List<OrderSummary> out = new ArrayList<>();
        for (UUID id : ids) {
            out.add(summary(h, id));
        }
        return new OrderResult(out, billedTo, invoiceNumber, total, message);
    }

    /** Who referred her, for Form F: the hospital's own doctor for OPD and IPD, the outside doctor for a walk-in. */
    private String[] referral(UUID h, String source, UUID doctorId, OrderRequest r) {
        if ("WALK_IN".equals(source)) {
            return new String[]{blankToNull(r.referringDoctorName()), blankToNull(r.referringDoctorAddress())};
        }
        Map<String, Object> d = jdbc.queryForMap("""
                SELECT d.full_name, d.qualification, h.name AS hospital, h.address FROM doctors d
                JOIN hospitals h ON h.id = d.hospital_id WHERE d.id = ? AND d.hospital_id = ?
                """, doctorId, h);
        String name = d.get("full_name") + (d.get("qualification") == null ? "" : " (" + d.get("qualification") + ")");
        String address = d.get("hospital") + (d.get("address") == null ? "" : ", " + d.get("address"));
        return new String[]{name, address.length() > 300 ? address.substring(0, 300) : address};
    }

    /** Inserts one order and returns its id. Also used by the demo data. */
    public UUID insertOrder(UUID h, UUID patientId, Map<String, Object> study, String source, UUID consultationId,
                            UUID admissionId, UUID doctorId, String referringName, String referringAddress,
                            boolean selfReferred, String clinicalNote, boolean urgent, UUID userId, Instant at) {
        String fy = IndiaTime.financialYear(IndiaTime.dateOf(at));
        String number = "RAD/" + fy + "/" + String.format("%06d", counters.next(h, "RAD:" + fy));
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO imaging_orders (id, hospital_id, order_number, patient_id, study_id, study_name, modality,
                    obstetric, price, source, consultation_id, admission_id, ordering_doctor_id, referring_doctor_name,
                    referring_doctor_address, self_referred, clinical_note, urgent, ordered_by, ordered_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, number, patientId, study.get("id"), study.get("name"), study.get("modality"),
                study.get("obstetric"), study.get("price"), source, consultationId, admissionId, doctorId, referringName,
                referringAddress, selfReferred, clinicalNote, urgent, userId, Db.ts(at));
        return id;
    }

    // ------------------------------------------------------------------ worklist and detail

    @Transactional(readOnly = true)
    public List<OrderSummary> worklist(String status, LocalDate date, UUID patientId, UUID admissionId, UUID consultationId) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder(ORDER_SQL).append(" WHERE o.hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (patientId != null) {
            sql.append(" AND o.patient_id = ?");
            args.add(patientId);
        } else if (admissionId != null) {
            sql.append(" AND o.admission_id = ?");
            args.add(admissionId);
        } else if (consultationId != null) {
            sql.append(" AND o.consultation_id = ?");
            args.add(consultationId);
        } else if (status != null && !status.isBlank()) {
            if (!List.of("ORDERED", "PERFORMED", "REPORTED").contains(status)) {
                throw new BadRequestException("Unknown status");
            }
            sql.append(" AND o.status = ?");
            args.add(status);
            if ("REPORTED".equals(status)) {
                LocalDate day = date == null ? IndiaTime.today() : date;
                sql.append(" AND o.signed_at >= ? AND o.signed_at < ?");
                args.add(Db.ts(IndiaTime.startOf(day)));
                args.add(Db.ts(IndiaTime.startOf(day.plusDays(1))));
            }
        } else {
            LocalDate day = date == null ? IndiaTime.today() : date;
            sql.append(" AND (o.status IN ('ORDERED', 'PERFORMED') OR (o.signed_at >= ? AND o.signed_at < ?))");
            args.add(Db.ts(IndiaTime.startOf(day)));
            args.add(Db.ts(IndiaTime.startOf(day.plusDays(1))));
        }
        sql.append(" ORDER BY CASE o.status WHEN 'ORDERED' THEN 0 WHEN 'PERFORMED' THEN 1 ELSE 2 END,")
                .append(" CASE WHEN o.urgent THEN 0 ELSE 1 END, o.ordered_at DESC LIMIT 300");
        return jdbc.query(sql.toString(), (rs, i) -> summary(rs), args.toArray());
    }

    @Transactional(readOnly = true)
    public OrderDetail detail(UUID id) {
        return detail(CurrentUser.get(), id);
    }

    /** The printed report; every print is in the audit log. */
    @Transactional
    public OrderDetail print(UUID id) {
        CurrentUser me = CurrentUser.get();
        OrderDetail d = detail(me, id);
        audit.record(me.hospitalId(), me.userId(), "IMAGING_REPORT_PRINTED", "IMAGING_ORDER", id,
                d.order().orderNumber() + (d.order().signedAt() == null ? " (not signed)" : ""));
        return d;
    }

    private OrderDetail detail(CurrentUser me, UUID id) {
        UUID h = me.hospitalId();
        OrderSummary s = summary(h, id);
        Map<String, Object> o = jdbc.queryForMap("""
                SELECT o.consultation_id, o.admission_id, o.clinical_note, o.referring_doctor_name, o.referring_doctor_address,
                       o.self_referred, o.findings, o.impression, o.report_saved_at, o.performing_doctor_id,
                       st.template_findings, st.template_impression, rd.full_name AS rd_name, rd.qualification AS rd_qual,
                       rd.registration_number AS rd_reg, pd.full_name AS pd_name
                FROM imaging_orders o JOIN imaging_studies st ON st.id = o.study_id
                LEFT JOIN doctors rd ON rd.id = o.reporting_doctor_id
                LEFT JOIN doctors pd ON pd.id = o.performing_doctor_id
                WHERE o.id = ? AND o.hospital_id = ?
                """, id, h);
        boolean doctor = me.role() == Role.DOCTOR;
        boolean signed = "REPORTED".equals(s.status());
        // Only doctors see a report before it is signed.
        boolean showReport = doctor || signed;
        UUID myDoctor = doctor ? myDoctorIdOrNull(me) : null;
        boolean canPerform = "ORDERED".equals(s.status()) && ("USG".equals(s.modality()) ? doctor && myDoctor != null
                : me.role() == Role.LAB_TECH || me.role() == Role.NURSE)
                && (!s.obstetric() || s.formFDeclarationRecorded());
        boolean canReport = doctor && myDoctor != null && "PERFORMED".equals(s.status())
                && (!"USG".equals(s.modality()) || myDoctor.equals(o.get("performing_doctor_id")));
        return new OrderDetail(s, (UUID) o.get("consultation_id"), (UUID) o.get("admission_id"), (String) o.get("clinical_note"),
                (String) o.get("referring_doctor_name"), (String) o.get("referring_doctor_address"),
                Boolean.TRUE.equals(o.get("self_referred")),
                showReport ? (String) o.get("findings") : null, showReport ? (String) o.get("impression") : null,
                showReport ? FormFService.toInstant(o.get("report_saved_at")) : null,
                doctor ? (String) o.get("template_findings") : null, doctor ? (String) o.get("template_impression") : null,
                (String) o.get("rd_name"), (String) o.get("rd_qual"), (String) o.get("rd_reg"), (String) o.get("pd_name"),
                canPerform, canReport, doctor && signed, s.obstetric() ? FormFService.SEX_NOTICE : null,
                showReport ? amendments.list(h, "IMAGING_REPORT", id) : List.of());
    }

    // ------------------------------------------------------------------ performing and reporting

    /**
     * Marks the study done. An X-ray by the X-ray technician (lab staff) or a nurse; an ultrasound by a doctor. An
     * obstetric ultrasound needs Form F Section A and the woman's declaration first.
     */
    @Transactional
    public OrderDetail perform(UUID id) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> o = lock(h, id);
        if (!"ORDERED".equals(o.get("status"))) {
            throw new BadRequestException("This study is already marked done.");
        }
        UUID doctorId = null;
        if ("USG".equals(o.get("modality"))) {
            if (me.role() != Role.DOCTOR) {
                throw new AccessDeniedException("An ultrasound is done and reported by a doctor");
            }
            doctorId = myDoctorId(me);
        } else if (me.role() != Role.LAB_TECH && me.role() != Role.NURSE) {
            throw new AccessDeniedException("An X-ray is marked done by the X-ray technician or a nurse");
        }
        boolean obstetric = Boolean.TRUE.equals(o.get("obstetric"));
        if (obstetric) {
            formF.requireReadyForScan(h, id);
        }
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE imaging_orders SET status = 'PERFORMED', performed_at = ?, performed_by = ?, performing_doctor_id = ?,
                    version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(now), me.userId(), doctorId, id, h);
        if (obstetric) {
            formF.recordPerformed(h, id, doctorId, IndiaTime.dateOf(now));
        }
        audit.record(h, me.userId(), "IMAGING_PERFORMED", "IMAGING_ORDER", id, (String) o.get("order_number"));
        return detail(me, id);
    }

    /** Saves the report as a draft; it can be changed freely until it is signed. */
    @Transactional
    public OrderDetail saveReport(UUID id, ReportRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        UUID doctorId = myDoctorId(me);
        Map<String, Object> o = lock(h, id);
        requireReportable(o, doctorId);
        jdbc.update("""
                UPDATE imaging_orders SET findings = ?, impression = ?, report_saved_at = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, blankToNull(r.findings()), blankToNull(r.impression()), Db.ts(Instant.now()), id, h);
        return detail(me, id);
    }

    /** Signs the report. After this it is only corrected by amendment. */
    @Transactional
    public OrderDetail sign(UUID id, ReportRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        UUID doctorId = myDoctorId(me);
        Map<String, Object> o = lock(h, id);
        requireReportable(o, doctorId);
        if (blank(r.findings()) || blank(r.impression())) {
            throw new BadRequestException("Write the findings and the impression before signing the report.");
        }
        if (Boolean.TRUE.equals(o.get("obstetric"))) {
            formF.requireFinished(h, id);
        }
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE imaging_orders SET findings = ?, impression = ?, report_saved_at = ?, status = 'REPORTED', signed_at = ?,
                    reported_by = ?, reporting_doctor_id = ?, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, r.findings().trim(), r.impression().trim(), Db.ts(now), Db.ts(now), me.userId(), doctorId, id, h);
        audit.record(h, me.userId(), "IMAGING_REPORT_SIGNED", "IMAGING_ORDER", id, (String) o.get("order_number"));
        return detail(me, id);
    }

    /** A correction to a signed report: needs a reason and keeps the version it replaces. */
    @Transactional
    public OrderDetail amend(UUID id, AmendRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        myDoctorId(me);
        Map<String, Object> o = lock(h, id);
        if (!"REPORTED".equals(o.get("status"))) {
            throw new BadRequestException("This report is not signed yet: save the draft instead.");
        }
        String reason = ClinicalAmendments.requireReason(r.reason(), "report");
        if (blank(r.findings()) || blank(r.impression())) {
            throw new BadRequestException("A signed report must keep its findings and impression.");
        }
        String reportedBy = o.get("reported_by") == null ? null : jdbc.queryForList(
                "SELECT full_name FROM user_accounts WHERE id = ?", String.class, o.get("reported_by")).stream().findFirst().orElse(null);
        amendments.record(me, "IMAGING_REPORT", id, reason, new ReportSnapshot((String) o.get("findings"),
                (String) o.get("impression"), FormFService.toInstant(o.get("signed_at")), reportedBy));
        jdbc.update("""
                UPDATE imaging_orders SET findings = ?, impression = ?, amendment_count = amendment_count + 1, version = version + 1
                WHERE id = ? AND hospital_id = ?
                """, r.findings().trim(), r.impression().trim(), id, h);
        audit.record(h, me.userId(), "IMAGING_REPORT_AMENDED", "IMAGING_ORDER", id, o.get("order_number") + ": " + reason);
        return detail(me, id);
    }

    private void requireReportable(Map<String, Object> o, UUID doctorId) {
        switch ((String) o.get("status")) {
            case "ORDERED" -> throw new BadRequestException("Mark the study done before writing its report.");
            case "REPORTED" -> throw new BadRequestException("This report is signed and cannot be edited. Correct it by "
                    + "amendment, with a reason.");
            default -> {
            }
        }
        if ("USG".equals(o.get("modality")) && !doctorId.equals(o.get("performing_doctor_id"))) {
            throw new AccessDeniedException("An ultrasound is reported by the doctor who did it");
        }
    }

    // ------------------------------------------------------------------ helpers

    private static final String ORDER_SQL = """
            SELECT o.id, o.order_number, o.status, o.modality, o.obstetric, o.study_name, o.price, o.patient_id,
                   p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth, p.gender,
                   o.source, b.code AS bed_code, od.full_name AS ordering_doctor_name, o.referring_doctor_name,
                   o.self_referred, o.urgent, o.ordered_at, o.performed_at, up.full_name AS performed_by_name,
                   o.signed_at, ur.full_name AS reported_by_name, f.id AS form_f_id, f.status AS form_f_status,
                   f.serial_number AS form_f_serial, f.declaration_signed AS form_f_consent, o.invoice_id, o.ipd_charged,
                   i.invoice_number, o.amendment_count
            FROM imaging_orders o
            JOIN patients p ON p.id = o.patient_id AND p.hospital_id = o.hospital_id
            LEFT JOIN doctors od ON od.id = o.ordering_doctor_id
            LEFT JOIN admissions a ON a.id = o.admission_id
            LEFT JOIN beds b ON b.id = a.bed_id
            LEFT JOIN user_accounts up ON up.id = o.performed_by
            LEFT JOIN user_accounts ur ON ur.id = o.reported_by
            LEFT JOIN invoices i ON i.id = o.invoice_id
            LEFT JOIN form_f f ON f.order_id = o.id
            """;

    private OrderSummary summary(UUID h, UUID id) {
        List<OrderSummary> list = jdbc.query(ORDER_SQL + " WHERE o.id = ? AND o.hospital_id = ?", (rs, i) -> summary(rs), id, h);
        if (list.isEmpty()) {
            throw new NotFoundException("Imaging order not found");
        }
        return list.get(0);
    }

    private static OrderSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        String source = rs.getString("source");
        String referredBy = "WALK_IN".equals(source)
                ? (rs.getBoolean("self_referred") ? "Self-referred" : rs.getString("referring_doctor_name"))
                : rs.getString("ordering_doctor_name");
        return new OrderSummary(Db.uuid(rs, "id"), rs.getString("order_number"), rs.getString("status"),
                rs.getString("modality"), rs.getBoolean("obstetric"), rs.getString("study_name"), Db.money(rs, "price"),
                Db.uuid(rs, "patient_id"), rs.getString("patient_name"), rs.getString("uhid"),
                Db.ageOn(Db.date(rs, "date_of_birth"), IndiaTime.today()), rs.getString("gender"), source,
                rs.getString("bed_code"), rs.getString("ordering_doctor_name"), referredBy, rs.getBoolean("urgent"),
                Db.instant(rs, "ordered_at"), Db.instant(rs, "performed_at"), rs.getString("performed_by_name"),
                Db.instant(rs, "signed_at"), rs.getString("reported_by_name"), Db.uuid(rs, "form_f_id"),
                rs.getString("form_f_status"), rs.getString("form_f_serial"), rs.getBoolean("form_f_consent"),
                Db.uuid(rs, "invoice_id") != null || rs.getBoolean("ipd_charged"), rs.getString("invoice_number"),
                rs.getInt("amendment_count"));
    }

    private Map<String, Object> lock(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM imaging_orders WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Imaging order not found");
        }
        return rows.get(0);
    }

    private UUID myDoctorId(CurrentUser me) {
        UUID id = myDoctorIdOrNull(me);
        if (id == null) {
            throw new AccessDeniedException("No doctor profile is linked to your account");
        }
        return id;
    }

    private UUID myDoctorIdOrNull(CurrentUser me) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM doctors WHERE user_id = ? AND hospital_id = ?", UUID.class,
                me.userId(), me.hospitalId());
        return ids.isEmpty() ? null : ids.get(0);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
