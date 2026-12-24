package com.medicore.hms;

import com.medicore.hms.medication.MedicationSchedule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Dose times that follow from an order's frequency, start and stop, and when a dose counts as due or overdue. */
class MedicationScheduleTests {

    private static Instant ist(String local) {
        return LocalDateTime.parse(local).atZone(ZoneId.of("Asia/Kolkata")).toInstant();
    }

    private static List<Instant> day(String frequency, String start, String stop, String date) {
        return MedicationSchedule.doses(frequency, ist(start), stop == null ? null : ist(stop), ist(date + "T00:00"),
                ist(date + "T00:00").plusSeconds(86400));
    }

    @Test
    void dosesFollowTheWardRoundTimes() {
        // Ordered at 10:00: the 08:00 dose that day has passed, so the first is at 20:00
        assertThat(day("BD", "2026-12-24T10:00", null, "2026-12-24")).containsExactly(ist("2026-12-24T20:00"));
        assertThat(day("BD", "2026-12-24T10:00", null, "2026-12-25")).containsExactly(ist("2026-12-25T08:00"), ist("2026-12-25T20:00"));
        // Stopped at 15:00: the 20:00 dose is not due
        assertThat(day("TDS", "2026-12-24T07:00", "2026-12-25T15:00", "2026-12-25")).containsExactly(ist("2026-12-25T08:00"), ist("2026-12-25T14:00"));
        assertThat(day("TDS", "2026-12-24T07:00", "2026-12-25T15:00", "2026-12-26")).isEmpty();
        // A dose exactly at the start time counts
        assertThat(day("Q6H", "2026-12-24T06:00", null, "2026-12-24")).containsExactly(ist("2026-12-24T06:00"), ist("2026-12-24T12:00"), ist("2026-12-24T18:00"));
        assertThat(day("HS", "2026-12-24T09:00", null, "2026-12-24")).containsExactly(ist("2026-12-24T22:00"));
        // STAT: once, at the order time; SOS: only when needed
        assertThat(day("STAT", "2026-12-24T10:17", null, "2026-12-24")).containsExactly(ist("2026-12-24T10:17"));
        assertThat(day("STAT", "2026-12-24T10:17", null, "2026-12-25")).isEmpty();
        assertThat(day("SOS", "2026-12-24T10:00", null, "2026-12-24")).isEmpty();
        // Not yet started
        assertThat(day("OD", "2026-12-26T09:00", null, "2026-12-25")).isEmpty();
    }

    @Test
    void dueFromAnHourBeforeOverdueAnHourAfter() {
        Instant dose = ist("2026-12-24T10:00");
        assertThat(MedicationSchedule.state(dose, ist("2026-12-24T08:59"))).isEqualTo("UPCOMING");
        assertThat(MedicationSchedule.state(dose, ist("2026-12-24T09:00"))).isEqualTo("DUE");
        assertThat(MedicationSchedule.state(dose, ist("2026-12-24T10:30"))).isEqualTo("DUE");
        assertThat(MedicationSchedule.state(dose, ist("2026-12-24T11:00"))).isEqualTo("DUE");
        assertThat(MedicationSchedule.state(dose, ist("2026-12-24T11:01"))).isEqualTo("OVERDUE");
    }
}
