package com.medicore.hms.bmw;

import com.medicore.hms.accounts.Csv;
import com.medicore.hms.audit.AuditService;
import com.medicore.hms.clinical.ClinicalAmendments;
import com.medicore.hms.clinical.ClinicalAmendments.AmendmentView;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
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
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Biomedical waste register (Bio-Medical Waste Management Rules, 2016): waste weighed daily by colour category,
 * each handover to the common biomedical waste treatment facility (CBWTF) with its manifest, and the monthly and
 * annual figures for the yearly report (Form IV). Entries are never overwritten: a correction is an amendment with a
 * reason, and the previous version is kept.
 */
@Service
public class BmwService {

    public static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    public record SettingsRequest(@Size(max = 60) String authorisationNumber, LocalDate authorisationValidUntil,
                                  @Size(max = 150) String cbwtfName, @Size(max = 300) String cbwtfAddress) {
    }

    public record SettingsView(String authorisationNumber, LocalDate authorisationValidUntil, String cbwtfName,
                               String cbwtfAddress, String updatedByName, Instant updatedAt, boolean authorisationExpired) {
    }

    public record EntryRequest(@NotNull LocalDate entryDate, @NotBlank @Pattern(regexp = "HOSPITAL|WARD|OT") String location,
                               UUID wardId,
                               @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 2) BigDecimal yellowKg,
                               @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 2) BigDecimal redKg,
                               @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 2) BigDecimal whiteKg,
                               @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 2) BigDecimal blueKg,
                               @Size(max = 300) String note, @Size(max = 500) String correctionReason) {
    }

    public record EntryView(UUID id, LocalDate entryDate, String location, UUID wardId, String placeName, BigDecimal yellowKg,
                            BigDecimal redKg, BigDecimal whiteKg, BigDecimal blueKg, BigDecimal totalKg, String note,
                            String recordedByName, Instant recordedAt, int amendmentCount) {
    }

    public record HandoverRequest(@NotNull LocalDate date, @NotNull LocalTime time,
                                  @NotBlank @Size(max = 150) String operatorName,
                                  @NotBlank @Pattern(regexp = "[A-Za-z0-9 -]{4,20}", message = "Vehicle number as on the number plate, for example MH 19 CY 4521") String vehicleNumber,
                                  @NotBlank @Size(max = 50) String manifestNumber,
                                  @Min(0) @Max(500) int yellowBags,
                                  @NotNull @DecimalMin("0") @DecimalMax("5000") @Digits(integer = 4, fraction = 2) BigDecimal yellowKg,
                                  @Min(0) @Max(500) int redBags,
                                  @NotNull @DecimalMin("0") @DecimalMax("5000") @Digits(integer = 4, fraction = 2) BigDecimal redKg,
                                  @Min(0) @Max(500) int whiteBags,
                                  @NotNull @DecimalMin("0") @DecimalMax("5000") @Digits(integer = 4, fraction = 2) BigDecimal whiteKg,
                                  @Min(0) @Max(500) int blueBags,
                                  @NotNull @DecimalMin("0") @DecimalMax("5000") @Digits(integer = 4, fraction = 2) BigDecimal blueKg,
                                  @NotBlank @Size(max = 150) String receivedBy, @Size(max = 300) String note,
                                  @Size(max = 500) String correctionReason) {
    }

    public record HandoverView(UUID id, Instant handedOverAt, String operatorName, String vehicleNumber, String manifestNumber,
                               int yellowBags, BigDecimal yellowKg, int redBags, BigDecimal redKg, int whiteBags,
                               BigDecimal whiteKg, int blueBags, BigDecimal blueKg, BigDecimal totalKg, int totalBags,
                               String receivedBy, String note, String recordedByName, Instant recordedAt, int amendmentCount) {
    }

    /** Kilograms by colour category: yellow, red, white (translucent, sharps), blue (glass). */
    public record Kg(BigDecimal yellow, BigDecimal red, BigDecimal white, BigDecimal blue, BigDecimal total) {
        static Kg zero() {
            return new Kg(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }

        Kg plus(BigDecimal y, BigDecimal r, BigDecimal w, BigDecimal b) {
            return new Kg(yellow.add(y), red.add(r), white.add(w), blue.add(b), total.add(y).add(r).add(w).add(b));
        }

        Kg plus(Kg o) {
            return plus(o.yellow, o.red, o.white, o.blue);
        }

        Kg divide(int n) {
            BigDecimal d = BigDecimal.valueOf(Math.max(1, n));
            return new Kg(yellow.divide(d, 2, RoundingMode.HALF_UP), red.divide(d, 2, RoundingMode.HALF_UP),
                    white.divide(d, 2, RoundingMode.HALF_UP), blue.divide(d, 2, RoundingMode.HALF_UP),
                    total.divide(d, 2, RoundingMode.HALF_UP));
        }
    }

    public record Bags(int yellow, int red, int white, int blue, int total) {
        Bags plus(int y, int r, int w, int b) {
            return new Bags(yellow + y, red + r, white + w, blue + b, total + y + r + w + b);
        }
    }

    public record DayRow(LocalDate date, Kg generated, Kg handedOver, List<String> manifests, boolean recorded) {
    }

    public record MonthSummary(String month, String hospitalName, String hospitalAddress, SettingsView settings,
                               List<DayRow> days, Kg generated, Kg handedOver, Bags bagsHandedOver, int handovers,
                               int daysRecorded, int daysMissing, Kg averagePerDay, BigDecimal waitingKg) {
    }

    public record MonthRow(String month, Kg generated, Kg handedOver, Bags bags, int handovers, int daysRecorded) {
    }

    public record YearSummary(int year, String hospitalName, String hospitalAddress, int beds, SettingsView settings,
                              List<MonthRow> months, Kg generated, Kg handedOver, Bags bagsHandedOver, int handovers,
                              int monthsCounted, Kg monthlyAverage, Kg dailyAverage, int daysRecorded) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ClinicalAmendments amendments;

    public BmwService(JdbcTemplate jdbc, AuditService audit, ClinicalAmendments amendments) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.amendments = amendments;
    }

    // ------------------------------------------------------------------ settings

    @Transactional(readOnly = true)
    public SettingsView settings() {
        return settings(CurrentUser.get().hospitalId());
    }

    private SettingsView settings(UUID h) {
        List<SettingsView> s = jdbc.query("""
                SELECT s.*, u.full_name FROM bmw_settings s LEFT JOIN user_accounts u ON u.id = s.updated_by WHERE s.hospital_id = ?
                """, (rs, i) -> {
            LocalDate valid = Db.date(rs, "authorisation_valid_until");
            return new SettingsView(rs.getString("authorisation_number"), valid, rs.getString("cbwtf_name"),
                    rs.getString("cbwtf_address"), rs.getString("full_name"), Db.instant(rs, "updated_at"),
                    valid != null && valid.isBefore(IndiaTime.today()));
        }, h);
        return s.isEmpty() ? new SettingsView(null, null, null, null, null, null, false) : s.get(0);
    }

    @Transactional
    public SettingsView saveSettings(SettingsRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        jdbc.update("""
                INSERT INTO bmw_settings (hospital_id, authorisation_number, authorisation_valid_until, cbwtf_name, cbwtf_address,
                    updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (hospital_id) DO UPDATE SET authorisation_number = EXCLUDED.authorisation_number,
                    authorisation_valid_until = EXCLUDED.authorisation_valid_until, cbwtf_name = EXCLUDED.cbwtf_name,
                    cbwtf_address = EXCLUDED.cbwtf_address, updated_by = EXCLUDED.updated_by, updated_at = EXCLUDED.updated_at
                """, h, blank(r.authorisationNumber()), r.authorisationValidUntil(), blank(r.cbwtfName()), blank(r.cbwtfAddress()),
                me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "BMW_SETTINGS_CHANGED", "HOSPITAL", h,
                "Authorisation " + blank(r.authorisationNumber()) + ", CBWTF " + blank(r.cbwtfName()));
        return settings(h);
    }

    // ------------------------------------------------------------------ daily entries

    @Transactional(readOnly = true)
    public List<EntryView> entries(String month) {
        UUID h = CurrentUser.get().hospitalId();
        YearMonth ym = month(month);
        return jdbc.query(ENTRY_SQL + " WHERE e.hospital_id = ? AND e.entry_date BETWEEN ? AND ? ORDER BY e.entry_date DESC, e.location, w.name",
                (rs, i) -> entry(rs), h, ym.atDay(1), ym.atEndOfMonth());
    }

    @Transactional
    public EntryView record(EntryRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        EntryView v = recordAt(h, me.userId(), Instant.now(), r);
        audit.record(h, me.userId(), "BMW_ENTRY_RECORDED", "BMW_ENTRY", v.id(),
                v.entryDate() + " " + v.placeName() + ": " + v.totalKg() + " kg");
        return v;
    }

    /** Writes one day's weights for one place. Also used by the demo data. */
    @Transactional
    public EntryView recordAt(UUID h, UUID userId, Instant at, EntryRequest r) {
        LocalDate today = IndiaTime.dateOf(at);
        if (r.entryDate().isAfter(today)) throw new BadRequestException("The date cannot be in the future");
        if (r.entryDate().isBefore(today.minusYears(3))) throw new BadRequestException("Entries older than three years cannot be added");
        UUID ward = null;
        if ("WARD".equals(r.location())) {
            if (r.wardId() == null) throw new BadRequestException("Choose the ward");
            requireWard(h, r.wardId());
            ward = r.wardId();
        }
        checkKg(r.yellowKg(), r.redKg(), r.whiteKg(), r.blueKg());
        // One entry per place per day; and a day is recorded either for the whole hospital or place by place, never both,
        // so no waste is counted twice.
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))", "bmw:" + h + ":" + r.entryDate());
        List<String> sameDay = jdbc.queryForList("SELECT location FROM bmw_entries WHERE hospital_id = ? AND entry_date = ?",
                String.class, h, r.entryDate());
        if ("HOSPITAL".equals(r.location()) && sameDay.stream().anyMatch(l -> !"HOSPITAL".equals(l))) {
            throw new ConflictException("This day is already recorded ward by ward. Add the remaining wards, or correct an entry.");
        }
        if (!"HOSPITAL".equals(r.location()) && sameDay.contains("HOSPITAL")) {
            throw new ConflictException("This day is already recorded for the whole hospital. Correct that entry instead.");
        }
        Integer dup = jdbc.queryForObject("""
                SELECT count(*) FROM bmw_entries WHERE hospital_id = ? AND entry_date = ? AND location = ? AND ward_id IS NOT DISTINCT FROM ?
                """, Integer.class, h, r.entryDate(), r.location(), ward);
        if (dup != null && dup > 0) {
            throw new ConflictException("Waste for this place on " + r.entryDate().format(DMY)
                    + " is already recorded. To change it, correct that entry and give the reason.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO bmw_entries (id, hospital_id, entry_date, location, ward_id, yellow_kg, red_kg, white_kg, blue_kg, note,
                    recorded_by, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, r.entryDate(), r.location(), ward, kg(r.yellowKg()), kg(r.redKg()), kg(r.whiteKg()), kg(r.blueKg()),
                blank(r.note()), userId, Db.ts(at));
        return entry(h, id);
    }

    /** A correction: the reason is required and the previous weights are kept. Date and place stay as recorded. */
    @Transactional
    public EntryView amendEntry(UUID id, EntryRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM bmw_entries WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Waste entry not found");
        String reason = ClinicalAmendments.requireReason(r.correctionReason(), "waste entry");
        Map<String, Object> v = rows.get(0);
        if (!r.entryDate().equals(toDate(v.get("entry_date"))) || !r.location().equals(v.get("location"))
                || ("WARD".equals(r.location()) && !java.util.Objects.equals(r.wardId(), v.get("ward_id")))) {
            throw new BadRequestException("The date and place of an entry cannot be changed. Correct the weights, or record the right place as a new entry.");
        }
        checkKg(r.yellowKg(), r.redKg(), r.whiteKg(), r.blueKg());
        amendments.record(me, "BMW_ENTRY", id, reason, snapshot(v, "entry_date", "location", "ward_id", "yellow_kg", "red_kg",
                "white_kg", "blue_kg", "note"));
        jdbc.update("""
                UPDATE bmw_entries SET yellow_kg = ?, red_kg = ?, white_kg = ?, blue_kg = ?, note = ?, amendment_count = amendment_count + 1
                WHERE id = ? AND hospital_id = ?
                """, kg(r.yellowKg()), kg(r.redKg()), kg(r.whiteKg()), kg(r.blueKg()), blank(r.note()), id, h);
        audit.record(h, me.userId(), "BMW_ENTRY_CORRECTED", "BMW_ENTRY", id, reason);
        return entry(h, id);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> entryAmendments(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        entry(h, id);
        return amendments.list(h, "BMW_ENTRY", id);
    }

    // ------------------------------------------------------------------ handovers to the CBWTF

    @Transactional(readOnly = true)
    public List<HandoverView> handovers(String month) {
        UUID h = CurrentUser.get().hospitalId();
        YearMonth ym = month(month);
        return jdbc.query(HANDOVER_SQL + " WHERE x.hospital_id = ? AND x.handed_over_at >= ? AND x.handed_over_at < ? ORDER BY x.handed_over_at DESC",
                (rs, i) -> handover(rs), h, Db.ts(IndiaTime.startOf(ym.atDay(1))), Db.ts(IndiaTime.startOf(ym.plusMonths(1).atDay(1))));
    }

    @Transactional
    public HandoverView recordHandover(HandoverRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        HandoverView v = recordHandoverAt(h, me.userId(), Instant.now(), r);
        audit.record(h, me.userId(), "BMW_HANDOVER_RECORDED", "BMW_HANDOVER", v.id(),
                "Manifest " + v.manifestNumber() + ", " + v.totalBags() + " bags, " + v.totalKg() + " kg, vehicle " + v.vehicleNumber());
        return v;
    }

    /** Writes one collection by the CBWTF. Also used by the demo data. */
    @Transactional
    public HandoverView recordHandoverAt(UUID h, UUID userId, Instant now, HandoverRequest r) {
        Instant at = handoverInstant(r, now);
        String manifest = r.manifestNumber().trim();
        Integer dup = jdbc.queryForObject("SELECT count(*) FROM bmw_handovers WHERE hospital_id = ? AND lower(manifest_number) = lower(?)",
                Integer.class, h, manifest);
        if (dup != null && dup > 0) {
            throw new ConflictException("Manifest " + manifest + " is already recorded. Check the number on the challan.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO bmw_handovers (id, hospital_id, handed_over_at, operator_name, vehicle_number, manifest_number,
                    yellow_bags, yellow_kg, red_bags, red_kg, white_bags, white_kg, blue_bags, blue_kg, received_by, note,
                    recorded_by, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, Db.ts(at), r.operatorName().trim(), vehicle(r.vehicleNumber()), manifest, r.yellowBags(), kg(r.yellowKg()),
                r.redBags(), kg(r.redKg()), r.whiteBags(), kg(r.whiteKg()), r.blueBags(), kg(r.blueKg()), r.receivedBy().trim(),
                blank(r.note()), userId, Db.ts(now));
        return handover(h, id);
    }

    @Transactional
    public HandoverView amendHandover(UUID id, HandoverRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM bmw_handovers WHERE id = ? AND hospital_id = ? FOR UPDATE", id, h);
        if (rows.isEmpty()) throw new NotFoundException("Handover not found");
        String reason = ClinicalAmendments.requireReason(r.correctionReason(), "handover");
        Instant at = handoverInstant(r, Instant.now());
        String manifest = r.manifestNumber().trim();
        Integer dup = jdbc.queryForObject(
                "SELECT count(*) FROM bmw_handovers WHERE hospital_id = ? AND lower(manifest_number) = lower(?) AND id <> ?",
                Integer.class, h, manifest, id);
        if (dup != null && dup > 0) {
            throw new ConflictException("Manifest " + manifest + " is already recorded on another handover");
        }
        amendments.record(me, "BMW_HANDOVER", id, reason, snapshot(rows.get(0), "handed_over_at", "operator_name", "vehicle_number",
                "manifest_number", "yellow_bags", "yellow_kg", "red_bags", "red_kg", "white_bags", "white_kg", "blue_bags", "blue_kg",
                "received_by", "note"));
        jdbc.update("""
                UPDATE bmw_handovers SET handed_over_at = ?, operator_name = ?, vehicle_number = ?, manifest_number = ?,
                    yellow_bags = ?, yellow_kg = ?, red_bags = ?, red_kg = ?, white_bags = ?, white_kg = ?, blue_bags = ?, blue_kg = ?,
                    received_by = ?, note = ?, amendment_count = amendment_count + 1
                WHERE id = ? AND hospital_id = ?
                """, Db.ts(at), r.operatorName().trim(), vehicle(r.vehicleNumber()), manifest, r.yellowBags(), kg(r.yellowKg()),
                r.redBags(), kg(r.redKg()), r.whiteBags(), kg(r.whiteKg()), r.blueBags(), kg(r.blueKg()), r.receivedBy().trim(),
                blank(r.note()), id, h);
        audit.record(h, me.userId(), "BMW_HANDOVER_CORRECTED", "BMW_HANDOVER", id, reason);
        return handover(h, id);
    }

    @Transactional(readOnly = true)
    public List<AmendmentView> handoverAmendments(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        handover(h, id);
        return amendments.list(h, "BMW_HANDOVER", id);
    }

    // ------------------------------------------------------------------ reports

    @Transactional(readOnly = true)
    public MonthSummary monthly(String month) {
        UUID h = CurrentUser.get().hospitalId();
        YearMonth ym = month(month);
        Map<LocalDate, Kg> generated = new LinkedHashMap<>();
        jdbc.query("""
                SELECT entry_date, sum(yellow_kg) y, sum(red_kg) r, sum(white_kg) w, sum(blue_kg) b FROM bmw_entries
                WHERE hospital_id = ? AND entry_date BETWEEN ? AND ? GROUP BY entry_date
                """, rs -> {
            generated.put(Db.date(rs, "entry_date"), Kg.zero().plus(rs.getBigDecimal("y"), rs.getBigDecimal("r"),
                    rs.getBigDecimal("w"), rs.getBigDecimal("b")));
        }, h, ym.atDay(1), ym.atEndOfMonth());
        Map<LocalDate, Kg> handed = new LinkedHashMap<>();
        Map<LocalDate, List<String>> manifests = new LinkedHashMap<>();
        Bags bags = new Bags(0, 0, 0, 0, 0);
        int handovers = 0;
        for (HandoverView x : jdbc.query(HANDOVER_SQL + " WHERE x.hospital_id = ? AND x.handed_over_at >= ? AND x.handed_over_at < ? ORDER BY x.handed_over_at",
                (rs, i) -> handover(rs), h, Db.ts(IndiaTime.startOf(ym.atDay(1))), Db.ts(IndiaTime.startOf(ym.plusMonths(1).atDay(1))))) {
            LocalDate d = IndiaTime.dateOf(x.handedOverAt());
            handed.merge(d, Kg.zero().plus(x.yellowKg(), x.redKg(), x.whiteKg(), x.blueKg()), Kg::plus);
            manifests.computeIfAbsent(d, k -> new ArrayList<>()).add(x.manifestNumber());
            bags = bags.plus(x.yellowBags(), x.redBags(), x.whiteBags(), x.blueBags());
            handovers++;
        }
        LocalDate today = IndiaTime.today();
        List<DayRow> days = new ArrayList<>();
        Kg totalGen = Kg.zero();
        Kg totalHanded = Kg.zero();
        int missing = 0;
        for (LocalDate d = ym.atDay(1); !d.isAfter(ym.atEndOfMonth()); d = d.plusDays(1)) {
            Kg g = generated.get(d);
            Kg x = handed.get(d);
            // Today is not missing until the day is over.
            if (g == null && d.isBefore(today)) missing++;
            if (g != null) totalGen = totalGen.plus(g);
            if (x != null) totalHanded = totalHanded.plus(x);
            if (d.isAfter(today) && g == null && x == null) continue;
            days.add(new DayRow(d, g == null ? Kg.zero() : g, x == null ? Kg.zero() : x, manifests.getOrDefault(d, List.of()), g != null));
        }
        // Waiting for collection at the end of the month (or now): everything weighed so far less everything collected.
        Instant end = ym.equals(YearMonth.from(today)) ? Instant.now() : IndiaTime.startOf(ym.plusMonths(1).atDay(1));
        BigDecimal allGen = jdbc.queryForObject("""
                SELECT COALESCE(sum(yellow_kg + red_kg + white_kg + blue_kg), 0) FROM bmw_entries WHERE hospital_id = ? AND entry_date < ?
                """, BigDecimal.class, h, IndiaTime.dateOf(end).plusDays(ym.equals(YearMonth.from(today)) ? 1 : 0));
        BigDecimal allOut = jdbc.queryForObject("""
                SELECT COALESCE(sum(yellow_kg + red_kg + white_kg + blue_kg), 0) FROM bmw_handovers WHERE hospital_id = ? AND handed_over_at < ?
                """, BigDecimal.class, h, Db.ts(end));
        BigDecimal waiting = (allGen == null ? BigDecimal.ZERO : allGen).subtract(allOut == null ? BigDecimal.ZERO : allOut).max(BigDecimal.ZERO);
        Map<String, Object> hosp = hospital(h);
        return new MonthSummary(ym.format(MONTH), (String) hosp.get("name"), (String) hosp.get("address"), settings(h), days,
                totalGen, totalHanded, bags, handovers, generated.size(), missing, totalGen.divide(generated.size()),
                waiting.setScale(2, java.math.RoundingMode.HALF_UP));
    }

    /** Calendar-year figures for the annual report (Form IV), which covers January to December. */
    @Transactional(readOnly = true)
    public YearSummary annual(int year) {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate today = IndiaTime.today();
        if (year < 2000 || year > today.getYear()) throw new BadRequestException("Choose a year from 2000 to this year");
        List<MonthRow> months = new ArrayList<>();
        Kg gen = Kg.zero();
        Kg handed = Kg.zero();
        Bags bags = new Bags(0, 0, 0, 0, 0);
        int handovers = 0;
        int daysRecorded = 0;
        int counted = 0;
        for (int m = 1; m <= 12; m++) {
            YearMonth ym = YearMonth.of(year, m);
            if (ym.isAfter(YearMonth.from(today))) break;
            Map<String, Object> g = jdbc.queryForMap("""
                    SELECT COALESCE(sum(yellow_kg), 0) y, COALESCE(sum(red_kg), 0) r, COALESCE(sum(white_kg), 0) w,
                           COALESCE(sum(blue_kg), 0) b, count(DISTINCT entry_date) days
                    FROM bmw_entries WHERE hospital_id = ? AND entry_date BETWEEN ? AND ?
                    """, h, ym.atDay(1), ym.atEndOfMonth());
            Map<String, Object> x = jdbc.queryForMap("""
                    SELECT COALESCE(sum(yellow_kg), 0) y, COALESCE(sum(red_kg), 0) r, COALESCE(sum(white_kg), 0) w,
                           COALESCE(sum(blue_kg), 0) b, COALESCE(sum(yellow_bags), 0) yb, COALESCE(sum(red_bags), 0) rb,
                           COALESCE(sum(white_bags), 0) wb, COALESCE(sum(blue_bags), 0) bb, count(*) n
                    FROM bmw_handovers WHERE hospital_id = ? AND handed_over_at >= ? AND handed_over_at < ?
                    """, h, Db.ts(IndiaTime.startOf(ym.atDay(1))), Db.ts(IndiaTime.startOf(ym.plusMonths(1).atDay(1))));
            Kg mg = Kg.zero().plus(dec(g.get("y")), dec(g.get("r")), dec(g.get("w")), dec(g.get("b")));
            Kg mx = Kg.zero().plus(dec(x.get("y")), dec(x.get("r")), dec(x.get("w")), dec(x.get("b")));
            Bags mb = new Bags(0, 0, 0, 0, 0).plus(num(x.get("yb")), num(x.get("rb")), num(x.get("wb")), num(x.get("bb")));
            int days = num(g.get("days"));
            // The monthly average is over the months that have records (a hospital that starts mid-year).
            if (days > 0) counted++;
            months.add(new MonthRow(ym.format(MONTH), mg, mx, mb, num(x.get("n")), days));
            gen = gen.plus(mg);
            handed = handed.plus(mx);
            bags = bags.plus(mb.yellow(), mb.red(), mb.white(), mb.blue());
            handovers += num(x.get("n"));
            daysRecorded += days;
        }
        Integer beds = jdbc.queryForObject("SELECT count(*) FROM beds WHERE hospital_id = ?", Integer.class, h);
        Map<String, Object> hosp = hospital(h);
        return new YearSummary(year, (String) hosp.get("name"), (String) hosp.get("address"), beds == null ? 0 : beds, settings(h),
                months, gen, handed, bags, handovers, counted, gen.divide(counted), gen.divide(daysRecorded), daysRecorded);
    }

    @Transactional
    public String monthlyCsv(String month) {
        MonthSummary s = monthly(month);
        Csv csv = new Csv("Date", "Yellow (kg)", "Red (kg)", "White (kg)", "Blue (kg)", "Total generated (kg)",
                "Handed over: yellow (kg)", "Red (kg)", "White (kg)", "Blue (kg)", "Total handed over (kg)", "Manifest no.");
        for (DayRow d : s.days()) {
            csv.row(d.date().format(DMY), d.recorded() ? d.generated().yellow() : null, d.recorded() ? d.generated().red() : null,
                    d.recorded() ? d.generated().white() : null, d.recorded() ? d.generated().blue() : null,
                    d.recorded() ? d.generated().total() : "Not recorded", d.handedOver().yellow(), d.handedOver().red(),
                    d.handedOver().white(), d.handedOver().blue(), d.handedOver().total(), String.join(" ", d.manifests()));
        }
        csv.row("Total", s.generated().yellow(), s.generated().red(), s.generated().white(), s.generated().blue(), s.generated().total(),
                s.handedOver().yellow(), s.handedOver().red(), s.handedOver().white(), s.handedOver().blue(), s.handedOver().total(),
                s.handovers() + " handovers");
        printed("monthly", s.month() + " (CSV)");
        return csv.toString();
    }

    @Transactional
    public String annualCsv(int year) {
        YearSummary s = annual(year);
        Csv csv = new Csv("Month", "Yellow (kg)", "Red (kg)", "White (kg)", "Blue (kg)", "Total generated (kg)", "Days recorded",
                "Handed over (kg)", "Bags handed over", "Handovers");
        for (MonthRow m : s.months()) {
            csv.row(m.month(), m.generated().yellow(), m.generated().red(), m.generated().white(), m.generated().blue(),
                    m.generated().total(), m.daysRecorded(), m.handedOver().total(), m.bags().total(), m.handovers());
        }
        csv.row("Total", s.generated().yellow(), s.generated().red(), s.generated().white(), s.generated().blue(),
                s.generated().total(), s.daysRecorded(), s.handedOver().total(), s.bagsHandedOver().total(), s.handovers());
        csv.row("Monthly average", s.monthlyAverage().yellow(), s.monthlyAverage().red(), s.monthlyAverage().white(),
                s.monthlyAverage().blue(), s.monthlyAverage().total(), null, null, null, null);
        printed("annual", year + " (CSV)");
        return csv.toString();
    }

    @Transactional
    public void printed(String report, String period) {
        CurrentUser me = CurrentUser.get();
        if (period != null && !period.matches("[0-9]{4}(-[0-9]{2})?( \\(CSV\\))?")) {
            throw new BadRequestException("Period must be a year (2026) or a month (2026-12)");
        }
        String what = switch (report) {
            case "monthly" -> "Biomedical waste monthly summary";
            case "annual" -> "Biomedical waste annual report (Form IV figures)";
            default -> throw new NotFoundException("Report not found");
        };
        audit.record(me.hospitalId(), me.userId(), "BMW_REPORT_PRINTED", "HOSPITAL", me.hospitalId(),
                what + " " + (period == null ? "" : period.length() > 40 ? period.substring(0, 40) : period));
    }

    // ------------------------------------------------------------------ helpers

    private static final String ENTRY_SQL = """
            SELECT e.*, w.name AS ward_name, u.full_name FROM bmw_entries e LEFT JOIN wards w ON w.id = e.ward_id
            LEFT JOIN user_accounts u ON u.id = e.recorded_by
            """;

    private static final String HANDOVER_SQL = """
            SELECT x.*, u.full_name FROM bmw_handovers x LEFT JOIN user_accounts u ON u.id = x.recorded_by
            """;

    private EntryView entry(UUID h, UUID id) {
        List<EntryView> e = jdbc.query(ENTRY_SQL + " WHERE e.id = ? AND e.hospital_id = ?", (rs, i) -> entry(rs), id, h);
        if (e.isEmpty()) throw new NotFoundException("Waste entry not found");
        return e.get(0);
    }

    private static EntryView entry(java.sql.ResultSet rs) throws java.sql.SQLException {
        String location = rs.getString("location");
        BigDecimal y = rs.getBigDecimal("yellow_kg"), r = rs.getBigDecimal("red_kg"), w = rs.getBigDecimal("white_kg"),
                b = rs.getBigDecimal("blue_kg");
        return new EntryView(Db.uuid(rs, "id"), Db.date(rs, "entry_date"), location, Db.uuid(rs, "ward_id"),
                placeName(location, rs.getString("ward_name")), y, r, w, b, y.add(r).add(w).add(b), rs.getString("note"),
                rs.getString("full_name"), Db.instant(rs, "recorded_at"), rs.getInt("amendment_count"));
    }

    private HandoverView handover(UUID h, UUID id) {
        List<HandoverView> x = jdbc.query(HANDOVER_SQL + " WHERE x.id = ? AND x.hospital_id = ?", (rs, i) -> handover(rs), id, h);
        if (x.isEmpty()) throw new NotFoundException("Handover not found");
        return x.get(0);
    }

    private static HandoverView handover(java.sql.ResultSet rs) throws java.sql.SQLException {
        BigDecimal y = rs.getBigDecimal("yellow_kg"), r = rs.getBigDecimal("red_kg"), w = rs.getBigDecimal("white_kg"),
                b = rs.getBigDecimal("blue_kg");
        int yb = rs.getInt("yellow_bags"), rb = rs.getInt("red_bags"), wb = rs.getInt("white_bags"), bb = rs.getInt("blue_bags");
        return new HandoverView(Db.uuid(rs, "id"), Db.instant(rs, "handed_over_at"), rs.getString("operator_name"),
                rs.getString("vehicle_number"), rs.getString("manifest_number"), yb, y, rb, r, wb, w, bb, b, y.add(r).add(w).add(b),
                yb + rb + wb + bb, rs.getString("received_by"), rs.getString("note"), rs.getString("full_name"),
                Db.instant(rs, "recorded_at"), rs.getInt("amendment_count"));
    }

    private static Instant handoverInstant(HandoverRequest r, Instant now) {
        Instant at = r.date().atTime(r.time()).atZone(IndiaTime.ZONE).toInstant();
        if (at.isAfter(now.plusSeconds(600))) throw new BadRequestException("The handover time cannot be in the future");
        if (at.isBefore(now.minusSeconds(3L * 366 * 24 * 3600))) throw new BadRequestException("Handovers older than three years cannot be added");
        BigDecimal total = r.yellowKg().add(r.redKg()).add(r.whiteKg()).add(r.blueKg());
        if (total.signum() <= 0) throw new BadRequestException("Enter the weight handed over in at least one category");
        if ((r.yellowKg().signum() > 0 && r.yellowBags() == 0) || (r.redKg().signum() > 0 && r.redBags() == 0)
                || (r.whiteKg().signum() > 0 && r.whiteBags() == 0) || (r.blueKg().signum() > 0 && r.blueBags() == 0)) {
            throw new BadRequestException("Enter the number of bags or containers for each category with a weight");
        }
        return at;
    }

    private static void checkKg(BigDecimal y, BigDecimal r, BigDecimal w, BigDecimal b) {
        if (y.add(r).add(w).add(b).signum() <= 0) throw new BadRequestException("Enter the weight of at least one category");
    }

    private void requireWard(UUID h, UUID wardId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM wards WHERE id = ? AND hospital_id = ?", Integer.class, wardId, h);
        if (n == null || n == 0) throw new NotFoundException("Ward not found");
    }

    private Map<String, Object> hospital(UUID h) {
        return jdbc.queryForMap("SELECT name, address FROM hospitals WHERE id = ?", h);
    }

    static String placeName(String location, String wardName) {
        return switch (location) {
            case "HOSPITAL" -> "Whole hospital";
            case "OT" -> "Operation theatre";
            default -> wardName == null ? "Ward" : wardName;
        };
    }

    private static Map<String, Object> snapshot(Map<String, Object> row, String... keys) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String k : keys) out.put(k, row.get(k) == null ? null : String.valueOf(row.get(k)));
        return out;
    }

    private static BigDecimal kg(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal dec(Object o) {
        return o == null ? BigDecimal.ZERO : new BigDecimal(o.toString());
    }

    private static int num(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    private static String vehicle(String v) {
        return v.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static LocalDate toDate(Object value) {
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        if (value instanceof LocalDate d) return d;
        return LocalDate.parse(value.toString());
    }

    static YearMonth month(String month) {
        YearMonth ym;
        if (month == null || month.isBlank()) {
            ym = YearMonth.from(IndiaTime.today());
        } else {
            try {
                ym = YearMonth.parse(month.trim(), MONTH);
            } catch (java.time.format.DateTimeParseException e) {
                throw new BadRequestException("Month must be written as YYYY-MM, for example 2026-12");
            }
        }
        if (ym.getYear() < 2000 || ym.isAfter(YearMonth.from(IndiaTime.today()))) {
            throw new BadRequestException("Choose a month from 2000 up to this month");
        }
        return ym;
    }
}
