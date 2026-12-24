package com.medicore.hms.icu;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Intake and output added up by the hour over a 24-hour chart day, with the running balance. No database. */
public final class FluidBalance {

    private FluidBalance() {
    }

    public record Entry(Instant at, String direction, int volumeMl, boolean voided) {
    }

    /** in[h], out[h] and running[h] (balance from the start of the day to the end of hour h) for the 24 hours. */
    public record Result(int[] in, int[] out, int[] running, int totalIn, int totalOut, int balance) {
    }

    public static Result compute(Instant dayStart, List<Entry> entries) {
        int[] in = new int[24];
        int[] out = new int[24];
        Instant dayEnd = dayStart.plus(Duration.ofHours(24));
        for (Entry e : entries) {
            if (e.voided() || e.at().isBefore(dayStart) || !e.at().isBefore(dayEnd)) continue;
            int hour = (int) Duration.between(dayStart, e.at()).toHours();
            if ("IN".equals(e.direction())) in[hour] += e.volumeMl();
            else out[hour] += e.volumeMl();
        }
        int[] running = new int[24];
        int sum = 0, totalIn = 0, totalOut = 0;
        for (int h = 0; h < 24; h++) {
            totalIn += in[h];
            totalOut += out[h];
            sum += in[h] - out[h];
            running[h] = sum;
        }
        return new Result(in, out, running, totalIn, totalOut, totalIn - totalOut);
    }
}
