package com.medicore.hms.ward;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import com.medicore.hms.ward.WardSupport.Admission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The ward vitals chart: sets of observations at the time they were taken, each with its NEWS2 worked out here, and
 * intake and output added up per shift with the 24-hour balance. Nurses and doctors record; an entry is never edited
 * or deleted: a correction is an amendment with a reason that keeps the previous version.
 *
 * <p>Patients in ICU and PICU beds are charted hourly on the ICU chart instead, so this chart refuses new entries for
 * them (their earlier ward entries stay readable).
 */
@Service
public class WardVitalsService {

    static final Duration LATE_ENTRY_LIMIT = Duration.ofHours(48);

    // ------------------------------------------------------------------ requests

    public record VitalsRequest(
            Instant takenAt,
            @DecimalMin(value = "30.0", message = "Temperature must be between 30.0 and 43.0 °C")
            @DecimalMax(value = "43.0", message = "Temperature must be between 30.0 and 43.0 °C")
            @Digits(integer = 2, fraction = 1, message = "Temperature takes one decimal place") BigDecimal temperatureC,
            @Min(value = 20, message = "Pulse must be between 20 and 250 a minute")
            @Max(value = 250, message = "Pulse must be between 20 and 250 a minute") Integer pulse,
            @Min(value = 40, message = "Upper BP must be between 40 and 300")
            @Max(value = 300, message = "Upper BP must be between 40 and 300") Integer bpSystolic,
            @Min(value = 20, message = "Lower BP must be between 20 and 200")
            @Max(value = 200, message = "Lower BP must be between 20 and 200") Integer bpDiastolic,
            @Min(value = 4, message = "Respiratory rate must be between 4 and 70 a minute")
            @Max(value = 70, message = "Respiratory rate must be between 4 and 70 a minute") Integer respRate,
            @Min(value = 50, message = "SpO₂ must be between 50 and 100%")
            @Max(value = 100, message = "SpO₂ must be between 50 and 100%") Integer spo2,
            Boolean onOxygen,
            @DecimalMin(value = "0.5", message = "Oxygen flow must be between 0.5 and 60 litres a minute")
            @DecimalMax(value = "60", message = "Oxygen flow must be between 0.5 and 60 litres a minute")
            @Digits(integer = 2, fraction = 1, message = "Oxygen flow takes one decimal place") BigDecimal oxygenLpm,
            @Pattern(regexp = "ALERT|CONFUSION|VOICE|PAIN|UNRESPONSIVE", message = "Choose alert, new confusion, voice, pain or unresponsive")
            String consciousness,
            @Min(value = 0, message = "Pain score is 0 to 10") @Max(value = 10, message = "Pain score is 0 to 10") Integer painScore,
            @Min(value = 20, message = "Blood sugar must be between 20 and 600 mg/dL")
            @Max(value = 600, message = "Blood sugar must be between 20 and 600 mg/dL") Integer bloodSugar,
            @DecimalMin(value = "0.5", message = "Weight must be between 0.5 and 250 kg")
            @DecimalMax(value = "250", message = "Weight must be between 0.5 and 250 kg")
            @Digits(integer = 3, fraction = 1, message = "Weight takes one decimal place") BigDecimal weightKg,
            @Size(max = 500) String note) {
    }

    /** A correction: the whole corrected entry, or "entered in error" (wrong patient), always with a reason. */
    public record AmendVitalsRequest(@Valid VitalsRequest values, boolean enteredInError,
                                     @NotBlank(message = "Give a reason for the correction") @Size(max = 300) String reason) {
    }

    public record ScaleRequest(@Min(1) @Max(2) int scale, @NotBlank(message = "Give the reason, for example hypercapnic respiratory failure (COPD)")
                               @Size(max = 300) String reason) {
    }

    public record FluidRequest(@Pattern(regexp = "MORNING|EVENING|NIGHT") String shift, LocalDate shiftDate,
                               @Min(0) @Max(10000) Integer oralMl, @Min(0) @Max(10000) Integer ivMl,
                               @Min(0) @Max(10000) Integer otherInMl, @Min(0) @Max(10000) Integer urineMl,
                               @Min(0) @Max(10000) Integer drainMl, @Min(0) @Max(10000) Integer vomitMl,
                               @Min(0) @Max(10000) Integer otherOutMl, @Size(max = 300) String note) {
    }

    public record AmendFluidRequest(@Valid FluidRequest values,
                                    @NotBlank(message = "Give a reason for the correction") @Size(max = 300) String reason) {
    }

    // ------------------------------------------------------------------ views

    public record News2View(Integer score, boolean complete, String risk, boolean anySingleThree, Map<String, Integer> parts,
                            List<String> missing) {
        static News2View of(News2.Result r) {
            return new News2View(r.score(), r.complete(), r.risk() == null ? null : r.risk().name(), r.anySingleThree(),
                    r.parts(), r.missing());
        }
    }

    public record VitalsEntry(UUID id, Instant takenAt, BigDecimal temperatureC, Integer pulse, Integer bpSystolic,
                              Integer bpDiastolic, Integer respRate, Integer spo2, Boolean onOxygen, BigDecimal oxygenLpm,
                              String consciousness, Integer painScore, Integer bloodSugar, BigDecimal weightKg, String note,
                              int spo2Scale, News2View news2, boolean enteredInError, String recordedByName,
                              String recordedByRole, Instant createdAt, int amendmentCount) {
    }

    public record ScaleView(int scale, String reason, String setByName, Instant setAt) {
    }

    public record FluidEntry(UUID id, Integer oralMl, Integer ivMl, Integer otherInMl, Integer urineMl, Integer drainMl,
                             Integer vomitMl, Integer otherOutMl, int totalIn, int totalOut, String note,
                             String recordedByName, Instant createdAt, int amendmentCount) {
    }

    public record FluidShift(String shift, Instant start, Instant end, FluidEntry entry) {
    }

    public record FluidDay(LocalDate date, List<FluidShift> shifts, int totalIn, int totalOut, int balance, boolean allShifts) {
    }

    public record VitalsChart(UUID admissionId, String patientName, String uhid, int age, String gender, String bedCode,
                              String wardName, boolean open, boolean inIcu, boolean canRecord, boolean canSetScale,
                              int spo2Scale, List<ScaleView> scaleHistory, boolean news2Applies, String news2Note,
                              VitalsEntry latestFullSet, Instant nextDueAt,
                              boolean overdue, Shifts.Slot currentShift, List<VitalsEntry> entries, List<FluidDay> fluidDays) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ClinicalAmendments amendments;
    private final WardSupport support;

    public WardVitalsService(JdbcTemplate jdbc, AuditService audit, ClinicalAmendments amendments, WardSupport support) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.amendments = amendments;
        this.support = support;
    }

    // ------------------------------------------------------------------ the chart

    @Transactional(readOnly = true)
    public VitalsChart chart(UUID admissionId, Integer days) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Admission a = support.admission(h, admissionId);
        int span = days == null ? 7 : Math.max(1, Math.min(days, 30));
        Instant now = Instant.now();
        Shifts shifts = support.shifts(h);
        Shifts.Slot current = shifts.at(now);
        LocalDate firstDay = current.date().minusDays(span - 1L);
        Instant from = shifts.dayStart(firstDay);

        List<VitalsEntry> entries = entries(h, "v.admission_id = ? AND v.taken_at >= ?", admissionId, Db.ts(from));
        VitalsEntry latestFull = latestFullSet(h, admissionId);
        String exclusion = news2Exclusion(h, a);
        Instant nextDue = nextDue(a, latestFull, exclusion == null);

        Map<String, FluidEntry> fluids = new LinkedHashMap<>();
        for (Map<String, Object> f : jdbc.queryForList("""
                SELECT f.*, u.full_name FROM ward_fluid_shifts f LEFT JOIN user_accounts u ON u.id = f.recorded_by
                WHERE f.admission_id = ? AND f.hospital_id = ? AND f.shift_date >= ?
                """, admissionId, h, firstDay)) {
            fluids.put(WardSupport.date(f.get("shift_date")) + "|" + f.get("shift"), fluidEntry(f));
        }
        List<FluidDay> fluidDays = new ArrayList<>();
        for (LocalDate d = current.date(); !d.isBefore(firstDay); d = d.minusDays(1)) {
            List<FluidShift> cells = new ArrayList<>();
            int in = 0, out = 0;
            boolean all = true;
            for (String s : Shifts.NAMES) {
                Shifts.Slot slot = shifts.slot(d, s);
                FluidEntry e = fluids.get(d + "|" + s);
                if (e == null) all = false;
                else {
                    in += e.totalIn();
                    out += e.totalOut();
                }
                if (slot.start().isAfter(now) && e == null) continue;
                cells.add(new FluidShift(s, slot.start(), slot.end(), e));
            }
            if (cells.isEmpty()) continue;
            fluidDays.add(new FluidDay(d, cells, in, out, in - out, all));
        }

        boolean canRecord = a.open() && !a.inIcu() && (me.role() == Role.NURSE || me.role() == Role.DOCTOR);
        List<ScaleView> scales = jdbc.query("""
                SELECT s.scale, s.reason, s.set_at, u.full_name FROM ward_spo2_scales s LEFT JOIN user_accounts u ON u.id = s.set_by
                WHERE s.admission_id = ? AND s.hospital_id = ? ORDER BY s.set_at DESC
                """, (rs, i) -> new ScaleView(rs.getInt("scale"), rs.getString("reason"), rs.getString("full_name"),
                Db.instant(rs, "set_at")), admissionId, h);
        return new VitalsChart(admissionId, a.patientName(), a.uhid(), a.age(), a.gender(), a.bedCode(), a.wardName(), a.open(),
                a.inIcu(), canRecord, a.open() && me.role() == Role.DOCTOR, scales.isEmpty() ? 1 : scales.get(0).scale(), scales,
                exclusion == null, exclusion, latestFull, nextDue, nextDue != null && a.open() && !a.inIcu() && nextDue.isBefore(now), current, entries, fluidDays);
    }

    /**
     * NEWS2 is for adults: the RCP does not validate it for children under 16 or in pregnancy (the paediatric and
     * obstetric early-warning charts apply there). The score is still shown, but it raises no alert.
     */
    String news2Exclusion(UUID h, Admission a) {
        if (a.age() < 16) return "NEWS2 is for adults (16 and over). Use the paediatric early-warning chart for children.";
        Integer pregnant = jdbc.queryForObject(
                "SELECT count(*) FROM pregnancies WHERE patient_id = ? AND hospital_id = ? AND status = 'ONGOING'", Integer.class, a.patientId(), h);
        if (pregnant != null && pregnant > 0) return "NEWS2 is not used in pregnancy. Use the obstetric early-warning chart (MEOWS).";
        return null;
    }

    /**
     * The next full set is due by NEWS2's monitoring frequency (4-hourly where NEWS2 does not apply); with none yet,
     * an hour after admission.
     */
    static Instant nextDue(Admission a, VitalsEntry latestFull, boolean news2Applies) {
        if (latestFull == null) return a.admittedAt().plus(Duration.ofHours(1));
        if (!news2Applies) return latestFull.takenAt().plus(Duration.ofHours(4));
        News2View n = latestFull.news2();
        News2.Risk risk = n.risk() == null ? News2.Risk.LOW : News2.Risk.valueOf(n.risk());
        return latestFull.takenAt().plus(Duration.ofMinutes(News2.nextDueMinutes(n.score(), risk)));
    }

    VitalsEntry latestFullSet(UUID h, UUID admissionId) {
        List<VitalsEntry> rows = entries(h, "v.admission_id = ? AND v.news2_complete AND NOT v.entered_in_error", admissionId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    VitalsEntry latest(UUID h, UUID admissionId) {
        List<VitalsEntry> rows = entries(h, "v.admission_id = ? AND NOT v.entered_in_error", admissionId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Newest first. The where clause is fixed text from this class; values are bound. */
    private List<VitalsEntry> entries(UUID h, String where, Object... args) {
        List<Object> all = new ArrayList<>(List.of(args));
        all.add(h);
        return jdbc.query("""
                SELECT v.*, u.full_name, u.role AS user_role FROM ward_vitals v LEFT JOIN user_accounts u ON u.id = v.recorded_by
                WHERE %s AND v.hospital_id = ? ORDER BY v.taken_at DESC, v.created_at DESC LIMIT 1000
                """.formatted(where), (rs, i) -> {
            Integer rr = Db.integer(rs, "resp_rate"), spo2 = Db.integer(rs, "spo2"), sbp = Db.integer(rs, "bp_systolic");
            Integer pulse = Db.integer(rs, "pulse");
            Boolean o2 = (Boolean) rs.getObject("on_oxygen");
            BigDecimal temp = rs.getBigDecimal("temperature_c");
            String avpu = rs.getString("consciousness");
            int scale = rs.getInt("spo2_scale");
            News2.Result n = News2.score(new News2.Input(rr, spo2, o2, sbp, pulse, avpu, temp, scale));
            return new VitalsEntry(Db.uuid(rs, "id"), Db.instant(rs, "taken_at"), temp, pulse, sbp, Db.integer(rs, "bp_diastolic"),
                    rr, spo2, o2, rs.getBigDecimal("oxygen_lpm"), avpu, Db.integer(rs, "pain_score"), Db.integer(rs, "blood_sugar"),
                    rs.getBigDecimal("weight_kg"), rs.getString("note"), scale, News2View.of(n), rs.getBoolean("entered_in_error"),
                    rs.getString("full_name"), rs.getString("user_role"), Db.instant(rs, "created_at"), rs.getInt("amendment_count"));
        }, all.toArray());
    }

    // ------------------------------------------------------------------ recording

    @Transactional
    public VitalsChart record(UUID admissionId, VitalsRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Admission a = requireWardPatient(h, admissionId);
        Instant takenAt = checkTime(a, r.takenAt());
        Values v = values(r);
        int scale = currentScale(h, admissionId);
        News2.Result n = v.news2(scale);
        jdbc.update("""
                INSERT INTO ward_vitals (id, hospital_id, admission_id, taken_at, temperature_c, pulse, bp_systolic, bp_diastolic,
                    resp_rate, spo2, on_oxygen, oxygen_lpm, consciousness, pain_score, blood_sugar, weight_kg, note, spo2_scale,
                    news2_score, news2_complete, news2_risk, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, Db.ts(takenAt), r.temperatureC(), r.pulse(), r.bpSystolic(), r.bpDiastolic(),
                r.respRate(), r.spo2(), r.onOxygen(), v.oxygenLpm, r.consciousness(), r.painScore(), r.bloodSugar(), r.weightKg(),
                WardSupport.blankToNull(r.note()), scale, n.score(), n.complete(), n.risk() == null ? null : n.risk().name(),
                me.userId(), Db.ts(Instant.now()));
        if ((n.risk() == News2.Risk.MEDIUM || n.risk() == News2.Risk.HIGH) && news2Exclusion(h, a) == null) {
            audit.record(h, me.userId(), "NEWS2_" + n.risk().name(), "ADMISSION", admissionId, "NEWS2 " + n.score() + " at " + takenAt);
        }
        return chart(admissionId, null);
    }

    /** Corrects an entry: the previous version is kept with the reason. Nothing is ever deleted. */
    @Transactional
    public VitalsChart amend(UUID entryId, AmendVitalsRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM ward_vitals WHERE id = ? AND hospital_id = ? FOR UPDATE", entryId, h);
        if (rows.isEmpty()) throw new NotFoundException("Vitals entry not found");
        Map<String, Object> old = rows.get(0);
        UUID admissionId = (UUID) old.get("admission_id");
        Admission a = support.openAdmission(h, admissionId);
        if (Boolean.TRUE.equals(old.get("entered_in_error"))) throw new ConflictException("This entry is already struck out as entered in error");
        String reason = ClinicalAmendments.requireReason(r.reason(), "entry");
        Map<String, Object> previous = new LinkedHashMap<>();
        for (String k : List.of("taken_at", "temperature_c", "pulse", "bp_systolic", "bp_diastolic", "resp_rate", "spo2", "on_oxygen",
                "oxygen_lpm", "consciousness", "pain_score", "blood_sugar", "weight_kg", "note", "news2_score", "news2_risk")) {
            Object val = old.get(k);
            previous.put(k, val == null ? null : k.equals("taken_at") ? WardSupport.ts(val).toString() : String.valueOf(val));
        }
        if (r.enteredInError()) {
            amendments.record(me, "WARD_VITALS", entryId, reason, previous);
            jdbc.update("UPDATE ward_vitals SET entered_in_error = TRUE, amendment_count = amendment_count + 1 WHERE id = ? AND hospital_id = ?",
                    entryId, h);
            audit.record(h, me.userId(), "WARD_VITALS_STRUCK_OUT", "ADMISSION", admissionId, reason);
            return chart(admissionId, null);
        }
        if (r.values() == null) throw new BadRequestException("Enter the corrected values");
        VitalsRequest v = r.values();
        Instant oldAt = WardSupport.ts(old.get("taken_at"));
        Instant takenAt = v.takenAt() == null || v.takenAt().equals(oldAt) ? oldAt : checkTime(a, v.takenAt());
        Values checked = values(v);
        if (checked.sameAs(old, takenAt)) throw new BadRequestException("Nothing has changed in this entry");
        int scale = ((Number) old.get("spo2_scale")).intValue();
        News2.Result n = checked.news2(scale);
        amendments.record(me, "WARD_VITALS", entryId, reason, previous);
        jdbc.update("""
                UPDATE ward_vitals SET taken_at = ?, temperature_c = ?, pulse = ?, bp_systolic = ?, bp_diastolic = ?, resp_rate = ?,
                    spo2 = ?, on_oxygen = ?, oxygen_lpm = ?, consciousness = ?, pain_score = ?, blood_sugar = ?, weight_kg = ?, note = ?,
                    news2_score = ?, news2_complete = ?, news2_risk = ?, amendment_count = amendment_count + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(takenAt), v.temperatureC(), v.pulse(), v.bpSystolic(), v.bpDiastolic(), v.respRate(), v.spo2(), v.onOxygen(),
                checked.oxygenLpm, v.consciousness(), v.painScore(), v.bloodSugar(), v.weightKg(), WardSupport.blankToNull(v.note()),
                n.score(), n.complete(), n.risk() == null ? null : n.risk().name(), entryId, h);
        audit.record(h, me.userId(), "WARD_VITALS_CORRECTED", "ADMISSION", admissionId, reason);
        return chart(admissionId, null);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> vitalsAmendments(UUID entryId) {
        UUID h = CurrentUser.get().hospitalId();
        Integer n = jdbc.queryForObject("SELECT count(*) FROM ward_vitals WHERE id = ? AND hospital_id = ?", Integer.class, entryId, h);
        if (n == null || n == 0) throw new NotFoundException("Vitals entry not found");
        return amendments.list(h, "WARD_VITALS", entryId);
    }

    /** The doctor sets the SpO2 scale for NEWS2. Applies to entries recorded from now on; earlier ones keep theirs. */
    @Transactional
    public VitalsChart setScale(UUID admissionId, ScaleRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        support.openAdmission(h, admissionId);
        if (currentScale(h, admissionId) == r.scale()) {
            throw new BadRequestException("SpO₂ scale " + r.scale() + " already applies to this patient");
        }
        jdbc.update("INSERT INTO ward_spo2_scales (id, hospital_id, admission_id, scale, reason, set_by, set_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), h, admissionId, r.scale(), r.reason().trim(), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "NEWS2_SPO2_SCALE_SET", "ADMISSION", admissionId, "Scale " + r.scale() + ": " + r.reason().trim());
        return chart(admissionId, null);
    }

    int currentScale(UUID h, UUID admissionId) {
        List<Integer> s = jdbc.queryForList(
                "SELECT scale FROM ward_spo2_scales WHERE admission_id = ? AND hospital_id = ? ORDER BY set_at DESC LIMIT 1",
                Integer.class, admissionId, h);
        return s.isEmpty() ? 1 : s.get(0);
    }

    // ------------------------------------------------------------------ intake and output

    @Transactional
    public VitalsChart recordFluids(UUID admissionId, FluidRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireWardPatient(h, admissionId);
        Shifts.Slot slot = fluidSlot(h, r);
        checkFluids(r);
        Integer done = jdbc.queryForObject("SELECT count(*) FROM ward_fluid_shifts WHERE admission_id = ? AND shift_date = ? AND shift = ?",
                Integer.class, admissionId, slot.date(), slot.shift());
        if (done != null && done > 0) {
            throw new ConflictException("Intake and output for this shift are already recorded. Correct them with a reason instead.");
        }
        jdbc.update("""
                INSERT INTO ward_fluid_shifts (id, hospital_id, admission_id, shift_date, shift, oral_ml, iv_ml, other_in_ml, urine_ml,
                    drain_ml, vomit_ml, other_out_ml, note, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, slot.date(), slot.shift(), r.oralMl(), r.ivMl(), r.otherInMl(), r.urineMl(),
                r.drainMl(), r.vomitMl(), r.otherOutMl(), WardSupport.blankToNull(r.note()), me.userId(), Db.ts(Instant.now()));
        return chart(admissionId, null);
    }

    @Transactional
    public VitalsChart amendFluids(UUID fluidId, AmendFluidRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM ward_fluid_shifts WHERE id = ? AND hospital_id = ? FOR UPDATE", fluidId, h);
        if (rows.isEmpty()) throw new NotFoundException("Intake and output entry not found");
        Map<String, Object> old = rows.get(0);
        UUID admissionId = (UUID) old.get("admission_id");
        support.openAdmission(h, admissionId);
        String reason = ClinicalAmendments.requireReason(r.reason(), "shift's intake and output");
        if (r.values() == null) throw new BadRequestException("Enter the corrected amounts");
        FluidRequest v = r.values();
        checkFluids(v);
        Map<String, Object> previous = new LinkedHashMap<>();
        List<String> cols = List.of("oral_ml", "iv_ml", "other_in_ml", "urine_ml", "drain_ml", "vomit_ml", "other_out_ml", "note");
        List<Object> next = java.util.Arrays.asList(v.oralMl(), v.ivMl(), v.otherInMl(), v.urineMl(), v.drainMl(), v.vomitMl(),
                v.otherOutMl(), WardSupport.blankToNull(v.note()));
        boolean changed = false;
        for (int i = 0; i < cols.size(); i++) {
            Object before = old.get(cols.get(i));
            previous.put(cols.get(i), before == null ? null : String.valueOf(before));
            if (!Objects.equals(before == null ? null : String.valueOf(before), next.get(i) == null ? null : String.valueOf(next.get(i)))) changed = true;
        }
        if (!changed) throw new BadRequestException("Nothing has changed in this entry");
        previous.put("shift", old.get("shift"));
        previous.put("shift_date", String.valueOf(old.get("shift_date")));
        amendments.record(me, "WARD_FLUIDS", fluidId, reason, previous);
        jdbc.update("""
                UPDATE ward_fluid_shifts SET oral_ml = ?, iv_ml = ?, other_in_ml = ?, urine_ml = ?, drain_ml = ?, vomit_ml = ?,
                    other_out_ml = ?, note = ?, amendment_count = amendment_count + 1 WHERE id = ? AND hospital_id = ?
                """, v.oralMl(), v.ivMl(), v.otherInMl(), v.urineMl(), v.drainMl(), v.vomitMl(), v.otherOutMl(),
                WardSupport.blankToNull(v.note()), fluidId, h);
        audit.record(h, me.userId(), "WARD_FLUIDS_CORRECTED", "ADMISSION", admissionId, old.get("shift") + " " + old.get("shift_date") + ": " + reason);
        return chart(admissionId, null);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> fluidAmendments(UUID fluidId) {
        UUID h = CurrentUser.get().hospitalId();
        Integer n = jdbc.queryForObject("SELECT count(*) FROM ward_fluid_shifts WHERE id = ? AND hospital_id = ?", Integer.class, fluidId, h);
        if (n == null || n == 0) throw new NotFoundException("Intake and output entry not found");
        return amendments.list(h, "WARD_FLUIDS", fluidId);
    }

    /** The shift the amounts are for: this shift or one of the last few days', never one that has not started. */
    private Shifts.Slot fluidSlot(UUID h, FluidRequest r) {
        Shifts shifts = support.shifts(h);
        Instant now = Instant.now();
        Shifts.Slot current = shifts.at(now);
        if (r.shift() == null || r.shiftDate() == null) return current;
        Shifts.Slot slot = shifts.slot(r.shiftDate(), r.shift());
        if (slot.start().isAfter(now)) throw new BadRequestException("That shift has not started yet");
        if (slot.end().isBefore(now.minus(Duration.ofDays(3)))) throw new BadRequestException("That shift is more than three days ago");
        return slot;
    }

    private static void checkFluids(FluidRequest r) {
        if (java.util.stream.Stream.of(r.oralMl(), r.ivMl(), r.otherInMl(), r.urineMl(), r.drainMl(), r.vomitMl(), r.otherOutMl())
                .allMatch(Objects::isNull)) {
            throw new BadRequestException("Enter at least one amount. Write 0 for none.");
        }
    }

    private static FluidEntry fluidEntry(Map<String, Object> f) {
        Integer oral = WardSupport.integer(f.get("oral_ml")), iv = WardSupport.integer(f.get("iv_ml")),
                otherIn = WardSupport.integer(f.get("other_in_ml")), urine = WardSupport.integer(f.get("urine_ml")),
                drain = WardSupport.integer(f.get("drain_ml")), vomit = WardSupport.integer(f.get("vomit_ml")),
                otherOut = WardSupport.integer(f.get("other_out_ml"));
        int in = n(oral) + n(iv) + n(otherIn);
        int out = n(urine) + n(drain) + n(vomit) + n(otherOut);
        return new FluidEntry((UUID) f.get("id"), oral, iv, otherIn, urine, drain, vomit, otherOut, in, out, (String) f.get("note"),
                (String) f.get("full_name"), WardSupport.ts(f.get("created_at")), ((Number) f.get("amendment_count")).intValue());
    }

    /** This shift's intake and output for one patient, for the handover (null when not recorded). */
    FluidEntry fluidsFor(UUID h, UUID admissionId, Shifts.Slot slot) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT f.*, u.full_name FROM ward_fluid_shifts f LEFT JOIN user_accounts u ON u.id = f.recorded_by
                WHERE f.admission_id = ? AND f.hospital_id = ? AND f.shift_date = ? AND f.shift = ?
                """, admissionId, h, slot.date(), slot.shift());
        return rows.isEmpty() ? null : fluidEntry(rows.get(0));
    }

    private static int n(Integer v) {
        return v == null ? 0 : v;
    }

    // ------------------------------------------------------------------ checks

    private Admission requireWardPatient(UUID h, UUID admissionId) {
        Admission a = support.openAdmission(h, admissionId);
        if (a.inIcu()) {
            throw new BadRequestException("This patient is in " + a.wardName() + ". Record observations hourly on the ICU chart.");
        }
        return a;
    }

    private static Instant checkTime(Admission a, Instant takenAt) {
        Instant now = Instant.now();
        if (takenAt == null) return now;
        if (takenAt.isAfter(now.plusSeconds(120))) throw new BadRequestException("The time taken cannot be in the future");
        if (takenAt.isBefore(now.minus(LATE_ENTRY_LIMIT))) {
            throw new BadRequestException("That time is more than 48 hours ago. Write late observations in the nursing note.");
        }
        if (takenAt.isBefore(a.admittedAt().minus(Duration.ofMinutes(30)))) {
            throw new BadRequestException("That time is before the patient was admitted");
        }
        return takenAt;
    }

    /** Values checked together: at least one, BP the right way round, oxygen stated with SpO2. */
    private record Values(VitalsRequest r, BigDecimal oxygenLpm) {
        News2.Result news2(int scale) {
            return News2.score(new News2.Input(r.respRate(), r.spo2(), r.onOxygen(), r.bpSystolic(), r.pulse(), r.consciousness(),
                    r.temperatureC(), scale));
        }

        boolean sameAs(Map<String, Object> old, Instant takenAt) {
            return takenAt.equals(WardSupport.ts(old.get("taken_at")))
                    && eq(old.get("temperature_c"), r.temperatureC()) && eq(old.get("pulse"), r.pulse())
                    && eq(old.get("bp_systolic"), r.bpSystolic()) && eq(old.get("bp_diastolic"), r.bpDiastolic())
                    && eq(old.get("resp_rate"), r.respRate()) && eq(old.get("spo2"), r.spo2())
                    && eq(old.get("on_oxygen"), r.onOxygen()) && eq(old.get("oxygen_lpm"), oxygenLpm)
                    && eq(old.get("consciousness"), r.consciousness()) && eq(old.get("pain_score"), r.painScore())
                    && eq(old.get("blood_sugar"), r.bloodSugar()) && eq(old.get("weight_kg"), r.weightKg())
                    && eq(old.get("note"), WardSupport.blankToNull(r.note()));
        }

        private static boolean eq(Object a, Object b) {
            if (a == null || b == null) return a == b;
            if (a instanceof BigDecimal x && b instanceof BigDecimal y) return x.compareTo(y) == 0;
            return String.valueOf(a).equals(String.valueOf(b));
        }
    }

    private static Values values(VitalsRequest r) {
        if (java.util.stream.Stream.of(r.temperatureC(), r.pulse(), r.bpSystolic(), r.bpDiastolic(), r.respRate(), r.spo2(),
                r.onOxygen(), r.consciousness(), r.painScore(), r.bloodSugar(), r.weightKg()).allMatch(Objects::isNull)) {
            throw new BadRequestException("Enter at least one observation");
        }
        if (r.bpDiastolic() != null && r.bpSystolic() == null) throw new BadRequestException("Enter the upper BP reading with the lower one");
        if (r.bpSystolic() != null && r.bpDiastolic() != null && r.bpSystolic() <= r.bpDiastolic()) {
            throw new BadRequestException("The upper BP reading must be higher than the lower one");
        }
        if (r.spo2() != null && r.onOxygen() == null) {
            throw new BadRequestException("Say whether the patient was on oxygen or room air when SpO₂ was taken");
        }
        if (r.oxygenLpm() != null && !Boolean.TRUE.equals(r.onOxygen())) {
            throw new BadRequestException("Oxygen flow is only for a patient on oxygen");
        }
        return new Values(r, Boolean.TRUE.equals(r.onOxygen()) ? r.oxygenLpm() : null);
    }
}
