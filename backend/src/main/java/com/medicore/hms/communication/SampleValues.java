package com.medicore.hms.communication;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;

/** Made-up values for previewing a message's wording in the settings screen. No real patient is used. */
final class SampleValues {

    private SampleValues() {
    }

    static Map<String, String> of(MessageType type, String lang) {
        boolean mr = "mr".equals(lang);
        LocalDate day = LocalDate.of(2026, 12, 28);
        Map<String, String> v = new HashMap<>();
        v.put("patient", mr ? "सुनीता पवार" : "Sunita Pawar");
        v.put("doctor", "Dr. Sharad Patil");
        v.put("department", mr ? "जनरल मेडिसिन" : "General Medicine");
        v.put("date", MarathiDirections.date(day, lang));
        v.put("time", MarathiDirections.time(LocalTime.of(10, 30), lang));
        v.put("token", mr ? "१२" : "12");
        v.put("medicines", WhatsAppService.medicines(java.util.List.of(
                Map.of("medicine_name", "Paracetamol 650 mg Tablet", "dose", "1 tablet", "frequency", "1-0-1",
                        "duration", "3 days", "instructions", "After food"),
                Map.of("medicine_name", "Pantoprazole 40 mg Tablet", "dose", "1 tablet", "frequency", "OD",
                        "duration", "7 days", "instructions", "Before breakfast")), lang));
        v.put("follow_up", MarathiDirections.date(day.plusDays(7), lang));
        v.put("report_no", "LAB/2026-27/000123");
        v.put("amount", "₹500");
        v.put("receipt_no", "RCP/2026-27/000456");
        v.put("bill_no", "INV/2026-27/000456");
        v.put("total", "₹800");
        v.put("paid", "₹5,000");
        v.put("balance", "₹300");
        v.put("admission_no", "IPD/2026-27/000045");
        v.put("advice", "Take medicines as prescribed. Soft diet for 5 days. Walk a little every day.");
        v.put("summary", mr ? "ओपीडी रुग्ण: ४२\nनवीन रुग्ण: ११" : "OPD visits: 42\nNew patients: 11");
        return v;
    }
}
