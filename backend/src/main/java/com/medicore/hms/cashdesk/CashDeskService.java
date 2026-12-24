package com.medicore.hms.cashdesk;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.identity.Role;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The cash desk: what each member of staff collected in a day (OPD bills, inpatient deposits, payments and
 * refunds, pharmacy counter sales) by mode, and closing the day against the counted cash.
 *
 * Rule for a closed day: once a person closes their day, the system refuses any further payment or refund
 * taken by that person on that date (it does not move it to the next day). The cashier asks the admin to
 * reopen the day, which is recorded with a reason, takes the payment and closes again. This keeps the
 * closed figures equal to the cash handed over, and every receipt dated on the day it was taken.
 *
 * Insurer and scheme settlements arrive in the bank, not in the drawer, so they are not part of a cashier's day.
 */
@Service
public class CashDeskService {

    public static final List<String> STREAMS = List.of("OPD", "IPD", "PHARMACY");

    public record CloseRequest(@NotNull LocalDate date,
                               @NotNull @DecimalMin("0") @DecimalMax("10000000") @Digits(integer = 10, fraction = 2) BigDecimal openingFloat,
                               @NotNull @DecimalMin("0") @DecimalMax("100000000") @Digits(integer = 10, fraction = 2) BigDecimal countedCash,
                               @Size(max = 300) String differenceReason) {
    }

    public record ReopenRequest(@NotBlank @Size(max = 300) String reason) {
    }

    /** One money movement at the desk. Refunds carry a negative amount. */
    public record Entry(String stream, String kind, String number, String patientName, String uhid, String mode,
                        String reference, BigDecimal amount, Instant at) {
    }

    public record StreamRow(String stream, BigDecimal cash, BigDecimal upi, BigDecimal card, BigDecimal total) {
    }

    public record CloseView(UUID id, String status, BigDecimal openingFloat, BigDecimal cashIn, BigDecimal cashOut,
                            BigDecimal upiTotal, BigDecimal cardTotal, BigDecimal expectedCash, BigDecimal countedCash,
                            BigDecimal difference, String differenceReason, int entries, String closedByName,
                            Instant closedAt, String reopenedByName, Instant reopenedAt, String reopenReason) {
    }

    public record DayReport(LocalDate date, UUID userId, String userName, String role, List<StreamRow> streams,
                            BigDecimal cashIn, BigDecimal cashOut, BigDecimal netCash, BigDecimal upiTotal,
                            BigDecimal cardTotal, BigDecimal netTotal, List<Entry> entries, CloseView closed,
                            List<CloseView> history, boolean canClose, boolean canReopen) {
    }

    public record StaffDay(UUID userId, String name, String role, int entries, BigDecimal cash, BigDecimal upi,
                           BigDecimal card, BigDecimal total, String status, BigDecimal difference, UUID closeId) {
    }

    private static final DateTimeFormatter DDMMYYYY = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final JdbcTemplate jdbc;
    private final CounterService counters;
    private final AuditService audit;

    public CashDeskService(JdbcTemplate jdbc, CounterService counters, AuditService audit) {
        this.jdbc = jdbc;
        this.counters = counters;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ the guard used by every payment

    /**
     * Called inside the payment's own transaction, before money is recorded. Refuses the payment if the
     * person taking it has already closed today's cash. The lock makes a payment and a close at the same
     * moment happen one after the other.
     */
    @Transactional
    public void assertOpen(UUID hospitalId, UUID userId) {
        LocalDate today = IndiaTime.today();
        counters.lock(lockKey(hospitalId, userId, today));
        List<Instant> closedAt = jdbc.query("""
                SELECT closed_at FROM cash_day_closes
                WHERE hospital_id = ? AND user_id = ? AND business_date = ? AND status = 'CLOSED'
                """, (rs, i) -> Db.instant(rs, "closed_at"), hospitalId, userId, today);
        if (!closedAt.isEmpty()) {
            throw new ConflictException("You closed your cash for " + today.format(DDMMYYYY) + " at "
                    + closedAt.get(0).atZone(IndiaTime.ZONE).format(HHMM)
                    + ". Ask the admin to reopen your day before taking more payments or refunds.");
        }
    }

    // ------------------------------------------------------------------ reports

    @Transactional(readOnly = true)
    public DayReport day(LocalDate date, UUID forUser) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        LocalDate day = date == null ? IndiaTime.today() : date;
        UUID userId = forUser == null ? me.userId() : forUser;
        if (!userId.equals(me.userId()) && me.role() != Role.ADMIN) {
            throw new NotFoundException("Staff member not found");
        }
        List<Map<String, Object>> user = jdbc.queryForList(
                "SELECT full_name, role FROM user_accounts WHERE id = ? AND hospital_id = ?", userId, h);
        if (user.isEmpty()) {
            throw new NotFoundException("Staff member not found");
        }
        return report(h, userId, (String) user.get(0).get("full_name"), (String) user.get(0).get("role"), day, me);
    }

    @Transactional(readOnly = true)
    public List<StaffDay> overview(LocalDate date) {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate day = date == null ? IndiaTime.today() : date;
        Map<UUID, List<Entry>> byUser = new LinkedHashMap<>();
        for (Object[] row : entriesWithUser(h, null, day)) {
            byUser.computeIfAbsent((UUID) row[0], k -> new ArrayList<>()).add((Entry) row[1]);
        }
        Map<UUID, Map<String, Object>> closes = new LinkedHashMap<>();
        for (Map<String, Object> c : jdbc.queryForList("""
                SELECT id, user_id, status, difference FROM cash_day_closes
                WHERE hospital_id = ? AND business_date = ? ORDER BY closed_at
                """, h, day)) {
            closes.put((UUID) c.get("user_id"), c); // the latest row wins
        }
        List<UUID> ids = new ArrayList<>(byUser.keySet());
        closes.keySet().stream().filter(id -> !ids.contains(id)).forEach(ids::add);
        List<StaffDay> out = new ArrayList<>();
        for (UUID id : ids) {
            List<Map<String, Object>> u = jdbc.queryForList(
                    "SELECT full_name, role FROM user_accounts WHERE id = ? AND hospital_id = ?", id, h);
            if (u.isEmpty()) continue;
            List<Entry> entries = byUser.getOrDefault(id, List.of());
            BigDecimal cash = sum(entries, "CASH"), upi = sum(entries, "UPI"), card = sum(entries, "CARD");
            Map<String, Object> c = closes.get(id);
            out.add(new StaffDay(id, (String) u.get(0).get("full_name"), (String) u.get(0).get("role"), entries.size(),
                    cash, upi, card, cash.add(upi).add(card), c == null ? "OPEN" : (String) c.get("status"),
                    c == null ? null : (BigDecimal) c.get("difference"), c == null ? null : (UUID) c.get("id")));
        }
        out.sort(Comparator.comparing(StaffDay::name));
        return out;
    }

    // ------------------------------------------------------------------ close and reopen

    @Transactional
    public DayReport close(CloseRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        if (r.date().isAfter(IndiaTime.today())) {
            throw new BadRequestException("You cannot close a day that has not started yet");
        }
        // A forgotten day can be closed later, but only recent ones: closing far-past days would block corrections.
        if (r.date().isBefore(IndiaTime.today().minusDays(31))) {
            throw new BadRequestException("Only the last 31 days can be closed here. Ask the admin about older days.");
        }
        counters.lock(lockKey(h, me.userId(), r.date()));
        Integer already = jdbc.queryForObject("""
                SELECT count(*) FROM cash_day_closes WHERE hospital_id = ? AND user_id = ? AND business_date = ? AND status = 'CLOSED'
                """, Integer.class, h, me.userId(), r.date());
        if (already != null && already > 0) {
            throw new ConflictException("This day is already closed");
        }
        List<Entry> entries = entries(h, me.userId(), r.date());
        BigDecimal float0 = r.openingFloat().setScale(2, RoundingMode.HALF_UP);
        BigDecimal cashIn = positive(entries, "CASH");
        BigDecimal cashOut = negative(entries, "CASH");
        BigDecimal expected = float0.add(cashIn).subtract(cashOut);
        BigDecimal counted = r.countedCash().setScale(2, RoundingMode.HALF_UP);
        BigDecimal difference = counted.subtract(expected);
        String reason = r.differenceReason() == null || r.differenceReason().isBlank() ? null : r.differenceReason().trim();
        if (difference.signum() != 0 && reason == null) {
            throw new BadRequestException("The counted cash is " + (difference.signum() > 0 ? "more" : "less")
                    + " than expected by ₹" + difference.abs() + ". Write the reason before closing the day.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO cash_day_closes (id, hospital_id, user_id, business_date, status, opening_float, cash_in, cash_out,
                    upi_total, card_total, expected_cash, counted_cash, difference, difference_reason, entries, closed_by, closed_at)
                VALUES (?, ?, ?, ?, 'CLOSED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, me.userId(), r.date(), float0, cashIn, cashOut, sum(entries, "UPI"), sum(entries, "CARD"),
                expected, counted, difference, reason, entries.size(), me.userId(), Db.ts(Instant.now()));
        audit.record(h, me.userId(), "CASH_DAY_CLOSED", "CASH_DAY", id, r.date().format(DDMMYYYY) + ": expected ₹"
                + expected + ", counted ₹" + counted + (difference.signum() == 0 ? "" : ", difference ₹" + difference + " (" + reason + ")"));
        return report(h, me.userId(), me.fullName(), me.role().name(), r.date(), me);
    }

    @Transactional
    public DayReport reopen(UUID closeId, ReopenRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT c.id, c.user_id, c.business_date, c.status, u.full_name, u.role FROM cash_day_closes c
                JOIN user_accounts u ON u.id = c.user_id WHERE c.id = ? AND c.hospital_id = ? FOR UPDATE OF c
                """, closeId, h);
        if (rows.isEmpty()) {
            throw new NotFoundException("Closed day not found");
        }
        Map<String, Object> row = rows.get(0);
        if (!"CLOSED".equals(row.get("status"))) {
            throw new BadRequestException("This day is already open");
        }
        LocalDate date = ((java.sql.Date) row.get("business_date")).toLocalDate();
        UUID userId = (UUID) row.get("user_id");
        counters.lock(lockKey(h, userId, date));
        jdbc.update("""
                UPDATE cash_day_closes SET status = 'REOPENED', reopened_by = ?, reopened_at = ?, reopen_reason = ?
                WHERE id = ? AND hospital_id = ?
                """, me.userId(), Db.ts(Instant.now()), r.reason().trim(), closeId, h);
        audit.record(h, me.userId(), "CASH_DAY_REOPENED", "CASH_DAY", closeId,
                row.get("full_name") + ", " + date.format(DDMMYYYY) + ": " + r.reason().trim());
        return report(h, userId, (String) row.get("full_name"), (String) row.get("role"), date, me);
    }

    // ------------------------------------------------------------------ building the report

    private DayReport report(UUID h, UUID userId, String name, String role, LocalDate day, CurrentUser me) {
        List<Entry> entries = entries(h, userId, day);
        List<StreamRow> streams = new ArrayList<>();
        for (String s : STREAMS) {
            List<Entry> part = entries.stream().filter(e -> e.stream().equals(s)).toList();
            BigDecimal cash = sum(part, "CASH"), upi = sum(part, "UPI"), card = sum(part, "CARD");
            streams.add(new StreamRow(s, cash, upi, card, cash.add(upi).add(card)));
        }
        BigDecimal cashIn = positive(entries, "CASH");
        BigDecimal cashOut = negative(entries, "CASH");
        BigDecimal upi = sum(entries, "UPI"), card = sum(entries, "CARD");
        List<CloseView> history = jdbc.query("""
                SELECT c.*, cb.full_name AS closed_by_name, rb.full_name AS reopened_by_name FROM cash_day_closes c
                LEFT JOIN user_accounts cb ON cb.id = c.closed_by LEFT JOIN user_accounts rb ON rb.id = c.reopened_by
                WHERE c.hospital_id = ? AND c.user_id = ? AND c.business_date = ? ORDER BY c.closed_at DESC
                """, (rs, i) -> new CloseView(Db.uuid(rs, "id"), rs.getString("status"), Db.money(rs, "opening_float"),
                Db.money(rs, "cash_in"), Db.money(rs, "cash_out"), Db.money(rs, "upi_total"), Db.money(rs, "card_total"),
                Db.money(rs, "expected_cash"), Db.money(rs, "counted_cash"), Db.money(rs, "difference"),
                rs.getString("difference_reason"), rs.getInt("entries"), rs.getString("closed_by_name"),
                Db.instant(rs, "closed_at"), rs.getString("reopened_by_name"), Db.instant(rs, "reopened_at"),
                rs.getString("reopen_reason")), h, userId, day);
        CloseView closed = history.stream().filter(c -> "CLOSED".equals(c.status())).findFirst().orElse(null);
        boolean self = userId.equals(me.userId());
        return new DayReport(day, userId, name, role, streams, cashIn, cashOut, cashIn.subtract(cashOut), upi, card,
                cashIn.subtract(cashOut).add(upi).add(card), entries, closed, history,
                self && closed == null && !day.isAfter(IndiaTime.today()), me.role() == Role.ADMIN && closed != null);
    }

    /** The day's entries for one person, oldest first. */
    public List<Entry> entries(UUID h, UUID userId, LocalDate day) {
        return entriesWithUser(h, userId, day).stream().map(r -> (Entry) r[1]).toList();
    }

    /** {userId, Entry} for one person, or for everyone when userId is null. */
    private List<Object[]> entriesWithUser(UUID h, UUID userId, LocalDate day) {
        Object from = Db.ts(IndiaTime.startOf(day));
        Object to = Db.ts(IndiaTime.startOf(day.plusDays(1)));
        String userFilterOpd = userId == null ? "" : " AND p.received_by = ?";
        String userFilterPh = userId == null ? "" : " AND s.created_by = ?";
        List<Object> args = new ArrayList<>();
        args.add(h); args.add(from); args.add(to); if (userId != null) args.add(userId);
        args.add(h); args.add(from); args.add(to); if (userId != null) args.add(userId);
        args.add(h); args.add(from); args.add(to); if (userId != null) args.add(userId);
        return jdbc.query("""
                SELECT p.received_by AS user_id, 'OPD' AS stream, 'OPD_PAYMENT' AS kind, p.receipt_number AS number,
                       pt.first_name || ' ' || pt.last_name AS patient_name, pt.uhid, p.mode, p.reference, p.amount, p.received_at AS at
                FROM payments p JOIN invoices i ON i.id = p.invoice_id JOIN patients pt ON pt.id = i.patient_id
                WHERE p.hospital_id = ? AND p.received_at >= ? AND p.received_at < ?""" + userFilterOpd + """

                UNION ALL
                SELECT p.received_by, 'IPD', 'IPD_' || p.kind, p.receipt_number, pt.first_name || ' ' || pt.last_name, pt.uhid,
                       p.mode, p.reference, CASE WHEN p.kind = 'REFUND' THEN -p.amount ELSE p.amount END, p.received_at
                FROM ipd_payments p JOIN admissions a ON a.id = p.admission_id JOIN patients pt ON pt.id = a.patient_id
                WHERE p.hospital_id = ? AND p.kind <> 'INSURER' AND p.received_at >= ? AND p.received_at < ?""" + userFilterOpd + """

                UNION ALL
                SELECT s.created_by, 'PHARMACY', 'PHARMACY_SALE', s.sale_number,
                       COALESCE(pt.first_name || ' ' || pt.last_name, s.customer_name), pt.uhid, s.payment_mode,
                       s.payment_reference, s.total, s.created_at
                FROM pharmacy_sales s LEFT JOIN patients pt ON pt.id = s.patient_id
                WHERE s.hospital_id = ? AND s.payment_mode IS NOT NULL AND s.created_at >= ? AND s.created_at < ?""" + userFilterPh + """

                ORDER BY at
                """, (rs, i) -> new Object[]{Db.uuid(rs, "user_id"), new Entry(rs.getString("stream"), rs.getString("kind"),
                rs.getString("number"), rs.getString("patient_name"), rs.getString("uhid"), rs.getString("mode"),
                rs.getString("reference"), Db.money(rs, "amount"), Db.instant(rs, "at"))}, args.toArray());
    }

    private static BigDecimal sum(List<Entry> entries, String mode) {
        return entries.stream().filter(e -> mode.equals(e.mode())).map(Entry::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal positive(List<Entry> entries, String mode) {
        return entries.stream().filter(e -> mode.equals(e.mode()) && e.amount().signum() > 0).map(Entry::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    /** Money paid out (refunds), as a positive figure. */
    private static BigDecimal negative(List<Entry> entries, String mode) {
        return entries.stream().filter(e -> mode.equals(e.mode()) && e.amount().signum() < 0).map(e -> e.amount().negate())
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static String lockKey(UUID h, UUID userId, LocalDate date) {
        return "cashday:" + h + ":" + userId + ":" + date;
    }
}
