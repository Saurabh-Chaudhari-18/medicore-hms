package com.medicore.hms.communication;

import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.ipd.IpdService;
import com.medicore.hms.pharmacy.PharmacyService;
import com.medicore.hms.reporting.SummaryController;
import com.medicore.hms.reporting.SummaryController.TodaySummary;
import com.medicore.hms.tenant.HospitalRepository;
import org.springframework.jdbc.core.JdbcTemplate;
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
 * The owner's end-of-day figures, on a screen and as a WhatsApp message to the owner's own number.
 * OPD figures come from the existing today summary, beds from the bed board and stock from the pharmacy
 * alerts; inpatient and pharmacy collections and inpatient dues are added here.
 */
@Service
public class DailySummaryService {

    public record DeskCollection(String desk, BigDecimal amount) {
    }

    public record DailySummary(LocalDate date, String hospitalName,
                               long opdVisits, long opdCompleted, long opdWaiting, long newPatients,
                               int admissions, int discharges, int inpatients,
                               List<DeskCollection> collections, BigDecimal collectionsTotal,
                               BigDecimal opdOutstanding, long opdUnpaidBills, BigDecimal ipdRunningBalance,
                               int ipdUnsettledCount, BigDecimal ipdUnsettledAmount,
                               int bedsTotal, int bedsOccupied, int occupancyPercent,
                               int labPending, int labUrgentPending, int lowStock, int outOfStock, int expiringSoon,
                               boolean ownerConfigured, String ownerName, String ownerPhoneMasked, String ownerLanguage,
                               String message, Instant lastSentAt) {
    }

    /** Discharged patients whose bill is still open are counted for this many days. */
    static final int UNSETTLED_DAYS = 60;

    private final SummaryController today;
    private final IpdService ipd;
    private final PharmacyService pharmacy;
    private final JdbcTemplate jdbc;
    private final MessageTemplateService templates;
    private final WhatsAppService whatsapp;
    private final HospitalRepository hospitals;

    public DailySummaryService(SummaryController today, IpdService ipd, PharmacyService pharmacy, JdbcTemplate jdbc,
                               MessageTemplateService templates, WhatsAppService whatsapp, HospitalRepository hospitals) {
        this.today = today;
        this.ipd = ipd;
        this.pharmacy = pharmacy;
        this.jdbc = jdbc;
        this.templates = templates;
        this.whatsapp = whatsapp;
        this.hospitals = hospitals;
    }

    @Transactional(readOnly = true)
    public DailySummary summary() {
        UUID h = CurrentUser.get().hospitalId();
        LocalDate date = IndiaTime.today();
        TodaySummary opd = today.today();
        IpdService.Board board = ipd.board();
        PharmacyService.Alerts stock = pharmacy.alerts();
        Instant from = IndiaTime.startOf(date);
        Instant to = IndiaTime.startOf(date.plusDays(1));

        BigDecimal ipdIn = jdbc.queryForObject("""
                SELECT coalesce(sum(CASE WHEN kind = 'REFUND' THEN -amount ELSE amount END), 0) FROM ipd_payments
                WHERE hospital_id = ? AND received_at >= ? AND received_at < ?
                """, BigDecimal.class, h, Db.ts(from), Db.ts(to));
        BigDecimal pharmacyIn = jdbc.queryForObject("""
                SELECT coalesce(sum(total), 0) FROM pharmacy_sales
                WHERE hospital_id = ? AND payment_mode IS NOT NULL AND created_at >= ? AND created_at < ?
                """, BigDecimal.class, h, Db.ts(from), Db.ts(to));
        List<DeskCollection> collections = List.of(
                new DeskCollection("OPD billing", money(opd.collections())),
                new DeskCollection("IPD billing", money(ipdIn)),
                new DeskCollection("Pharmacy counter", money(pharmacyIn)));
        BigDecimal total = collections.stream().map(DeskCollection::amount).reduce(BigDecimal.ZERO, BigDecimal::add);

        Long unpaid = jdbc.queryForObject("SELECT count(*) FROM invoices WHERE hospital_id = ? AND status <> 'PAID'", Long.class, h);

        BigDecimal running = BigDecimal.ZERO;
        for (UUID id : jdbc.queryForList("SELECT id FROM admissions WHERE hospital_id = ? AND status = 'ADMITTED'", UUID.class, h)) {
            BigDecimal balance = ipd.bill(h, id).balance();
            if (balance.signum() > 0) running = running.add(balance);
        }
        int unsettled = 0;
        BigDecimal unsettledAmount = BigDecimal.ZERO;
        for (UUID id : jdbc.queryForList("SELECT id FROM admissions WHERE hospital_id = ? AND status = 'DISCHARGED' AND discharged_at >= ?",
                UUID.class, h, Db.ts(IndiaTime.startOf(date.minusDays(UNSETTLED_DAYS))))) {
            BigDecimal balance = ipd.bill(h, id).balance();
            if (balance.signum() > 0) {
                unsettled++;
                unsettledAmount = unsettledAmount.add(balance);
            }
        }

        Map<String, Object> lab = jdbc.queryForMap("""
                SELECT count(*) AS pending, count(*) FILTER (WHERE priority = 'URGENT') AS urgent FROM lab_orders
                WHERE hospital_id = ? AND status IN ('ORDERED', 'COLLECTED')
                """, h);

        int occupancy = board.totalBeds() == 0 ? 0 : Math.round(board.occupied() * 100f / board.totalBeds());
        MessageTemplateService.SettingsView settings = templates.settings(h);
        String lang = settings.ownerLanguage() == null ? "en" : settings.ownerLanguage();
        String phone = settings.ownerPhone();

        DailySummary s = new DailySummary(date, hospitals.findById(h).orElseThrow().getName(),
                opd.appointments(), opd.completed(), opd.waiting(), opd.registrations(),
                board.admittedToday(), board.dischargedToday(), board.occupied(),
                collections, total, money(opd.outstanding()), unpaid == null ? 0 : unpaid, money(running),
                unsettled, money(unsettledAmount), board.totalBeds(), board.occupied(), occupancy,
                ((Number) lab.get("pending")).intValue(), ((Number) lab.get("urgent")).intValue(),
                stock.lowStock(), stock.outOfStock(), stock.expiringSoon(),
                phone != null, settings.ownerName(), phone == null ? null : WhatsAppService.mask(phone), lang, null,
                lastSent(h, from));
        return withMessage(s, message(h, s, lang));
    }

    /** Opens WhatsApp to the owner's number with the summary, and logs it. */
    @Transactional
    public WhatsAppService.SendResult send() {
        CurrentUser me = CurrentUser.get();
        MessageTemplateService.SettingsView settings = templates.settings(me.hospitalId());
        if (settings.ownerPhone() == null) {
            throw new BadRequestException("Add the owner's WhatsApp number in Settings > WhatsApp messages first");
        }
        DailySummary s = summary();
        UUID id = whatsapp.log(me, null, MessageType.DAILY_SUMMARY, null, settings.ownerPhone(), s.ownerLanguage(), s.message());
        return new WhatsAppService.SendResult(id, WhatsAppService.link(settings.ownerPhone(), s.message()),
                WhatsAppService.mask(settings.ownerPhone()), s.ownerLanguage(), s.message());
    }

    private Instant lastSent(UUID h, Instant from) {
        List<Instant> last = jdbc.query("""
                SELECT sent_at FROM whatsapp_messages WHERE hospital_id = ? AND message_type = 'DAILY_SUMMARY' AND sent_at >= ?
                ORDER BY sent_at DESC LIMIT 1
                """, (rs, i) -> Db.instant(rs, "sent_at"), h, Db.ts(from));
        return last.isEmpty() ? null : last.get(0);
    }

    private String message(UUID h, DailySummary s, String lang) {
        Map<String, String> values = new java.util.HashMap<>(whatsapp.hospitalValues(h, lang));
        values.put("date", MarathiDirections.date(s.date(), lang));
        values.put("summary", lines(s, lang));
        return MessageTemplateService.render(templates.body(h, MessageType.DAILY_SUMMARY, lang), values);
    }

    /** The figures as short lines for a phone screen. */
    static String lines(DailySummary s, String lang) {
        boolean mr = "mr".equals(lang);
        List<String> out = new ArrayList<>();
        String rs = WhatsAppService.rupees(s.collectionsTotal());
        String opd = WhatsAppService.rupees(s.collections().get(0).amount());
        String ipdIn = WhatsAppService.rupees(s.collections().get(1).amount());
        String ph = WhatsAppService.rupees(s.collections().get(2).amount());
        if (mr) {
            out.add("ओपीडी: " + n(s.opdVisits(), true) + " रुग्ण (" + n(s.opdCompleted(), true) + " तपासले, "
                    + n(s.opdWaiting(), true) + " थांबलेले), नवीन नोंदणी " + n(s.newPatients(), true));
            out.add("आयपीडी: " + n(s.admissions(), true) + " दाखल, " + n(s.discharges(), true) + " डिस्चार्ज, "
                    + n(s.bedsOccupied(), true) + "/" + n(s.bedsTotal(), true) + " बेड भरलेले (" + n(s.occupancyPercent(), true) + "%)");
            out.add("आजची जमा: " + rs + " (ओपीडी " + opd + " · आयपीडी " + ipdIn + " · फार्मसी " + ph + ")");
            out.add("बाकी: ओपीडी " + WhatsAppService.rupees(s.opdOutstanding()) + " (" + n(s.opdUnpaidBills(), true) + " बिले)"
                    + " · दाखल रुग्णांचे " + WhatsAppService.rupees(s.ipdRunningBalance())
                    + " · डिस्चार्ज झालेले " + n(s.ipdUnsettledCount(), true) + " रुग्ण " + WhatsAppService.rupees(s.ipdUnsettledAmount()));
            out.add("लॅब: " + n(s.labPending(), true) + " रिपोर्ट बाकी" + (s.labUrgentPending() > 0 ? " (" + n(s.labUrgentPending(), true) + " तातडीचे)" : ""));
            out.add("औषध साठा: " + n(s.lowStock(), true) + " कमी, " + n(s.outOfStock(), true) + " संपलेले, "
                    + n(s.expiringSoon(), true) + " बॅच लवकर एक्सपायर");
        } else {
            out.add("OPD: " + s.opdVisits() + " visits (" + s.opdCompleted() + " seen, " + s.opdWaiting() + " waiting), "
                    + s.newPatients() + " new patients");
            out.add("IPD: " + s.admissions() + " admitted, " + s.discharges() + " discharged, " + s.bedsOccupied() + " of "
                    + s.bedsTotal() + " beds in use (" + s.occupancyPercent() + "%)");
            out.add("Collections: " + rs + " (OPD " + opd + " · IPD " + ipdIn + " · Pharmacy " + ph + ")");
            out.add("Outstanding: OPD " + WhatsAppService.rupees(s.opdOutstanding()) + " on " + s.opdUnpaidBills() + " bills"
                    + " · inpatients " + WhatsAppService.rupees(s.ipdRunningBalance())
                    + " · " + s.ipdUnsettledCount() + " discharged unpaid " + WhatsAppService.rupees(s.ipdUnsettledAmount()));
            out.add("Lab: " + s.labPending() + " reports pending" + (s.labUrgentPending() > 0 ? " (" + s.labUrgentPending() + " urgent)" : ""));
            out.add("Pharmacy: " + s.lowStock() + " medicines low, " + s.outOfStock() + " out of stock, "
                    + s.expiringSoon() + " batches expiring soon");
        }
        return String.join("\n", out);
    }

    private static String n(long v, boolean mr) {
        return mr ? MarathiDirections.digits(String.valueOf(v)) : String.valueOf(v);
    }

    private static BigDecimal money(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static DailySummary withMessage(DailySummary s, String message) {
        return new DailySummary(s.date(), s.hospitalName(), s.opdVisits(), s.opdCompleted(), s.opdWaiting(), s.newPatients(),
                s.admissions(), s.discharges(), s.inpatients(), s.collections(), s.collectionsTotal(), s.opdOutstanding(),
                s.opdUnpaidBills(), s.ipdRunningBalance(), s.ipdUnsettledCount(), s.ipdUnsettledAmount(), s.bedsTotal(),
                s.bedsOccupied(), s.occupancyPercent(), s.labPending(), s.labUrgentPending(), s.lowStock(), s.outOfStock(),
                s.expiringSoon(), s.ownerConfigured(), s.ownerName(), s.ownerPhoneMasked(), s.ownerLanguage(), message,
                s.lastSentAt());
    }

}
