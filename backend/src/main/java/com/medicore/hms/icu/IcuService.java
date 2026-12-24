package com.medicore.hms.icu;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The ICU flowsheet for a patient in an ICU or PICU bed: hourly observations and ventilator settings, infusions with
 * their rates, intake and output with a running 24-hour balance. Nurses chart; doctors read.
 * The chart day runs from 08:00 to 08:00 India time, like the paper sheet.
 */
@Service
public class IcuService {

    public static final LocalTime CHART_DAY_START = LocalTime.of(8, 0);

    private static final List<String> IN_KINDS = List.of("ORAL", "IV", "FEED", "BLOOD");
    private static final List<String> OUT_KINDS = List.of("URINE", "DRAIN", "NG_ASPIRATE", "VOMIT", "STOOL");

    // ------------------------------------------------------------------ requests

    public record HourRequest(@NotNull Instant hour,
                              @Min(0) @Max(300) Integer heartRate, @Min(0) @Max(300) Integer bpSystolic,
                              @Min(0) @Max(200) Integer bpDiastolic, @Min(0) @Max(100) Integer spo2,
                              @Min(0) @Max(100) Integer respRate,
                              @DecimalMin("25.0") @DecimalMax("45.0") BigDecimal temperatureC,
                              @Min(3) @Max(15) Integer gcs, @Min(0) @Max(10) Integer painScore,
                              @Size(max = 20) String ventMode, @Min(21) @Max(100) Integer fio2,
                              @DecimalMin("0") @DecimalMax("30") BigDecimal peep, @Min(0) @Max(2000) Integer tidalVolume,
                              @Min(0) @Max(80) Integer setRate, @Size(max = 500) String note,
                              @Size(max = 500) String correctionReason) {
    }

    public record InfusionRequest(@NotBlank @Size(max = 150) String drug, @Size(max = 100) String concentration,
                                  @NotBlank @Pattern(regexp = "ml/hr|mcg/kg/min|mcg/min|mg/hr|units/hr|mg/kg/hr") String unit,
                                  @NotNull @DecimalMin("0") @DecimalMax("999999") BigDecimal rate, Instant at) {
    }

    public record RateRequest(@NotNull @DecimalMin("0") @DecimalMax("999999") BigDecimal rate, Instant at) {
    }

    public record StopRequest(Instant at) {
    }

    public record FluidRequest(@NotNull Instant at, @NotBlank @Pattern(regexp = "IN|OUT") String direction,
                               @NotBlank @Pattern(regexp = "ORAL|IV|FEED|BLOOD|URINE|DRAIN|NG_ASPIRATE|VOMIT|STOOL") String kind,
                               @NotNull @Min(1) @Max(5000) Integer volumeMl, @Size(max = 200) String note) {
    }

    public record VoidRequest(@NotBlank @Size(max = 300) String reason) {
    }

    // ------------------------------------------------------------------ views

    public record HourView(Instant hour, String label, Integer heartRate, Integer bpSystolic, Integer bpDiastolic,
                           Integer map, Integer spo2, Integer respRate, BigDecimal temperatureC, Integer gcs,
                           Integer painScore, String ventMode, Integer fio2, BigDecimal peep, Integer tidalVolume,
                           Integer setRate, String note, String recordedByName, int amendmentCount,
                           Map<String, String> flags, Map<String, Integer> intake, Map<String, Integer> output,
                           int inTotal, int outTotal, int runningBalance, boolean lowUrine) {
    }

    public record RateView(BigDecimal rate, Instant fromAt, String recordedByName) {
    }

    public record InfusionView(UUID id, String drug, String concentration, String unit, Instant startedAt,
                               Instant stoppedAt, List<RateView> rates, List<BigDecimal> rateByHour) {
    }

    public record FluidView(UUID id, Instant at, String direction, String kind, int volumeMl, String note,
                            String recordedByName, boolean voided, String voidReason) {
    }

    public record Chart(UUID admissionId, String patientName, String uhid, int age, String gender, String bedCode,
                        String wardName, boolean inIcu, boolean canRecord, LocalDate chartDate, Instant dayStart,
                        Instant dayEnd, List<HourView> hours, List<InfusionView> infusions, List<FluidView> fluids,
                        int totalIn, int totalOut, int balance, Map<String, Integer> inByKind,
                        Map<String, Integer> outByKind) {
    }

    public record IcuPatient(UUID admissionId, String patientName, String uhid, int age, String gender, String bedCode,
                             String wardName, String doctorName, String diagnosis, Instant lastObservedAt,
                             Integer heartRate, Integer bpSystolic, Integer bpDiastolic, Integer spo2, Integer respRate,
                             BigDecimal temperatureC, String ventMode, int flagCount, int balance24h,
                             int runningInfusions) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ClinicalAmendments amendments;

    public IcuService(JdbcTemplate jdbc, AuditService audit, ClinicalAmendments amendments) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.amendments = amendments;
    }

    /** The chart day that contains this moment: from 08:00 on its date to 08:00 the next morning. */
    public static LocalDate chartDateOf(Instant at) {
        LocalDateTime local = LocalDateTime.ofInstant(at, IndiaTime.ZONE);
        return local.toLocalTime().isBefore(CHART_DAY_START) ? local.toLocalDate().minusDays(1) : local.toLocalDate();
    }

    /** The start of the clock hour in India time (India is 5:30 ahead of UTC, so this is not a UTC hour). */
    public static Instant hourOf(Instant at) {
        return LocalDateTime.ofInstant(at, IndiaTime.ZONE).truncatedTo(ChronoUnit.HOURS).atZone(IndiaTime.ZONE).toInstant();
    }

    public static Instant dayStart(LocalDate chartDate) {
        return chartDate.atTime(CHART_DAY_START).atZone(IndiaTime.ZONE).toInstant();
    }

    // ------------------------------------------------------------------ the chart

    @Transactional(readOnly = true)
    public Chart chart(UUID admissionId, LocalDate date) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> a = admission(h, admissionId);
        int age = Db.ageOn(SqlDate.of(a.get("date_of_birth")), IndiaTime.today());
        LocalDate chartDate = date == null ? chartDateOf(Instant.now()) : date;
        Instant start = dayStart(chartDate);
        Instant end = start.plus(Duration.ofHours(24));

        Map<Instant, Map<String, Object>> obs = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("""
                SELECT o.*, u.full_name FROM icu_hourly o LEFT JOIN user_accounts u ON u.id = o.recorded_by
                WHERE o.admission_id = ? AND o.hospital_id = ? AND o.chart_hour >= ? AND o.chart_hour < ?
                """, admissionId, h, Db.ts(start), Db.ts(end))) {
            obs.put(ts(row.get("chart_hour")), row);
        }
        List<FluidView> fluids = jdbc.query("""
                SELECT f.*, u.full_name FROM icu_fluids f LEFT JOIN user_accounts u ON u.id = f.recorded_by
                WHERE f.admission_id = ? AND f.hospital_id = ? AND f.recorded_at >= ? AND f.recorded_at < ?
                ORDER BY f.recorded_at, f.created_at
                """, (rs, i) -> new FluidView(Db.uuid(rs, "id"), Db.instant(rs, "recorded_at"), rs.getString("direction"),
                rs.getString("kind"), rs.getInt("volume_ml"), rs.getString("note"), rs.getString("full_name"),
                rs.getObject("voided_at") != null, rs.getString("void_reason")), admissionId, h, Db.ts(start), Db.ts(end));
        FluidBalance.Result balance = FluidBalance.compute(start, fluids.stream()
                .map(f -> new FluidBalance.Entry(f.at(), f.direction(), f.volumeMl(), f.voided())).toList());

        List<HourView> hours = new ArrayList<>();
        Map<String, Integer> inByKind = new LinkedHashMap<>();
        Map<String, Integer> outByKind = new LinkedHashMap<>();
        for (int i = 0; i < 24; i++) {
            Instant hour = start.plus(Duration.ofHours(i));
            Instant next = hour.plus(Duration.ofHours(1));
            Map<String, Integer> in = new LinkedHashMap<>();
            Map<String, Integer> out = new LinkedHashMap<>();
            for (FluidView f : fluids) {
                if (f.voided() || f.at().isBefore(hour) || !f.at().isBefore(next)) continue;
                (f.direction().equals("IN") ? in : out).merge(f.kind(), f.volumeMl(), Integer::sum);
                (f.direction().equals("IN") ? inByKind : outByKind).merge(f.kind(), f.volumeMl(), Integer::sum);
            }
            Integer urine = out.get("URINE");
            boolean lowUrine = urine != null && VitalLimits.lowUrine(age, urine);
            Map<String, Object> o = obs.get(hour);
            String label = LocalDateTime.ofInstant(hour, IndiaTime.ZONE).toLocalTime().toString();
            if (o == null) {
                hours.add(new HourView(hour, label, null, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, 0, Map.of(), in, out, balance.in()[i], balance.out()[i], balance.running()[i], lowUrine));
                continue;
            }
            Integer hr = (Integer) o.get("heart_rate"), sbp = (Integer) o.get("bp_systolic"), dbp = (Integer) o.get("bp_diastolic");
            Integer spo2 = (Integer) o.get("spo2"), rr = (Integer) o.get("resp_rate"), gcs = (Integer) o.get("gcs");
            Integer pain = (Integer) o.get("pain_score"), fio2 = (Integer) o.get("fio2");
            BigDecimal temp = (BigDecimal) o.get("temperature_c"), peep = (BigDecimal) o.get("peep");
            hours.add(new HourView(hour, label, hr, sbp, dbp, VitalLimits.meanArterialPressure(sbp, dbp), spo2, rr, temp, gcs,
                    pain, (String) o.get("vent_mode"), fio2, peep, (Integer) o.get("tidal_volume"), (Integer) o.get("set_rate"),
                    (String) o.get("note"), (String) o.get("full_name"), (Integer) o.get("amendment_count"),
                    VitalLimits.flags(age, hr, sbp, dbp, spo2, rr, temp, gcs, pain, fio2, peep), in, out,
                    balance.in()[i], balance.out()[i], balance.running()[i], lowUrine));
        }
        boolean inIcu = "ICU".equals(a.get("ward_type")) && "ADMITTED".equals(a.get("status"));
        return new Chart(admissionId, (String) a.get("patient_name"), (String) a.get("uhid"), age, (String) a.get("gender"),
                (String) a.get("bed_code"), (String) a.get("ward_name"), inIcu, inIcu && me.role() == Role.NURSE, chartDate,
                start, end, hours, infusions(h, admissionId, start, end), fluids, balance.totalIn(), balance.totalOut(),
                balance.balance(), inByKind, outByKind);
    }

    private List<InfusionView> infusions(UUID h, UUID admissionId, Instant start, Instant end) {
        List<InfusionView> out = new ArrayList<>();
        for (Map<String, Object> inf : jdbc.queryForList("""
                SELECT * FROM icu_infusions WHERE admission_id = ? AND hospital_id = ? AND started_at < ?
                  AND (stopped_at IS NULL OR stopped_at > ?) ORDER BY started_at
                """, admissionId, h, Db.ts(end), Db.ts(start))) {
            UUID id = (UUID) inf.get("id");
            List<RateView> rates = jdbc.query("""
                    SELECT r.rate, r.from_at, u.full_name FROM icu_infusion_rates r LEFT JOIN user_accounts u ON u.id = r.recorded_by
                    WHERE r.infusion_id = ? AND r.hospital_id = ? ORDER BY r.from_at, r.created_at
                    """, (rs, i) -> new RateView(rs.getBigDecimal("rate"), Db.instant(rs, "from_at"), rs.getString("full_name")), id, h);
            Instant stopped = ts(inf.get("stopped_at"));
            List<BigDecimal> byHour = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                Instant hourEnd = start.plus(Duration.ofHours(i + 1));
                Instant hourStart = start.plus(Duration.ofHours(i));
                BigDecimal current = null;
                for (RateView r : rates) {
                    if (r.fromAt().isBefore(hourEnd)) current = r.rate();
                }
                // Shown for an hour if the infusion was running at any time in it.
                boolean running = ts(inf.get("started_at")).isBefore(hourEnd) && (stopped == null || stopped.isAfter(hourStart));
                byHour.add(running ? current : null);
            }
            out.add(new InfusionView(id, (String) inf.get("drug"), (String) inf.get("concentration"), (String) inf.get("unit"),
                    ts(inf.get("started_at")), stopped, rates, byHour));
        }
        return out;
    }

    /** Patients in ICU and PICU beds now, with their latest observations, for the ICU board. */
    @Transactional(readOnly = true)
    public List<IcuPatient> patients() {
        UUID h = CurrentUser.get().hospitalId();
        Instant start = dayStart(chartDateOf(Instant.now()));
        List<IcuPatient> out = new ArrayList<>();
        for (Map<String, Object> a : jdbc.queryForList("""
                SELECT a.id, a.provisional_diagnosis, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth,
                       p.gender, b.code AS bed_code, w.name AS ward_name, d.full_name AS doctor_name
                FROM admissions a JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                JOIN patients p ON p.id = a.patient_id JOIN doctors d ON d.id = a.doctor_id
                WHERE a.hospital_id = ? AND a.status = 'ADMITTED' AND w.ward_type = 'ICU' ORDER BY w.sort_order, b.sort_order, b.code
                """, h)) {
            UUID id = (UUID) a.get("id");
            int age = Db.ageOn(SqlDate.of(a.get("date_of_birth")), IndiaTime.today());
            List<Map<String, Object>> last = jdbc.queryForList("""
                    SELECT * FROM icu_hourly WHERE admission_id = ? AND hospital_id = ? ORDER BY chart_hour DESC LIMIT 1
                    """, id, h);
            Map<String, Object> o = last.isEmpty() ? Map.of() : last.get(0);
            int flags = o.isEmpty() ? 0 : VitalLimits.flags(age, (Integer) o.get("heart_rate"), (Integer) o.get("bp_systolic"),
                    (Integer) o.get("bp_diastolic"), (Integer) o.get("spo2"), (Integer) o.get("resp_rate"),
                    (BigDecimal) o.get("temperature_c"), (Integer) o.get("gcs"), (Integer) o.get("pain_score"),
                    (Integer) o.get("fio2"), (BigDecimal) o.get("peep")).size();
            Integer bal = jdbc.queryForObject("""
                    SELECT COALESCE(sum(CASE WHEN direction = 'IN' THEN volume_ml ELSE -volume_ml END), 0) FROM icu_fluids
                    WHERE admission_id = ? AND hospital_id = ? AND voided_at IS NULL AND recorded_at >= ? AND recorded_at < ?
                    """, Integer.class, id, h, Db.ts(start), Db.ts(start.plus(Duration.ofHours(24))));
            Integer running = jdbc.queryForObject(
                    "SELECT count(*) FROM icu_infusions WHERE admission_id = ? AND hospital_id = ? AND stopped_at IS NULL", Integer.class, id, h);
            out.add(new IcuPatient(id, (String) a.get("patient_name"), (String) a.get("uhid"), age, (String) a.get("gender"),
                    (String) a.get("bed_code"), (String) a.get("ward_name"), (String) a.get("doctor_name"),
                    (String) a.get("provisional_diagnosis"), o.isEmpty() ? null : ts(o.get("chart_hour")),
                    (Integer) o.get("heart_rate"), (Integer) o.get("bp_systolic"), (Integer) o.get("bp_diastolic"),
                    (Integer) o.get("spo2"), (Integer) o.get("resp_rate"), (BigDecimal) o.get("temperature_c"),
                    (String) o.get("vent_mode"), flags, bal == null ? 0 : bal, running == null ? 0 : running));
        }
        return out;
    }

    // ------------------------------------------------------------------ charting

    /**
     * Charts one hour. Empty boxes of an hour already charted can be filled in; changing a value already there is a
     * correction, which needs a reason and keeps the earlier values.
     */
    @Transactional
    public Chart recordHour(UUID admissionId, HourRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireInIcu(h, admissionId);
        Instant hour = hourOf(r.hour());
        if (hour.isAfter(Instant.now())) throw new BadRequestException("You cannot chart an hour that has not started yet");
        if (hour.isBefore(Instant.now().minus(Duration.ofDays(7)))) throw new BadRequestException("That hour is more than a week ago");
        if (r.bpSystolic() != null && r.bpDiastolic() != null && r.bpSystolic() <= r.bpDiastolic()) {
            throw new BadRequestException("The upper BP reading must be higher than the lower one");
        }
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("heart_rate", r.heartRate());
        values.put("bp_systolic", r.bpSystolic());
        values.put("bp_diastolic", r.bpDiastolic());
        values.put("spo2", r.spo2());
        values.put("resp_rate", r.respRate());
        values.put("temperature_c", r.temperatureC());
        values.put("gcs", r.gcs());
        values.put("pain_score", r.painScore());
        values.put("vent_mode", blankToNull(r.ventMode()));
        values.put("fio2", r.fio2());
        values.put("peep", r.peep());
        values.put("tidal_volume", r.tidalVolume());
        values.put("set_rate", r.setRate());
        values.put("note", blankToNull(r.note()));
        if (values.values().stream().allMatch(Objects::isNull)) {
            throw new BadRequestException("Enter at least one value for this hour");
        }
        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT * FROM icu_hourly WHERE admission_id = ? AND chart_hour = ? AND hospital_id = ? FOR UPDATE",
                admissionId, Db.ts(hour), h);
        if (existing.isEmpty()) {
            List<String> cols = new ArrayList<>(values.keySet());
            List<Object> args = new ArrayList<>(List.of(UUID.randomUUID(), h, admissionId, Db.ts(hour)));
            args.addAll(values.values());
            args.add(me.userId());
            args.add(Db.ts(Instant.now()));
            jdbc.update("INSERT INTO icu_hourly (id, hospital_id, admission_id, chart_hour, " + String.join(", ", cols)
                    + ", recorded_by, updated_at) VALUES (?, ?, ?, ?, " + "?, ".repeat(cols.size()) + "?, ?)", args.toArray());
            return chart(admissionId, chartDateOf(hour));
        }
        Map<String, Object> old = existing.get(0);
        Map<String, Object> changed = new LinkedHashMap<>();
        Map<String, Object> filled = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : values.entrySet()) {
            if (e.getValue() == null) continue;
            Object before = old.get(e.getKey());
            if (before == null) filled.put(e.getKey(), e.getValue());
            else if (!same(before, e.getValue())) changed.put(e.getKey(), e.getValue());
        }
        if (!changed.isEmpty()) {
            String reason = ClinicalAmendments.requireReason(r.correctionReason(), "hour");
            Map<String, Object> previous = new LinkedHashMap<>();
            previous.put("chart_hour", hour.toString());
            for (String k : values.keySet()) previous.put(k, old.get(k) == null ? null : String.valueOf(old.get(k)));
            amendments.record(me, "ICU_HOUR", (UUID) old.get("id"), reason, previous);
            audit.record(h, me.userId(), "ICU_CHART_CORRECTED", "ADMISSION", admissionId, hour + ": " + reason);
        }
        Map<String, Object> apply = new LinkedHashMap<>(filled);
        apply.putAll(changed);
        if (apply.isEmpty()) return chart(admissionId, chartDateOf(hour));
        List<Object> args = new ArrayList<>(apply.values());
        args.add(Db.ts(Instant.now()));
        args.add(changed.isEmpty() ? 0 : 1);
        args.add(old.get("id"));
        jdbc.update("UPDATE icu_hourly SET " + String.join(" = ?, ", apply.keySet()) + " = ?, updated_at = ?, "
                + "amendment_count = amendment_count + ? WHERE id = ?", args.toArray());
        return chart(admissionId, chartDateOf(hour));
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> hourAmendments(UUID admissionId, Instant hour) {
        UUID h = CurrentUser.get().hospitalId();
        admission(h, admissionId);
        List<UUID> id = jdbc.queryForList("SELECT id FROM icu_hourly WHERE admission_id = ? AND chart_hour = ? AND hospital_id = ?",
                UUID.class, admissionId, Db.ts(hourOf(hour)), h);
        return id.isEmpty() ? List.of() : amendments.list(h, "ICU_HOUR", id.get(0));
    }

    @Transactional
    public Chart startInfusion(UUID admissionId, InfusionRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireInIcu(h, admissionId);
        Instant at = notFuture(r.at());
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO icu_infusions (id, hospital_id, admission_id, drug, concentration, unit, started_at, started_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, admissionId, r.drug().trim(), blankToNull(r.concentration()), r.unit(), Db.ts(at), me.userId());
        insertRate(h, id, r.rate(), at, me.userId());
        audit.record(h, me.userId(), "ICU_INFUSION_STARTED", "ADMISSION", admissionId, r.drug().trim() + " " + r.rate() + " " + r.unit());
        return chart(admissionId, chartDateOf(at));
    }

    @Transactional
    public Chart changeRate(UUID infusionId, RateRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> inf = lockInfusion(h, infusionId);
        requireInIcu(h, (UUID) inf.get("admission_id"));
        if (inf.get("stopped_at") != null) throw new BadRequestException("This infusion has been stopped. Start it again as a new infusion.");
        Instant at = notFuture(r.at());
        if (at.isBefore(ts(inf.get("started_at")))) throw new BadRequestException("The change cannot be before the infusion started");
        insertRate(h, infusionId, r.rate(), at, me.userId());
        audit.record(h, me.userId(), "ICU_INFUSION_RATE_CHANGED", "ADMISSION", (UUID) inf.get("admission_id"), inf.get("drug") + " " + r.rate());
        return chart((UUID) inf.get("admission_id"), chartDateOf(at));
    }

    @Transactional
    public Chart stopInfusion(UUID infusionId, StopRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Map<String, Object> inf = lockInfusion(h, infusionId);
        if (inf.get("stopped_at") != null) throw new ConflictException("This infusion is already stopped");
        Instant at = notFuture(r == null ? null : r.at());
        if (at.isBefore(ts(inf.get("started_at")))) throw new BadRequestException("It cannot stop before it started");
        jdbc.update("UPDATE icu_infusions SET stopped_at = ?, stopped_by = ? WHERE id = ? AND hospital_id = ?", Db.ts(at), me.userId(), infusionId, h);
        audit.record(h, me.userId(), "ICU_INFUSION_STOPPED", "ADMISSION", (UUID) inf.get("admission_id"), (String) inf.get("drug"));
        return chart((UUID) inf.get("admission_id"), chartDateOf(at));
    }

    @Transactional
    public Chart addFluid(UUID admissionId, FluidRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        requireInIcu(h, admissionId);
        if (r.direction().equals("IN") != IN_KINDS.contains(r.kind())) {
            throw new BadRequestException(r.direction().equals("IN") ? "That is an output, not an intake" : "That is an intake, not an output");
        }
        Instant at = notFuture(r.at());
        if (at.isBefore(Instant.now().minus(Duration.ofDays(7)))) throw new BadRequestException("That time is more than a week ago");
        jdbc.update("""
                INSERT INTO icu_fluids (id, hospital_id, admission_id, recorded_at, direction, kind, volume_ml, note, recorded_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), h, admissionId, Db.ts(at), r.direction(), r.kind(), r.volumeMl(), blankToNull(r.note()),
                me.userId(), Db.ts(Instant.now()));
        return chart(admissionId, chartDateOf(at));
    }

    /** A wrong intake or output entry is struck out with a reason; it stays on the chart, crossed through. */
    @Transactional
    public Chart voidFluid(UUID fluidId, VoidRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT admission_id, recorded_at, voided_at, kind, volume_ml FROM icu_fluids WHERE id = ? AND hospital_id = ? FOR UPDATE", fluidId, h);
        if (rows.isEmpty()) throw new NotFoundException("Entry not found");
        Map<String, Object> f = rows.get(0);
        if (f.get("voided_at") != null) throw new ConflictException("This entry is already struck out");
        requireInIcu(h, (UUID) f.get("admission_id"));
        jdbc.update("UPDATE icu_fluids SET voided_at = ?, voided_by = ?, void_reason = ? WHERE id = ? AND hospital_id = ?",
                Db.ts(Instant.now()), me.userId(), r.reason().trim(), fluidId, h);
        audit.record(h, me.userId(), "ICU_FLUID_STRUCK_OUT", "ADMISSION", (UUID) f.get("admission_id"),
                f.get("kind") + " " + f.get("volume_ml") + " ml: " + r.reason().trim());
        return chart((UUID) f.get("admission_id"), chartDateOf(ts(f.get("recorded_at"))));
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> admission(UUID h, UUID admissionId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT a.status, p.first_name || ' ' || p.last_name AS patient_name, p.uhid, p.date_of_birth, p.gender,
                       b.code AS bed_code, w.name AS ward_name, w.ward_type
                FROM admissions a JOIN patients p ON p.id = a.patient_id JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                WHERE a.id = ? AND a.hospital_id = ?
                """, admissionId, h);
        if (rows.isEmpty()) throw new NotFoundException("Admission not found");
        return rows.get(0);
    }

    private void requireInIcu(UUID h, UUID admissionId) {
        Map<String, Object> a = admission(h, admissionId);
        if (!"ADMITTED".equals(a.get("status"))) throw new BadRequestException("This patient has been discharged");
        if (!"ICU".equals(a.get("ward_type"))) {
            throw new BadRequestException("The ICU chart is for patients in ICU or PICU beds. This patient is in " + a.get("ward_name") + ".");
        }
    }

    private Map<String, Object> lockInfusion(UUID h, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM icu_infusions WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Infusion not found");
        return rows.get(0);
    }

    private void insertRate(UUID h, UUID infusionId, BigDecimal rate, Instant at, UUID userId) {
        jdbc.update("INSERT INTO icu_infusion_rates (id, hospital_id, infusion_id, rate, from_at, recorded_by) VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), h, infusionId, rate, Db.ts(at), userId);
    }

    private static Instant notFuture(Instant at) {
        Instant now = Instant.now();
        if (at == null) return now;
        if (at.isAfter(now.plusSeconds(120))) throw new BadRequestException("The time cannot be in the future");
        return at;
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof BigDecimal x && b instanceof BigDecimal y) return x.compareTo(y) == 0;
        if (a instanceof Number x && b instanceof Number y) return x.longValue() == y.longValue();
        return String.valueOf(a).equals(String.valueOf(b));
    }

    private static Instant ts(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Timestamp t) return t.toInstant();
        if (v instanceof java.time.OffsetDateTime o) return o.toInstant();
        return (Instant) v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** queryForList gives java.sql.Date. */
    private static final class SqlDate {
        static LocalDate of(Object v) {
            if (v == null) return null;
            if (v instanceof java.sql.Date d) return d.toLocalDate();
            return (LocalDate) v;
        }
    }
}
