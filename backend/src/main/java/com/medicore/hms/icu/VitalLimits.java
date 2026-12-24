package com.medicore.hms.icu;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * When an ICU chart value is out of range, by the patient's age. These are the hospital's alert limits for the
 * flowsheet (they highlight a cell for the doctor's attention), not treatment targets.
 */
public final class VitalLimits {

    private VitalLimits() {
    }

    private record Band(int hrLow, int hrHigh, int rrLow, int rrHigh, int sbpLow, int sbpHigh) {
    }

    private static Band band(int ageYears) {
        if (ageYears < 1) return new Band(100, 180, 25, 60, 65, 110);
        if (ageYears < 6) return new Band(80, 160, 20, 40, 75, 120);
        if (ageYears < 13) return new Band(70, 140, 15, 30, 85, 130);
        return new Band(50, 120, 10, 30, 90, 180);
    }

    /** Field name to "HIGH" or "LOW" for every value outside its limit. Missing values are never flagged. */
    public static Map<String, String> flags(int ageYears, Integer hr, Integer sbp, Integer dbp, Integer spo2, Integer rr,
                                            BigDecimal temp, Integer gcs, Integer pain, Integer fio2, BigDecimal peep) {
        Band b = band(ageYears);
        Map<String, String> out = new LinkedHashMap<>();
        range(out, "heartRate", hr, b.hrLow(), b.hrHigh());
        range(out, "bpSystolic", sbp, b.sbpLow(), b.sbpHigh());
        if (dbp != null && ageYears >= 13 && dbp > 110) out.put("bpDiastolic", "HIGH");
        Integer map = meanArterialPressure(sbp, dbp);
        if (map != null && ageYears >= 13 && map < 65) out.put("map", "LOW");
        if (spo2 != null && spo2 < 92) out.put("spo2", "LOW");
        range(out, "respRate", rr, b.rrLow(), b.rrHigh());
        if (temp != null && temp.compareTo(new BigDecimal("36.0")) < 0) out.put("temperatureC", "LOW");
        if (temp != null && temp.compareTo(new BigDecimal("38.3")) >= 0) out.put("temperatureC", "HIGH");
        if (gcs != null && gcs <= 8) out.put("gcs", "LOW");
        if (pain != null && pain >= 7) out.put("painScore", "HIGH");
        if (fio2 != null && fio2 >= 60) out.put("fio2", "HIGH");
        if (peep != null && peep.compareTo(BigDecimal.valueOf(12)) > 0) out.put("peep", "HIGH");
        return out;
    }

    /** MAP = (systolic + 2 x diastolic) / 3, rounded. */
    public static Integer meanArterialPressure(Integer sbp, Integer dbp) {
        if (sbp == null || dbp == null) return null;
        return Math.round((sbp + 2f * dbp) / 3f);
    }

    /** Less than 0.5 ml/kg/hour is oliguria; without a weight, 30 ml in an hour for an adult. */
    public static boolean lowUrine(int ageYears, int ml) {
        return ageYears >= 13 ? ml < 30 : ml < 10;
    }

    private static void range(Map<String, String> out, String field, Integer v, int low, int high) {
        if (v == null) return;
        if (v < low) out.put(field, "LOW");
        else if (v > high) out.put(field, "HIGH");
    }
}
