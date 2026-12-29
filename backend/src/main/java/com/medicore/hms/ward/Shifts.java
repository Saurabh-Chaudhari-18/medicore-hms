package com.medicore.hms.ward;

import com.medicore.hms.common.IndiaTime;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * The hospital's nursing shifts (India time): morning, evening and night, the night running into the next morning.
 * A shift belongs to the hospital day on which it starts, so a day's three shifts make its 24-hour balance. No database.
 */
public record Shifts(LocalTime morning, LocalTime evening, LocalTime night) {

    public static final List<String> NAMES = List.of("MORNING", "EVENING", "NIGHT");

    /** As most Indian hospitals run them: 8 am to 2 pm, 2 pm to 8 pm, 8 pm to 8 am. */
    public static final Shifts DEFAULT = new Shifts(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0));

    public record Slot(LocalDate date, String shift, Instant start, Instant end) {
    }

    public Shifts {
        if (!morning.isBefore(evening) || !evening.isBefore(night)) {
            throw new IllegalArgumentException("Shifts must start in the order morning, evening, night on the same day");
        }
    }

    public Slot at(Instant moment) {
        LocalDateTime local = LocalDateTime.ofInstant(moment, IndiaTime.ZONE);
        LocalTime t = local.toLocalTime();
        LocalDate d = local.toLocalDate();
        if (t.isBefore(morning)) return slot(d.minusDays(1), "NIGHT");
        if (t.isBefore(evening)) return slot(d, "MORNING");
        if (t.isBefore(night)) return slot(d, "EVENING");
        return slot(d, "NIGHT");
    }

    public Slot slot(LocalDate date, String shift) {
        return switch (shift) {
            case "MORNING" -> new Slot(date, shift, instant(date, morning), instant(date, evening));
            case "EVENING" -> new Slot(date, shift, instant(date, evening), instant(date, night));
            case "NIGHT" -> new Slot(date, shift, instant(date, night), instant(date.plusDays(1), morning));
            default -> throw new IllegalArgumentException("Unknown shift " + shift);
        };
    }

    public Slot next(Slot s) {
        return switch (s.shift()) {
            case "MORNING" -> slot(s.date(), "EVENING");
            case "EVENING" -> slot(s.date(), "NIGHT");
            default -> slot(s.date().plusDays(1), "MORNING");
        };
    }

    public Slot previous(Slot s) {
        return switch (s.shift()) {
            case "MORNING" -> slot(s.date().minusDays(1), "NIGHT");
            case "EVENING" -> slot(s.date(), "MORNING");
            default -> slot(s.date(), "EVENING");
        };
    }

    /** The start of the hospital day (the morning shift's start) that contains this moment. */
    public Instant dayStart(LocalDate date) {
        return instant(date, morning);
    }

    private static Instant instant(LocalDate d, LocalTime t) {
        return d.atTime(t).atZone(IndiaTime.ZONE).toInstant();
    }
}
