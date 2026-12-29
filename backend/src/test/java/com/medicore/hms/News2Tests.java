package com.medicore.hms;

import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.ward.News2;
import com.medicore.hms.ward.News2.Input;
import com.medicore.hms.ward.News2.Risk;
import com.medicore.hms.ward.Shifts;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** NEWS2 on known examples and at every band edge, and the hospital's shift arithmetic. No database. */
class News2Tests {

    private static News2.Result score(Integer rr, Integer spo2, Boolean o2, Integer sbp, Integer hr, String avpu, String temp, int scale) {
        return News2.score(new Input(rr, spo2, o2, sbp, hr, avpu, temp == null ? null : new BigDecimal(temp), scale));
    }

    private static int only(String part, Integer rr, Integer spo2, Boolean o2, Integer sbp, Integer hr, String avpu, String temp, int scale) {
        return score(rr, spo2, o2, sbp, hr, avpu, temp, scale).parts().get(part);
    }

    @Test
    void knownExamples() {
        News2.Result normal = score(16, 98, false, 125, 75, "ALERT", "37.0", 1);
        assertThat(normal.score()).isZero();
        assertThat(normal.complete()).isTrue();
        assertThat(normal.risk()).isEqualTo(Risk.LOW);

        News2.Result lowish = score(22, 98, false, 125, 95, "ALERT", "37.0", 1);   // 2 + 1
        assertThat(lowish.score()).isEqualTo(3);
        assertThat(lowish.risk()).isEqualTo(Risk.LOW);

        // A single parameter scoring 3 makes it low-medium even though the total is 3
        News2.Result single = score(16, 91, false, 125, 75, "ALERT", "37.0", 1);
        assertThat(single.score()).isEqualTo(3);
        assertThat(single.anySingleThree()).isTrue();
        assertThat(single.risk()).isEqualTo(Risk.LOW_MEDIUM);
        assertThat(score(16, 98, false, 125, 75, "CONFUSION", "37.0", 1).risk()).isEqualTo(Risk.LOW_MEDIUM);

        // 5-6 medium, even with a single 3 in it
        assertThat(score(22, 95, false, 105, 95, "ALERT", "37.0", 1).score()).isEqualTo(5);
        assertThat(score(22, 95, false, 105, 95, "ALERT", "37.0", 1).risk()).isEqualTo(Risk.MEDIUM);
        assertThat(score(16, 91, false, 105, 95, "ALERT", "37.0", 1).risk()).isEqualTo(Risk.MEDIUM);   // 3 + 1 + 1

        // 7 or more high
        News2.Result high = score(26, 93, true, 95, 115, "CONFUSION", "39.2", 1);
        assertThat(high.score()).isEqualTo(3 + 2 + 2 + 2 + 2 + 3 + 2);
        assertThat(high.risk()).isEqualTo(Risk.HIGH);
        assertThat(score(23, 94, true, 112, 104, "ALERT", "38.3", 1).score()).isEqualTo(7);   // 2 + 1 + 2 + 0 + 1 + 0 + 1
    }

    @Test
    void bandEdges() {
        String[][] temps = {{"35.0", "3"}, {"35.1", "1"}, {"36.0", "1"}, {"36.1", "0"}, {"38.0", "0"}, {"38.1", "1"}, {"39.0", "1"}, {"39.1", "2"}};
        for (String[] t : temps) assertThat(only("temperatureC", null, null, null, null, null, null, t[0], 1)).as(t[0]).isEqualTo(Integer.parseInt(t[1]));
        int[][] pulse = {{40, 3}, {41, 1}, {50, 1}, {51, 0}, {90, 0}, {91, 1}, {110, 1}, {111, 2}, {130, 2}, {131, 3}};
        for (int[] p : pulse) assertThat(only("pulse", null, null, null, null, p[0], null, null, 1)).as("pulse " + p[0]).isEqualTo(p[1]);
        int[][] sbp = {{90, 3}, {91, 2}, {100, 2}, {101, 1}, {110, 1}, {111, 0}, {219, 0}, {220, 3}};
        for (int[] s : sbp) assertThat(only("bpSystolic", null, null, null, s[0], null, null, null, 1)).as("sbp " + s[0]).isEqualTo(s[1]);
        int[][] rr = {{8, 3}, {9, 1}, {11, 1}, {12, 0}, {20, 0}, {21, 2}, {24, 2}, {25, 3}};
        for (int[] x : rr) assertThat(only("respRate", x[0], null, null, null, null, null, null, 1)).as("rr " + x[0]).isEqualTo(x[1]);
        int[][] s1 = {{91, 3}, {92, 2}, {93, 2}, {94, 1}, {95, 1}, {96, 0}, {100, 0}};
        for (int[] x : s1) assertThat(only("spo2", null, x[0], false, null, null, null, null, 1)).as("spo2 " + x[0]).isEqualTo(x[1]);
        assertThat(only("oxygen", null, 98, true, null, null, null, null, 1)).isEqualTo(2);
        assertThat(only("oxygen", null, 98, false, null, null, null, null, 1)).isZero();
        for (String avpu : new String[]{"CONFUSION", "VOICE", "PAIN", "UNRESPONSIVE"}) {
            assertThat(only("consciousness", null, null, null, null, null, avpu, null, 1)).as(avpu).isEqualTo(3);
        }
    }

    @Test
    void spo2Scale2ForHypercapnicFailure() {
        // 88-92% scores 0 on scale 2 (it would score 2 or 3 on scale 1)
        assertThat(only("spo2", null, 90, true, null, null, null, null, 2)).isZero();
        assertThat(only("spo2", null, 90, true, null, null, null, null, 1)).isEqualTo(3);
        assertThat(only("spo2", null, 88, false, null, null, null, null, 2)).isZero();
        assertThat(only("spo2", null, 87, true, null, null, null, null, 2)).isEqualTo(1);
        assertThat(only("spo2", null, 86, true, null, null, null, null, 2)).isEqualTo(1);
        assertThat(only("spo2", null, 85, true, null, null, null, null, 2)).isEqualTo(2);
        assertThat(only("spo2", null, 84, true, null, null, null, null, 2)).isEqualTo(2);
        assertThat(only("spo2", null, 83, true, null, null, null, null, 2)).isEqualTo(3);
        // On oxygen, saturations above the target score again; on air they do not
        assertThat(only("spo2", null, 93, true, null, null, null, null, 2)).isEqualTo(1);
        assertThat(only("spo2", null, 94, true, null, null, null, null, 2)).isEqualTo(1);
        assertThat(only("spo2", null, 95, true, null, null, null, null, 2)).isEqualTo(2);
        assertThat(only("spo2", null, 96, true, null, null, null, null, 2)).isEqualTo(2);
        assertThat(only("spo2", null, 97, true, null, null, null, null, 2)).isEqualTo(3);
        assertThat(only("spo2", null, 97, false, null, null, null, null, 2)).isZero();
        assertThat(only("spo2", null, 93, false, null, null, null, null, 2)).isZero();
    }

    @Test
    void incompleteSetsNeverShowLow() {
        News2.Result part = score(null, null, null, null, 80, null, "37.0", 1);
        assertThat(part.complete()).isFalse();
        assertThat(part.risk()).isNull();
        assertThat(part.missing()).containsExactly("respRate", "spo2", "oxygen", "bpSystolic", "consciousness");
        // What is there already scores 3 in one parameter: low-medium at least
        assertThat(score(null, 91, false, null, null, null, null, 1).risk()).isEqualTo(Risk.LOW_MEDIUM);
        assertThat(score(26, null, null, 85, 135, null, null, 1).risk()).isEqualTo(Risk.HIGH);
    }

    @Test
    void monitoringFrequency() {
        assertThat(News2.nextDueMinutes(0, Risk.LOW)).isEqualTo(12 * 60);
        assertThat(News2.nextDueMinutes(3, Risk.LOW)).isEqualTo(4 * 60);
        assertThat(News2.nextDueMinutes(3, Risk.LOW_MEDIUM)).isEqualTo(60);
        assertThat(News2.nextDueMinutes(5, Risk.MEDIUM)).isEqualTo(60);
        assertThat(News2.nextDueMinutes(9, Risk.HIGH)).isEqualTo(30);
    }

    private static java.time.Instant ist(int y, int m, int d, int h, int min) {
        return LocalDateTime.of(y, m, d, h, min).atZone(IndiaTime.ZONE).toInstant();
    }

    @Test
    void shiftsAsTheHospitalRunsThem() {
        Shifts s = Shifts.DEFAULT;
        LocalDate day = LocalDate.of(2026, 12, 28);
        assertThat(s.at(ist(2026, 12, 28, 8, 0)).shift()).isEqualTo("MORNING");
        assertThat(s.at(ist(2026, 12, 28, 13, 59)).shift()).isEqualTo("MORNING");
        assertThat(s.at(ist(2026, 12, 28, 14, 0)).shift()).isEqualTo("EVENING");
        assertThat(s.at(ist(2026, 12, 28, 20, 0)).shift()).isEqualTo("NIGHT");
        // 3 am belongs to the night shift that started the evening before
        Shifts.Slot night = s.at(ist(2026, 12, 29, 3, 0));
        assertThat(night.shift()).isEqualTo("NIGHT");
        assertThat(night.date()).isEqualTo(day);
        assertThat(night.end()).isEqualTo(ist(2026, 12, 29, 8, 0));
        assertThat(s.next(night)).isEqualTo(s.slot(day.plusDays(1), "MORNING"));
        assertThat(s.previous(s.slot(day, "MORNING"))).isEqualTo(s.slot(day.minusDays(1), "NIGHT"));
        // Another hospital's times
        Shifts other = new Shifts(LocalTime.of(7, 0), LocalTime.of(13, 0), LocalTime.of(19, 0));
        assertThat(other.at(ist(2026, 12, 28, 7, 30)).shift()).isEqualTo("MORNING");
        assertThat(other.at(ist(2026, 12, 28, 6, 30)).date()).isEqualTo(day.minusDays(1));
        assertThatThrownBy(() -> new Shifts(LocalTime.of(14, 0), LocalTime.of(8, 0), LocalTime.of(20, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
