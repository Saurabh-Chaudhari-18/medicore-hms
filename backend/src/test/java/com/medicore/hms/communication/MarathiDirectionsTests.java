package com.medicore.hms.communication;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/** The doctor's shorthand on a prescription line, turned into plain Marathi for the patient. */
class MarathiDirectionsTests {

    private static String mr(String dose, String frequency) {
        return MarathiDirections.doseAndFrequency("Paracetamol 650 mg Tablet", dose, frequency);
    }

    @Test
    void dailyPatternsWithTablets() {
        assertThat(mr("1 tablet", "1-0-1")).isEqualTo("सकाळी १ गोळी, रात्री १ गोळी");
        assertThat(mr("1 tablet", "1-1-1")).isEqualTo("सकाळी १ गोळी, दुपारी १ गोळी, रात्री १ गोळी");
        assertThat(mr("1 tablet", "0-0-1")).isEqualTo("रात्री १ गोळी");
        assertThat(mr("1 tablet", "1-0-0")).isEqualTo("सकाळी १ गोळी");
        assertThat(mr("1 tablet", "0-1-0")).isEqualTo("दुपारी १ गोळी");
        assertThat(mr("1 tablet", "2-0-2")).isEqualTo("सकाळी २ गोळ्या, रात्री २ गोळ्या");
        assertThat(mr("1 tablet", "½-0-½")).isEqualTo("सकाळी अर्धी गोळी, रात्री अर्धी गोळी");
        assertThat(mr("1 tablet", "1 - 0 - 1")).isEqualTo("सकाळी १ गोळी, रात्री १ गोळी");
        assertThat(mr("1 tablet", "1-1-1-1")).isEqualTo("सकाळी १ गोळी, दुपारी १ गोळी, संध्याकाळी १ गोळी, रात्री १ गोळी");
        // No dose written: the unit comes from the medicine's form.
        assertThat(mr(null, "1-0-1")).isEqualTo("सकाळी १ गोळी, रात्री १ गोळी");
    }

    @Test
    void namedFrequencies() {
        assertThat(mr("1 tablet", "OD")).isEqualTo("दिवसातून एकदा १ गोळी");
        assertThat(mr("1 tablet", "BD")).isEqualTo("सकाळी १ गोळी, रात्री १ गोळी");
        assertThat(mr("1 tablet", "TDS")).isEqualTo("सकाळी १ गोळी, दुपारी १ गोळी, रात्री १ गोळी");
        assertThat(mr("1 tablet", "QID")).isEqualTo("सकाळी १ गोळी, दुपारी १ गोळी, संध्याकाळी १ गोळी, रात्री १ गोळी");
        assertThat(mr("1 tablet", "HS")).isEqualTo("रात्री झोपताना १ गोळी");
        assertThat(mr("1 tablet", "sos")).isEqualTo("गरज असेल तेव्हाच १ गोळी");
        assertThat(mr("1 tablet", "Once a week")).isEqualTo("आठवड्यातून एकदा १ गोळी");
        assertThat(mr(null, "BD")).isEqualTo("सकाळी १ गोळी, रात्री १ गोळी");
    }

    @Test
    void syrupsCreamsAndSachets() {
        String syrup = "Amoxicillin 250 mg/5 ml Syrup";
        assertThat(MarathiDirections.doseAndFrequency(syrup, "5 ml", "1-0-1")).isEqualTo("सकाळी ५ मिली, रात्री ५ मिली");
        assertThat(MarathiDirections.doseAndFrequency(syrup, "2.5 ml", "TDS")).isEqualTo("सकाळी २.५ मिली, दुपारी २.५ मिली, रात्री २.५ मिली");
        assertThat(MarathiDirections.doseAndFrequency("Clotrimazole 1% Cream", "Apply locally", "1-0-1")).isEqualTo("सकाळी व रात्री लावा");
        assertThat(MarathiDirections.doseAndFrequency("Diclofenac 1% Gel", "Apply locally", "BD")).isEqualTo("दिवसातून दोन वेळा लावा");
        assertThat(MarathiDirections.doseAndFrequency("ORS Powder", "1 sachet in 1 litre water", "SOS"))
                .isEqualTo("गरज असेल तेव्हाच १ पुडी (१ लिटर पाण्यात)");
        assertThat(MarathiDirections.doseAndFrequency(syrup, null, "1-0-1")).isEqualTo("सकाळी व रात्री");
    }

    @Test
    void foodTimingAndDuration() {
        assertThat(MarathiDirections.instructions("After food")).isEqualTo("जेवणानंतर");
        assertThat(MarathiDirections.instructions("before food")).isEqualTo("जेवणाआधी");
        assertThat(MarathiDirections.instructions("Before breakfast")).isEqualTo("सकाळी नाश्त्याआधी");
        assertThat(MarathiDirections.instructions("Empty stomach")).isEqualTo("उपाशीपोटी");
        assertThat(MarathiDirections.instructions("After food, at bedtime")).isEqualTo("जेवणानंतर, रात्री झोपताना");
        assertThat(MarathiDirections.instructions("If fever above 100 F")).isEqualTo("ताप १००°F पेक्षा जास्त असल्यास");
        assertThat(MarathiDirections.duration("5 days")).isEqualTo("५ दिवस");
        assertThat(MarathiDirections.duration("30 days")).isEqualTo("३० दिवस");
        assertThat(MarathiDirections.duration("1 week")).isEqualTo("१ आठवडा");
        assertThat(MarathiDirections.duration("2 weeks")).isEqualTo("२ आठवडे");
        assertThat(MarathiDirections.duration("1 month")).isEqualTo("१ महिना");
        assertThat(MarathiDirections.duration("3 months")).isEqualTo("३ महिने");
        assertThat(MarathiDirections.duration("x 5 d")).isEqualTo("५ दिवस");
        assertThat(MarathiDirections.duration("Continue")).isEqualTo("डॉक्टर सांगेपर्यंत रोज चालू ठेवा");
    }

    @Test
    void wholeLineAsOnThePrintout() {
        MarathiDirections.Line line = MarathiDirections.line("Paracetamol 650 mg Tablet", "1 tablet", "1-0-1", "5 days", "After food");
        assertThat(line.text()).isEqualTo("सकाळी १ गोळी, रात्री १ गोळी · जेवणानंतर · ५ दिवस");
        assertThat(line.complete()).isTrue();
        // A single time of day said twice is said once.
        assertThat(MarathiDirections.line("Cetirizine 10 mg Tablet", "1 tablet", "0-0-1", "5 days", "At bedtime").text())
                .isEqualTo("रात्री झोपताना १ गोळी · ५ दिवस");
        assertThat(MarathiDirections.line("Pantoprazole 40 mg Tablet", "1 tablet", "1-0-0", "7 days", "Before breakfast").text())
                .isEqualTo("सकाळी नाश्त्याआधी १ गोळी · ७ दिवस");
        assertThat(MarathiDirections.line("Iron Tablet", "1 tablet", "0-1-0", "30 days", "After lunch").text())
                .isEqualTo("दुपारच्या जेवणानंतर १ गोळी · ३० दिवस");
        // ... but not when the times differ.
        assertThat(MarathiDirections.line("X Tablet", "1 tablet", "1-0-1", "5 days", "At bedtime").text())
                .isEqualTo("सकाळी १ गोळी, रात्री १ गोळी · रात्री झोपताना · ५ दिवस");
    }

    @Test
    void anythingUnrecognisedStaysInEnglish() {
        MarathiDirections.Line line = MarathiDirections.line("Insulin glargine", "10 units", "Before dinner on Mondays", "Till sugar is normal", "Keep in fridge");
        assertThat(line.complete()).isFalse();
        assertThat(line.text()).contains("Before dinner on Mondays").contains("Keep in fridge").contains("Till sugar is normal");
        assertThat(MarathiDirections.doseAndFrequency("X Tablet", "1 tablet", "every 6 hours")).isNull();
        assertThat(MarathiDirections.instructions("Avoid sunlight")).isNull();
        assertThat(MarathiDirections.duration("until the wound heals")).isNull();
    }

    @Test
    void datesTimesAndMoney() {
        assertThat(MarathiDirections.date(LocalDate.of(2026, 12, 25), "mr")).isEqualTo("२५-१२-२०२६ (शुक्रवार)");
        assertThat(MarathiDirections.date(LocalDate.of(2026, 12, 25), "en")).isEqualTo("25-12-2026 (Friday)");
        assertThat(MarathiDirections.time(LocalTime.of(18, 15), "mr")).isEqualTo("संध्याकाळी ६:१५");
        assertThat(MarathiDirections.time(LocalTime.of(10, 30), "en")).isEqualTo("10:30 am");
        assertThat(WhatsAppService.rupees(new BigDecimal("125000.00"))).isEqualTo("₹1,25,000");
        assertThat(WhatsAppService.rupees(new BigDecimal("1250.50"))).isEqualTo("₹1,250.50");
        assertThat(WhatsAppService.rupees(new BigDecimal("12345678"))).isEqualTo("₹1,23,45,678");
        assertThat(WhatsAppService.rupees(new BigDecimal("300"))).isEqualTo("₹300");
    }

    @Test
    void templatesFillPlaceholdersAndRejectUnknownOnes() {
        assertThat(MessageTemplateService.render("Namaste {patient}, token {token}.", java.util.Map.of("patient", "Ramesh", "token", "7")))
                .isEqualTo("Namaste Ramesh, token 7.");
        assertThat(MessageTemplateService.unknownPlaceholders(MessageType.APPOINTMENT_CONFIRMATION, "Hi {patient}, {diagnosis}"))
                .containsExactly("diagnosis");
        for (MessageType t : MessageType.values()) {
            assertThat(MessageTemplateService.unknownPlaceholders(t, t.defaultBody("mr"))).as(t + " mr").isEmpty();
            assertThat(MessageTemplateService.unknownPlaceholders(t, t.defaultBody("en"))).as(t + " en").isEmpty();
        }
        assertThat(WhatsAppService.link("9800000001", "नमस्कार Ramesh & co"))
                .startsWith("https://wa.me/919800000001?text=")
                .doesNotContain(" ").doesNotContain("+").contains("%20%26%20");
    }
}
