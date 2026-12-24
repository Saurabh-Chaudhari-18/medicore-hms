package com.medicore.hms.medication;

import com.medicore.hms.common.IndiaTime;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The ward's standard dose times for each frequency (India time), and the doses that fall in a window. No database. */
public final class MedicationSchedule {

    private MedicationSchedule() {
    }

    private static List<LocalTime> at(int... hours) {
        List<LocalTime> out = new ArrayList<>();
        for (int h : hours) out.add(LocalTime.of(h, 0));
        return out;
    }

    /** Standard round times. STAT is given once at the start time; SOS only when needed, so it has none. */
    public static final Map<String, List<LocalTime>> TIMES = Map.ofEntries(
            Map.entry("OD", at(8)),
            Map.entry("BD", at(8, 20)),
            Map.entry("TDS", at(8, 14, 20)),
            Map.entry("QID", at(8, 12, 16, 20)),
            Map.entry("Q4H", at(2, 6, 10, 14, 18, 22)),
            Map.entry("Q6H", at(0, 6, 12, 18)),
            Map.entry("Q8H", at(6, 14, 22)),
            Map.entry("Q12H", at(8, 20)),
            Map.entry("HS", at(22)),
            Map.entry("STAT", List.of()),
            Map.entry("SOS", List.of()));

    /**
     * The scheduled doses of an order from windowStart (inclusive) to windowEnd (exclusive): standard times from the
     * order's start onwards (a time earlier than the start on the first day is not due), stopping at the stop time.
     */
    public static List<Instant> doses(String frequency, Instant start, Instant stop, Instant windowStart, Instant windowEnd) {
        List<Instant> out = new ArrayList<>();
        if ("STAT".equals(frequency)) {
            if (!start.isBefore(windowStart) && start.isBefore(windowEnd)) out.add(start);
            return out;
        }
        Instant from = start.isAfter(windowStart) ? start : windowStart;
        Instant to = stop != null && stop.isBefore(windowEnd) ? stop : windowEnd;
        if (!from.isBefore(to)) return out;
        List<LocalTime> times = TIMES.getOrDefault(frequency, List.of());
        if (times.isEmpty()) return out;
        LocalDate day = IndiaTime.dateOf(from).minusDays(1);
        LocalDate last = IndiaTime.dateOf(to).plusDays(1);
        while (!day.isAfter(last)) {
            for (LocalTime t : times) {
                Instant dose = day.atTime(t).atZone(IndiaTime.ZONE).toInstant();
                if (!dose.isBefore(from) && dose.isBefore(to)) out.add(dose);
            }
            day = day.plusDays(1);
        }
        out.sort(null);
        return out;
    }

    /** DUE from an hour before to an hour after the time; OVERDUE once more than an hour late. */
    public static String state(Instant scheduled, Instant now) {
        if (now.isAfter(scheduled.plusSeconds(3600))) return "OVERDUE";
        if (!now.isBefore(scheduled.minusSeconds(3600))) return "DUE";
        return "UPCOMING";
    }
}
