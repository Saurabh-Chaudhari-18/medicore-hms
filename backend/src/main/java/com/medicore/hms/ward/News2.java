package com.medicore.hms.ward;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * National Early Warning Score 2 (Royal College of Physicians, 2017), with its standard bands. No database.
 *
 * <p>A full score needs all seven parameters: respiration rate, SpO2, air or oxygen, systolic BP, pulse, consciousness
 * and temperature. With some missing, the score of what is there is a lower bound: its risk is shown only when it is
 * already low-medium or above (it can only go up), never as "low".
 */
public final class News2 {

    private News2() {
    }

    public enum Risk { LOW, LOW_MEDIUM, MEDIUM, HIGH }

    public record Input(Integer respRate, Integer spo2, Boolean onOxygen, Integer bpSystolic, Integer pulse,
                        String consciousness, BigDecimal temperatureC, int spo2Scale) {
    }

    /** parts: parameter name to its score, for the parameters given. missing: the NEWS2 parameters not given. */
    public record Result(int score, boolean complete, Risk risk, boolean anySingleThree, Map<String, Integer> parts,
                         List<String> missing) {
    }

    private static final BigDecimal T35 = new BigDecimal("35.0");
    private static final BigDecimal T36 = new BigDecimal("36.0");
    private static final BigDecimal T38 = new BigDecimal("38.0");
    private static final BigDecimal T39 = new BigDecimal("39.0");

    public static Result score(Input in) {
        Map<String, Integer> parts = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        put(parts, missing, "respRate", in.respRate() == null ? null : respRate(in.respRate()));
        put(parts, missing, "spo2", in.spo2() == null || (in.spo2Scale() == 2 && in.onOxygen() == null) ? null
                : in.spo2Scale() == 2 ? spo2Scale2(in.spo2(), in.onOxygen()) : spo2Scale1(in.spo2()));
        put(parts, missing, "oxygen", in.onOxygen() == null ? null : in.onOxygen() ? 2 : 0);
        put(parts, missing, "bpSystolic", in.bpSystolic() == null ? null : systolic(in.bpSystolic()));
        put(parts, missing, "pulse", in.pulse() == null ? null : pulse(in.pulse()));
        put(parts, missing, "consciousness", in.consciousness() == null ? null : "ALERT".equals(in.consciousness()) ? 0 : 3);
        put(parts, missing, "temperatureC", in.temperatureC() == null ? null : temperature(in.temperatureC()));
        int total = parts.values().stream().mapToInt(Integer::intValue).sum();
        boolean three = parts.values().stream().anyMatch(v -> v == 3);
        boolean complete = missing.isEmpty();
        Risk risk = risk(total, three);
        if (!complete && risk == Risk.LOW) risk = null;
        return new Result(total, complete, risk, three, parts, missing);
    }

    /** 0-4 low (low-medium if any single parameter scores 3), 5-6 medium, 7 or more high. */
    public static Risk risk(int total, boolean anySingleThree) {
        if (total >= 7) return Risk.HIGH;
        if (total >= 5) return Risk.MEDIUM;
        return anySingleThree ? Risk.LOW_MEDIUM : Risk.LOW;
    }

    /**
     * Minimum time to the next full set of observations, by the RCP's monitoring frequency: 12-hourly for 0,
     * 4-hourly for 1-4, hourly for low-medium and medium; high needs continuous monitoring, so 30 minutes here.
     */
    public static long nextDueMinutes(int score, Risk risk) {
        if (risk == Risk.HIGH) return 30;
        if (risk == Risk.MEDIUM || risk == Risk.LOW_MEDIUM) return 60;
        return score == 0 ? 12 * 60 : 4 * 60;
    }

    static int respRate(int rr) {
        if (rr <= 8) return 3;
        if (rr <= 11) return 1;
        if (rr <= 20) return 0;
        if (rr <= 24) return 2;
        return 3;
    }

    static int spo2Scale1(int s) {
        if (s <= 91) return 3;
        if (s <= 93) return 2;
        if (s <= 95) return 1;
        return 0;
    }

    /** Scale 2: 88-92% scores 0, and so does 93% or more on air; on oxygen, higher saturations score again. */
    static int spo2Scale2(int s, boolean onOxygen) {
        if (s <= 83) return 3;
        if (s <= 85) return 2;
        if (s <= 87) return 1;
        if (s <= 92 || !onOxygen) return 0;
        if (s <= 94) return 1;
        if (s <= 96) return 2;
        return 3;
    }

    static int systolic(int sbp) {
        if (sbp <= 90) return 3;
        if (sbp <= 100) return 2;
        if (sbp <= 110) return 1;
        if (sbp <= 219) return 0;
        return 3;
    }

    static int pulse(int hr) {
        if (hr <= 40) return 3;
        if (hr <= 50) return 1;
        if (hr <= 90) return 0;
        if (hr <= 110) return 1;
        if (hr <= 130) return 2;
        return 3;
    }

    /** Bands on one decimal: 35.0 or less 3; 35.1-36.0 1; 36.1-38.0 0; 38.1-39.0 1; 39.1 or more 2. */
    static int temperature(BigDecimal t) {
        if (t.compareTo(T35) <= 0) return 3;
        if (t.compareTo(T36) <= 0) return 1;
        if (t.compareTo(T38) <= 0) return 0;
        if (t.compareTo(T39) <= 0) return 1;
        return 2;
    }

    private static void put(Map<String, Integer> parts, List<String> missing, String name, Integer value) {
        if (value == null) missing.add(name);
        else parts.put(name, value);
    }
}
