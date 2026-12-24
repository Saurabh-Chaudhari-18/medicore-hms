package com.medicore.hms;

import com.medicore.hms.icu.FluidBalance;
import com.medicore.hms.icu.FluidBalance.Entry;
import com.medicore.hms.icu.IcuService;
import com.medicore.hms.icu.VitalLimits;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Fluid balance arithmetic, the 08:00 chart day, and the out-of-range limits. No database. */
class IcuMathsTests {

    private static final Instant START = IcuService.dayStart(LocalDate.of(2026, 12, 24));

    private static Entry at(int minutes, String dir, int ml) {
        return new Entry(START.plus(Duration.ofMinutes(minutes)), dir, ml, false);
    }

    @Test
    void runningBalanceHourByHour() {
        FluidBalance.Result r = FluidBalance.compute(START, List.of(
                at(10, "IN", 100), at(50, "OUT", 60), at(59, "IN", 50),   // 08:00 hour: +90
                at(70, "OUT", 200),                                      // 09:00 hour: -200
                at(23 * 60 + 59, "IN", 500),                             // 07:00 next morning: +500
                new Entry(START.plus(Duration.ofMinutes(30)), "IN", 1000, true),      // struck out: ignored
                new Entry(START.minus(Duration.ofMinutes(1)), "IN", 700, false),      // the day before: ignored
                new Entry(START.plus(Duration.ofHours(24)), "OUT", 400, false)));     // 08:00 next day: next chart
        assertThat(r.in()[0]).isEqualTo(150);
        assertThat(r.out()[0]).isEqualTo(60);
        assertThat(r.running()[0]).isEqualTo(90);
        assertThat(r.running()[1]).isEqualTo(-110);
        assertThat(r.running()[22]).isEqualTo(-110);
        assertThat(r.running()[23]).isEqualTo(390);
        assertThat(r.totalIn()).isEqualTo(650);
        assertThat(r.totalOut()).isEqualTo(260);
        assertThat(r.balance()).isEqualTo(390);
    }

    @Test
    void theChartDayRunsFromEightToEight() {
        // 07:59 IST on 25 Dec belongs to the chart day of 24 Dec; 08:00 starts a new one
        assertThat(IcuService.chartDateOf(Instant.parse("2026-12-25T02:29:00Z"))).isEqualTo(LocalDate.of(2026, 12, 24));
        assertThat(IcuService.chartDateOf(Instant.parse("2026-12-25T02:30:00Z"))).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(IcuService.dayStart(LocalDate.of(2026, 12, 25))).isEqualTo(Instant.parse("2026-12-25T02:30:00Z"));
        // Hours are India clock hours: 10:47 IST charts under 10:00 IST, which is 04:30 UTC
        assertThat(IcuService.hourOf(Instant.parse("2026-12-25T05:17:00Z"))).isEqualTo(Instant.parse("2026-12-25T04:30:00Z"));
    }

    @Test
    void outOfRangeByAge() {
        assertThat(VitalLimits.flags(45, 130, 85, 50, 90, 32, new BigDecimal("38.5"), 8, 8, 60, new BigDecimal("14")))
                .containsEntry("heartRate", "HIGH").containsEntry("bpSystolic", "LOW").containsEntry("map", "LOW")
                .containsEntry("spo2", "LOW").containsEntry("respRate", "HIGH").containsEntry("temperatureC", "HIGH")
                .containsEntry("gcs", "LOW").containsEntry("painScore", "HIGH").containsEntry("fio2", "HIGH")
                .containsEntry("peep", "HIGH");
        assertThat(VitalLimits.flags(45, 80, 120, 80, 97, 16, new BigDecimal("37.0"), 15, 2, 40, new BigDecimal("5"))).isEmpty();
        // A rate of 140 is high for an adult but normal for a toddler
        assertThat(VitalLimits.flags(3, 140, 95, 60, 96, 30, null, null, null, null, null)).isEmpty();
        assertThat(VitalLimits.flags(3, 170, null, null, null, 45, null, null, null, null, null))
                .containsEntry("heartRate", "HIGH").containsEntry("respRate", "HIGH");
        assertThat(VitalLimits.meanArterialPressure(120, 80)).isEqualTo(93);
        assertThat(VitalLimits.lowUrine(40, 25)).isTrue();
        assertThat(VitalLimits.lowUrine(40, 30)).isFalse();
    }
}
