package com.medicore.hms;

import com.medicore.hms.maternity.PregnancyMaths;
import com.medicore.hms.maternity.PregnancyMaths.Flag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** EDD, gestational age and antenatal danger signs: plain arithmetic, no database. */
class PregnancyMathsTests {

    private static List<String> codes(List<Flag> flags) {
        return flags.stream().map(Flag::code).toList();
    }

    @Test
    void eddFollowsNaegelesRule() {
        assertThat(PregnancyMaths.eddByNaegele(LocalDate.of(2026, 1, 1))).isEqualTo(LocalDate.of(2026, 10, 8));
        // Plus nine months and seven days, the way it is done on the antenatal card (February makes it 283 days here)
        assertThat(PregnancyMaths.eddByNaegele(LocalDate.of(2026, 5, 28))).isEqualTo(LocalDate.of(2027, 3, 7));
        assertThat(PregnancyMaths.eddByNaegele(LocalDate.of(2026, 11, 30))).isEqualTo(LocalDate.of(2027, 9, 6));
        // Into a leap year: 31 May + 9 months is 29 February
        assertThat(PregnancyMaths.eddByNaegele(LocalDate.of(2027, 5, 31))).isEqualTo(LocalDate.of(2028, 3, 7));
    }

    @Test
    void theScanCorrectedEddWinsWhenThereIsOne() {
        LocalDate lmp = LocalDate.of(2026, 1, 1);
        assertThat(PregnancyMaths.workingEdd(lmp, null)).isEqualTo(LocalDate.of(2026, 10, 8));
        assertThat(PregnancyMaths.workingEdd(lmp, LocalDate.of(2026, 10, 15))).isEqualTo(LocalDate.of(2026, 10, 15));
    }

    @Test
    void gestationalAgeFromTheLmpOrBackFromTheScanEdd() {
        LocalDate lmp = LocalDate.of(2026, 1, 1);
        assertThat(PregnancyMaths.gestationalAgeDays(lmp, null, LocalDate.of(2026, 8, 13))).isEqualTo(224);
        assertThat(PregnancyMaths.gaLabel(224)).isEqualTo("32 weeks");
        assertThat(PregnancyMaths.gestationalAgeDays(lmp, null, LocalDate.of(2026, 1, 11))).isEqualTo(10);
        assertThat(PregnancyMaths.gaLabel(10)).isEqualTo("1 week 3 days");
        assertThat(PregnancyMaths.gaLabel(57)).isEqualTo("8 weeks 1 day");
        // Scan EDD 15 Oct: on 13 Aug there are 63 days to go, so 280 - 63 = 217 days = 31 weeks
        assertThat(PregnancyMaths.gestationalAgeDays(lmp, LocalDate.of(2026, 10, 15), LocalDate.of(2026, 8, 13))).isEqualTo(217);
        // On the EDD itself the pregnancy is exactly 40 weeks
        assertThat(PregnancyMaths.gestationalAgeDays(lmp, LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 15))).isEqualTo(280);
    }

    @Test
    void highRiskFlagsAtTheThresholds() {
        int ga = 32 * 7;
        assertThat(codes(PregnancyMaths.visitFlags(140, 85, null, null, null, null, null, ga))).containsExactly("BP_HIGH");
        assertThat(codes(PregnancyMaths.visitFlags(130, 90, null, null, null, null, null, ga))).containsExactly("BP_HIGH");
        assertThat(PregnancyMaths.visitFlags(139, 89, null, null, null, null, null, ga)).isEmpty();
        assertThat(codes(PregnancyMaths.visitFlags(162, 100, null, null, null, null, null, ga))).containsExactly("BP_SEVERE");
        assertThat(codes(PregnancyMaths.visitFlags(null, null, new BigDecimal("9.9"), null, null, null, null, ga))).containsExactly("ANAEMIA");
        assertThat(PregnancyMaths.visitFlags(null, null, new BigDecimal("10.0"), null, null, null, null, ga)).isEmpty();
        assertThat(codes(PregnancyMaths.visitFlags(null, null, new BigDecimal("6.8"), null, null, null, null, ga))).containsExactly("ANAEMIA_SEVERE");
        assertThat(codes(PregnancyMaths.visitFlags(null, null, null, 100, null, null, null, ga))).containsExactly("FHR");
        assertThat(PregnancyMaths.visitFlags(null, null, null, 140, null, null, null, ga)).isEmpty();
        assertThat(codes(PregnancyMaths.visitFlags(146, 94, null, null, null, "2+", null, ga))).containsExactly("BP_HIGH", "PRE_ECLAMPSIA");
        assertThat(PregnancyMaths.visitFlags(120, 80, null, null, null, "TRACE", "NIL", ga)).isEmpty();
        // Fundal height in cm should be close to the weeks after 20 weeks
        assertThat(codes(PregnancyMaths.visitFlags(null, null, null, null, 28, null, null, ga))).containsExactly("FUNDAL_HEIGHT");
        assertThat(PregnancyMaths.visitFlags(null, null, null, null, 31, null, null, ga)).isEmpty();
        assertThat(PregnancyMaths.visitFlags(null, null, null, null, 10, null, null, 16 * 7)).isEmpty();
        assertThat(codes(PregnancyMaths.visitFlags(null, null, null, null, null, null, null, 41 * 7))).containsExactly("POST_DATES");
    }

    @Test
    void bookingRisksAndPostpartumHaemorrhage() {
        assertThat(PregnancyMaths.bookingRisks(17, 1, null)).containsExactly("Mother under 18");
        assertThat(PregnancyMaths.bookingRisks(36, 5, "Previous LSCS")).containsExactly("Mother over 35", "Fifth or later pregnancy", "Previous LSCS");
        assertThat(PregnancyMaths.bookingRisks(25, 2, " ")).isEmpty();
        assertThat(PregnancyMaths.postpartumHaemorrhage("NORMAL", 500)).isTrue();
        assertThat(PregnancyMaths.postpartumHaemorrhage("NORMAL", 450)).isFalse();
        assertThat(PregnancyMaths.postpartumHaemorrhage("LSCS", 800)).isFalse();
        assertThat(PregnancyMaths.postpartumHaemorrhage("LSCS", 1000)).isTrue();
    }
}
