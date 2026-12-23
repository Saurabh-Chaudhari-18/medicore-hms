package com.medicore.hms.demo;

import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.tenant.Hospital;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * A few synthetic requests from the public booking page, so reception has something to check in
 * during the demo. Topped up on start-up whenever no request is left for today or later.
 */
@Component
@Profile("demo")
public class DemoOnlineBookings {

    private record Request(int dayOffset, String doctor, String time, String name, String phone, int age,
                           String gender, String reason, String language) {
    }

    private static final List<Request> REQUESTS = List.of(
            // Same mobile number as an existing patient, so reception sees the record match.
            new Request(0, "Dr. Sharad Patil", "10:30", "Ramesh Shinde", "9800000001", 58, "MALE", "Sugar check and medicine refill", "mr"),
            new Request(0, "Dr. Pratibha Patil", "11:00", "Kavita Patil", "9822104417", 27, "FEMALE", "Pregnancy check-up, 5th month", "mr"),
            new Request(0, "Dr. Prafulla Patil", "11:15", "Om Chaudhari", "9764018832", 4, "MALE", "Fever and cough for 3 days", "mr"),
            new Request(0, "Dr. Bharat Patil", "18:15", "Sanjay Borse", "9890236641", 46, "MALE", "Knee pain while climbing stairs", "en"),
            new Request(0, "Dr. Sharad Patil", "19:00", "Meena Sonawane", "9673301258", 39, "FEMALE", null, "en"),
            new Request(1, "Dr. Sharad Patil", "10:15", "Prakash Mahajan", "9975512036", 62, "MALE", "BP follow-up", "mr"),
            new Request(1, "Dr. Pratibha Patil", "18:30", "Rupali Wagh", "9545021187", 31, "FEMALE", "Irregular periods", "en"),
            new Request(1, "Dr. Bharat Patil", "11:30", "Anil Patil", "9421178803", 51, "MALE", "Back pain", "mr"),
            new Request(2, "Dr. Prafulla Patil", "10:45", "Siya Bari", "9370045219", 2, "FEMALE", "Vaccination advice", "mr"),
            new Request(3, "Dr. Sharad Patil", "18:00", "Dilip Koli", "9604417725", 55, "MALE", "Weakness and tiredness", "mr"));

    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private final JdbcTemplate jdbc;

    public DemoOnlineBookings(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        LocalDate today = IndiaTime.today();
        Integer upcoming = jdbc.queryForObject(
                "SELECT count(*) FROM online_bookings WHERE hospital_id = ? AND booking_date >= ?", Integer.class, h, today);
        if (upcoming != null && upcoming > 0) {
            return;
        }
        int n = 0;
        java.util.Random random = new java.util.Random(today.toEpochDay() * 13 + hospital.getCode().hashCode());
        for (Request r : REQUESTS) {
            LocalDate date = today.plusDays(r.dayOffset());
            if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                date = date.plusDays(1);   // OPD is Monday to Saturday.
            }
            List<UUID> doctor = jdbc.queryForList("SELECT id FROM doctors WHERE hospital_id = ? AND full_name = ?",
                    UUID.class, h, r.doctor());
            if (doctor.isEmpty()) {
                continue;
            }
            Integer clash = jdbc.queryForObject("SELECT count(*) FROM online_bookings WHERE hospital_id = ? AND phone = ? "
                    + "AND doctor_id = ? AND booking_date = ? AND status = 'BOOKED'", Integer.class, h, r.phone(), doctor.getFirst(), date);
            if (clash != null && clash > 0) {
                continue;
            }
            n++;
            StringBuilder reference = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                reference.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
            }
            jdbc.update("INSERT INTO online_bookings (id, hospital_id, reference, doctor_id, booking_date, slot_time, "
                            + "patient_name, phone, age, gender, reason, language, status, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'BOOKED', now() - (? * interval '1 hour')) "
                            + "ON CONFLICT DO NOTHING",
                    UUID.randomUUID(), h, reference.toString(),
                    doctor.getFirst(), date, LocalTime.parse(r.time()), r.name(), r.phone(), r.age(), r.gender(),
                    r.reason(), r.language(), 2 + n * 3);
        }
    }
}
