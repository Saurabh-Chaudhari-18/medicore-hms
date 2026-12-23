package com.medicore.hms.booking;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a doctor's OPD days and timings as the admin typed them ("Mon to Sat",
 * "10:00-14:00, 18:00-21:00") and turns them into bookable slots. Anything it cannot read
 * with certainty, such as "Visiting" or "24 hours", is not offered online: the patient is
 * told to call or walk in instead, which is safer than offering a slot the doctor never keeps.
 */
public final class OpdSchedule {

    public static final int SLOT_MINUTES = 15;

    public record Session(LocalTime from, LocalTime to) {
    }

    private static final Map<String, DayOfWeek> DAYS = Map.ofEntries(
            Map.entry("mon", DayOfWeek.MONDAY), Map.entry("tue", DayOfWeek.TUESDAY),
            Map.entry("wed", DayOfWeek.WEDNESDAY), Map.entry("thu", DayOfWeek.THURSDAY),
            Map.entry("fri", DayOfWeek.FRIDAY), Map.entry("sat", DayOfWeek.SATURDAY),
            Map.entry("sun", DayOfWeek.SUNDAY));

    private static final Pattern RANGE = Pattern.compile("([01]?\\d|2[0-3]):([0-5]\\d)\\s*[-–to]+\\s*([01]?\\d|2[0-4]):([0-5]\\d)");
    private static final Pattern DAY_RANGE = Pattern.compile("^(mon|tue|wed|thu|fri|sat|sun)[a-z]*\\s*(?:-|–|to)\\s*(mon|tue|wed|thu|fri|sat|sun)[a-z]*$");
    private static final Pattern ONE_DAY = Pattern.compile("^(mon|tue|wed|thu|fri|sat|sun)[a-z]*$");

    private OpdSchedule() {
    }

    /** The days a doctor sits in OPD, or an empty set when the text cannot be read. */
    public static Set<DayOfWeek> days(String text) {
        Set<DayOfWeek> result = EnumSet.noneOf(DayOfWeek.class);
        if (text == null || text.isBlank()) {
            return result;
        }
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (t.equals("all days") || t.equals("daily") || t.equals("every day") || t.equals("all week")) {
            return EnumSet.allOf(DayOfWeek.class);
        }
        for (String part : t.split("[,;/&]|\\band\\b")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            Matcher range = DAY_RANGE.matcher(p);
            Matcher one = ONE_DAY.matcher(p);
            if (range.matches()) {
                DayOfWeek from = DAYS.get(range.group(1));
                DayOfWeek to = DAYS.get(range.group(2));
                DayOfWeek d = from;
                result.add(d);
                while (d != to) {
                    d = d.plus(1);
                    result.add(d);
                }
            } else if (one.matches()) {
                result.add(DAYS.get(one.group(1)));
            } else {
                return EnumSet.noneOf(DayOfWeek.class);
            }
        }
        return result;
    }

    /** The OPD sessions in a day, or an empty list when the text cannot be read. */
    public static List<Session> sessions(String text) {
        List<Session> result = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return result;
        }
        Matcher m = RANGE.matcher(text);
        int matchedChars = 0;
        while (m.find()) {
            LocalTime from = LocalTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            int endHour = Integer.parseInt(m.group(3));
            LocalTime to = endHour == 24 ? LocalTime.MAX : LocalTime.of(endHour, Integer.parseInt(m.group(4)));
            if (!to.isAfter(from)) {
                return List.of();
            }
            result.add(new Session(from, to));
            matchedChars += m.group().length();
        }
        // Text left over beyond separators means words we do not understand ("by appointment").
        String rest = RANGE.matcher(text).replaceAll("").replaceAll("[\\s,;&]|and", "");
        if (!rest.isEmpty() || matchedChars == 0) {
            return List.of();
        }
        return result;
    }

    /** Slot start times for one day, in order. */
    public static List<LocalTime> slots(List<Session> sessions) {
        List<LocalTime> result = new ArrayList<>();
        for (Session s : sessions) {
            LocalTime t = s.from();
            while (!t.plusMinutes(SLOT_MINUTES).isAfter(s.to()) && t.plusMinutes(SLOT_MINUTES).isAfter(t)) {
                result.add(t);
                t = t.plusMinutes(SLOT_MINUTES);
            }
        }
        return result;
    }
}
