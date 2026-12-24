package com.medicore.hms.maternity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Dates and danger signs in pregnancy, kept apart from the database so the arithmetic can be tested on its own. */
public final class PregnancyMaths {

    /** A full-term pregnancy: 40 weeks from the first day of the last period. */
    public static final int TERM_DAYS = 280;

    private PregnancyMaths() {
    }

    /** Naegele's rule: first day of the last menstrual period, plus one year, minus three months, plus seven days. */
    public static LocalDate eddByNaegele(LocalDate lmp) {
        return lmp.plusYears(1).minusMonths(3).plusDays(7);
    }

    /** The EDD the team works to: the ultrasound-corrected one when there is one, otherwise Naegele's. */
    public static LocalDate workingEdd(LocalDate lmp, LocalDate eddByUsg) {
        return eddByUsg != null ? eddByUsg : eddByNaegele(lmp);
    }

    /**
     * Gestational age in days on a date. From the LMP when the pregnancy is dated by the LMP alone; when an ultrasound
     * has corrected the EDD, counted back from that EDD (40 weeks minus the days still to go).
     */
    public static int gestationalAgeDays(LocalDate lmp, LocalDate eddByUsg, LocalDate on) {
        if (eddByUsg != null) {
            return TERM_DAYS - (int) ChronoUnit.DAYS.between(on, eddByUsg);
        }
        return (int) ChronoUnit.DAYS.between(lmp, on);
    }

    /** "32 weeks 4 days", the way it is written on the antenatal card. */
    public static String gaLabel(int days) {
        if (days < 0) return "before the LMP";
        int w = days / 7;
        int d = days % 7;
        return w + (w == 1 ? " week" : " weeks") + (d == 0 ? "" : " " + d + (d == 1 ? " day" : " days"));
    }

    public record Flag(String code, String label, boolean severe) {
    }

    /** Danger signs in one antenatal visit. */
    public static List<Flag> visitFlags(Integer bpSys, Integer bpDia, BigDecimal hb, Integer fhr, Integer fundalCm,
                                        String urineAlbumin, String urineSugar, int gaDays) {
        List<Flag> out = new ArrayList<>();
        boolean highBp = (bpSys != null && bpSys >= 140) || (bpDia != null && bpDia >= 90);
        boolean severeBp = (bpSys != null && bpSys >= 160) || (bpDia != null && bpDia >= 110);
        boolean protein = graded(urineAlbumin);
        if (severeBp) out.add(new Flag("BP_SEVERE", "Severe high BP (160/110 or more)", true));
        else if (highBp) out.add(new Flag("BP_HIGH", "High BP (140/90 or more)", false));
        if (highBp && protein && gaDays >= 140) out.add(new Flag("PRE_ECLAMPSIA", "High BP with protein in urine: pre-eclampsia?", true));
        else if (protein) out.add(new Flag("PROTEINURIA", "Protein in urine", false));
        if (hb != null && hb.compareTo(BigDecimal.valueOf(7)) < 0) out.add(new Flag("ANAEMIA_SEVERE", "Severe anaemia (Hb below 7)", true));
        else if (hb != null && hb.compareTo(BigDecimal.TEN) < 0) out.add(new Flag("ANAEMIA", "Anaemia (Hb below 10)", false));
        if (fhr != null && (fhr < 110 || fhr > 160)) out.add(new Flag("FHR", "Foetal heart rate outside 110–160", true));
        if (graded(urineSugar)) out.add(new Flag("GLYCOSURIA", "Sugar in urine", false));
        if (fundalCm != null && gaDays >= 20 * 7 && Math.abs(fundalCm - gaDays / 7) > 3) {
            out.add(new Flag("FUNDAL_HEIGHT", fundalCm < gaDays / 7 ? "Fundal height small for dates" : "Fundal height large for dates", false));
        }
        if (gaDays >= 41 * 7) out.add(new Flag("POST_DATES", "Past 41 weeks", true));
        return out;
    }

    private static boolean graded(String urine) {
        return urine != null && urine.endsWith("+");
    }

    /** Reasons the pregnancy as a whole is high risk, from the booking details. */
    public static List<String> bookingRisks(int motherAge, int gravida, String riskFactors) {
        List<String> out = new ArrayList<>();
        if (motherAge > 0 && motherAge < 18) out.add("Mother under 18");
        if (motherAge > 35) out.add("Mother over 35");
        if (gravida >= 5) out.add("Fifth or later pregnancy");
        if (riskFactors != null && !riskFactors.isBlank()) out.add(riskFactors.trim());
        return out;
    }

    /** Postpartum haemorrhage: 500 ml or more after a vaginal birth, 1000 ml or more at a caesarean. */
    public static boolean postpartumHaemorrhage(String mode, Integer bloodLossMl) {
        if (bloodLossMl == null) return false;
        return bloodLossMl >= ("LSCS".equals(mode) ? 1000 : 500);
    }
}
