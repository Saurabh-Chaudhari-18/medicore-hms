package com.medicore.hms.booking;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.facility.Doctor;
import com.medicore.hms.facility.DoctorRepository;
import com.medicore.hms.identity.CurrentUser;
import com.medicore.hms.patient.Gender;
import com.medicore.hms.scheduling.AppointmentService;
import com.medicore.hms.scheduling.AppointmentService.AppointmentView;
import com.medicore.hms.scheduling.AppointmentService.CreateAppointmentRequest;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Online appointment requests. The public side shows a hospital's doctors and free slots and takes
 * a request; the reception side lists the requests and, when the person arrives, links the request
 * to a patient record and turns it into an appointment with a token.
 */
@Service
public class OnlineBookingService {

    /** Patients that one 15-minute slot can take, counting online requests and desk bookings. */
    public static final int SLOT_CAPACITY = 2;
    /** Days ahead a patient can book, today included. */
    public static final int BOOKING_DAYS = 7;
    /** The earliest slot offered today starts this many minutes from now. */
    public static final int TODAY_LEAD_MINUTES = 30;
    /** Upcoming requests one mobile number may hold at once. */
    // Without a one-time code there is no proof the number is the caller's, so the cap is generous enough that a
    // stranger's few bookings on someone's number do not lock its owner out.
    public static final int MAX_OPEN_PER_PHONE = 5;

    private static final String REFERENCE_LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    // ---- Public views -------------------------------------------------------------------------

    public record PublicDoctor(UUID id, String name, String qualification, String department, BigDecimal fee,
                               String opdDays, String opdTimings, boolean bookable, boolean walkInAllDay) {
    }

    public record PublicDepartment(String name, List<PublicDoctor> doctors) {
    }

    public record PublicHospital(String code, String name, String city, String address, String phone,
                                 int bookingDays, List<PublicDepartment> departments) {
    }

    public record SlotView(LocalTime time, int free) {
    }

    public record DayView(LocalDate date, boolean open, int free, List<SlotView> slots) {
    }

    public record Availability(UUID doctorId, String doctorName, List<DayView> days) {
    }

    public record BookingRequest(
            @NotNull UUID doctorId,
            @NotNull LocalDate date,
            @NotNull LocalTime time,
            @NotBlank @Size(min = 2, max = 200) @Pattern(regexp = "^[\\p{L}\\p{M} .'-]+$", message = "Enter the patient's name in letters") String name,
            @NotBlank @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Enter a 10-digit mobile number") String phone,
            @NotNull @Min(0) @Max(120) Integer age,
            @NotNull Gender gender,
            @Size(max = 300) String reason,
            @Pattern(regexp = "^(en|mr)?$") String language,
            @AssertTrue(message = "Please agree to share these details with the hospital") boolean consent,
            /** Left empty by people; filled in by form-filling robots. */
            String website) {
    }

    public record PhoneRequest(@NotBlank @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Enter a 10-digit mobile number") String phone) {
    }

    public record Confirmation(String reference, String status, String patientName, String doctorName,
                               String departmentName, LocalDate date, LocalTime time, BigDecimal fee,
                               String hospitalName, String hospitalAddress, String hospitalPhone,
                               Integer tokenNumber) {
    }

    // ---- Reception views ----------------------------------------------------------------------

    public record PatientMatch(UUID id, String uhid, String fullName, int age, Gender gender) {
    }

    public record StaffBooking(UUID id, String reference, LocalDate date, LocalTime time, String patientName,
                               String phone, int age, Gender gender, String reason, String language,
                               UUID doctorId, String doctorName, String departmentName, String status,
                               String cancelledBy, String cancelReason, Instant createdAt,
                               UUID patientId, UUID appointmentId, Integer tokenNumber,
                               List<PatientMatch> matches) {
    }

    public record ArriveRequest(@NotNull UUID patientId) {
    }

    public record StaffCancelRequest(@Size(max = 300) String reason) {
    }

    private final JdbcTemplate jdbc;
    private final HospitalRepository hospitals;
    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final CounterService counters;
    private final AppointmentService appointments;
    private final AuditService audit;

    public OnlineBookingService(JdbcTemplate jdbc, HospitalRepository hospitals, DoctorRepository doctors,
                                DepartmentRepository departments, CounterService counters,
                                AppointmentService appointments, AuditService audit) {
        this.jdbc = jdbc;
        this.hospitals = hospitals;
        this.doctors = doctors;
        this.departments = departments;
        this.counters = counters;
        this.appointments = appointments;
        this.audit = audit;
    }

    // ---- Public side --------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PublicHospital hospital(String code) {
        Hospital h = hospitalByCode(code);
        Map<UUID, String> deptNames = departmentNames(h.getId());
        Map<String, List<PublicDoctor>> byDept = new LinkedHashMap<>();
        doctors.findAllByHospitalIdOrderByFullNameAsc(h.getId()).stream()
                .filter(Doctor::isActive)
                .map(d -> publicDoctor(d, deptNames.getOrDefault(d.getDepartmentId(), "")))
                // Bookable doctors first, then the rest, each group by name.
                .sorted(Comparator.comparing((PublicDoctor d) -> !d.bookable()).thenComparing(PublicDoctor::name))
                .forEach(d -> byDept.computeIfAbsent(d.department(), k -> new ArrayList<>()).add(d));
        List<PublicDepartment> depts = byDept.entrySet().stream()
                .map(e -> new PublicDepartment(e.getKey(), e.getValue()))
                // Departments with an online slot first; casualty and visiting-only last.
                .sorted(Comparator.comparing((PublicDepartment d) -> d.doctors().stream().noneMatch(PublicDoctor::bookable))
                        .thenComparing(PublicDepartment::name))
                .toList();
        return new PublicHospital(h.getCode(), h.getName(), h.getCity(), h.getAddress(), h.getPhone(),
                BOOKING_DAYS, depts);
    }

    @Transactional(readOnly = true)
    public Availability availability(String code, UUID doctorId) {
        Hospital h = hospitalByCode(code);
        Doctor d = bookableDoctor(h, doctorId);
        LocalDate today = IndiaTime.today();
        LocalDate last = today.plusDays(BOOKING_DAYS - 1);
        Map<String, Integer> taken = takenSlots(h.getId(), d.getId(), today, last);
        Set<DayOfWeek> days = OpdSchedule.days(d.getOpdDays());
        List<LocalTime> daySlots = OpdSchedule.slots(OpdSchedule.sessions(d.getOpdTimings()));
        LocalTime earliestToday = LocalDateTime.now(IndiaTime.ZONE).plusMinutes(TODAY_LEAD_MINUTES).toLocalTime();
        boolean lateNight = LocalDateTime.now(IndiaTime.ZONE).plusMinutes(TODAY_LEAD_MINUTES).toLocalDate().isAfter(today);

        List<DayView> result = new ArrayList<>();
        for (LocalDate date = today; !date.isAfter(last); date = date.plusDays(1)) {
            if (!days.contains(date.getDayOfWeek())) {
                result.add(new DayView(date, false, 0, List.of()));
                continue;
            }
            List<SlotView> slots = new ArrayList<>();
            int freeTotal = 0;
            for (LocalTime t : daySlots) {
                if (date.equals(today) && (lateNight || t.isBefore(earliestToday))) {
                    continue;
                }
                int free = Math.max(0, SLOT_CAPACITY - taken.getOrDefault(date + " " + t, 0));
                slots.add(new SlotView(t, free));
                freeTotal += free;
            }
            result.add(new DayView(date, true, freeTotal, slots));
        }
        return new Availability(d.getId(), d.getFullName(), result);
    }

    @Transactional
    public Confirmation book(String code, BookingRequest request) {
        Hospital h = hospitalByCode(code);
        if (request.website() != null && !request.website().isBlank()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "REJECTED", "The booking could not be made. Please call the hospital.");
        }
        Doctor d = bookableDoctor(h, request.doctorId());
        LocalDate today = IndiaTime.today();
        LocalDate date = request.date();
        LocalTime time = request.time();
        if (date.isBefore(today) || date.isAfter(today.plusDays(BOOKING_DAYS - 1))) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "DATE_OUT_OF_RANGE",
                    "Choose a day within the next " + BOOKING_DAYS + " days");
        }
        boolean offered = OpdSchedule.days(d.getOpdDays()).contains(date.getDayOfWeek())
                && OpdSchedule.slots(OpdSchedule.sessions(d.getOpdTimings())).contains(time);
        LocalDateTime earliest = LocalDateTime.now(IndiaTime.ZONE).plusMinutes(TODAY_LEAD_MINUTES);
        if (!offered || LocalDateTime.of(date, time).isBefore(earliest)) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "SLOT_NOT_OFFERED", "This time is not available. Choose another slot.");
        }
        String phone = request.phone().trim();
        String name = request.name().trim().replaceAll("\\s+", " ");

        // One booking at a time per slot, and per mobile number, so two people tapping the
        // last free place at the same moment cannot both get it.
        counters.lock("online-slot:" + d.getId() + ":" + date + ":" + time);
        counters.lock("online-phone:" + h.getId() + ":" + phone);

        // A full slot is refused before anything about the mobile number is looked at, so a stranger aiming at a
        // full slot learns nothing about whether a number has booked this doctor.
        int taken = takenSlots(h.getId(), d.getId(), date, date).getOrDefault(date + " " + time, 0);
        if (taken >= SLOT_CAPACITY) {
            throw new BookingException(HttpStatus.CONFLICT, "SLOT_FULL", "This slot has just been taken. Choose another time.");
        }
        Integer sameDay = jdbc.queryForObject(
                "SELECT count(*) FROM online_bookings WHERE hospital_id = ? AND phone = ? AND doctor_id = ? "
                        + "AND booking_date = ? AND status = 'BOOKED'",
                Integer.class, h.getId(), phone, d.getId(), date);
        if (sameDay != null && sameDay > 0) {
            throw new BookingException(HttpStatus.CONFLICT, "ALREADY_BOOKED",
                    "This mobile number already has a booking with this doctor on that day");
        }
        Integer open = jdbc.queryForObject(
                "SELECT count(*) FROM online_bookings WHERE hospital_id = ? AND phone = ? AND status = 'BOOKED' "
                        + "AND booking_date >= ?",
                Integer.class, h.getId(), phone, today);
        if (open != null && open >= MAX_OPEN_PER_PHONE) {
            throw new BookingException(HttpStatus.CONFLICT, "TOO_MANY_OPEN",
                    "This mobile number already has " + MAX_OPEN_PER_PHONE + " upcoming bookings");
        }

        UUID id = UUID.randomUUID();
        String reference = newReference(h.getId());
        String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().trim();
        String language = "mr".equals(request.language()) ? "mr" : "en";
        jdbc.update("INSERT INTO online_bookings (id, hospital_id, reference, doctor_id, booking_date, slot_time, "
                        + "patient_name, phone, age, gender, reason, language, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'BOOKED')",
                id, h.getId(), reference, d.getId(), date, time, name, phone, request.age(),
                request.gender().name(), reason, language);
        audit.record(h.getId(), null, "ONLINE_BOOKING_MADE", "ONLINE_BOOKING", id,
                reference + " with " + d.getFullName() + " on " + date + " " + time);
        return confirmation(h, id);
    }

    @Transactional(readOnly = true)
    public Confirmation lookup(String code, String reference, String phone) {
        Hospital h = hospitalByCode(code);
        return confirmation(h, bookingIdFor(h, reference, phone));
    }

    @Transactional
    public Confirmation cancelByPatient(String code, String reference, String phone) {
        Hospital h = hospitalByCode(code);
        UUID id = bookingIdFor(h, reference, phone);
        int changed = jdbc.update("UPDATE online_bookings SET status = 'CANCELLED', cancelled_by = 'PATIENT', "
                + "handled_at = now() WHERE id = ? AND status = 'BOOKED'", id);
        if (changed == 0) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "CANNOT_CANCEL",
                    "This booking can no longer be cancelled online. Please call the hospital.");
        }
        audit.record(h.getId(), null, "ONLINE_BOOKING_CANCELLED", "ONLINE_BOOKING", id, "By the patient");
        return confirmation(h, id);
    }

    // ---- Reception side -----------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<StaffBooking> forDay(LocalDate date) {
        UUID h = CurrentUser.get().hospitalId();
        Map<UUID, Doctor> doctorById = doctors.findAllByHospitalIdOrderByFullNameAsc(h).stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<UUID, String> deptNames = departmentNames(h);
        LocalDate today = IndiaTime.today();

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT b.*, a.token_number FROM online_bookings b "
                        + "LEFT JOIN appointments a ON a.id = b.appointment_id AND a.hospital_id = b.hospital_id "
                        + "WHERE b.hospital_id = ? AND b.booking_date = ? ORDER BY b.slot_time, b.created_at",
                h, date);
        Set<String> phones = rows.stream().map(r -> (String) r.get("phone")).collect(Collectors.toSet());
        Map<String, List<PatientMatch>> matchesByPhone = new HashMap<>();
        if (!phones.isEmpty()) {
            String marks = String.join(",", phones.stream().map(p -> "?").toList());
            List<Object> args = new ArrayList<>();
            args.add(h);
            args.addAll(phones);
            jdbc.query("SELECT id, uhid, first_name, last_name, gender, date_of_birth, phone FROM patients "
                            + "WHERE hospital_id = ? AND phone IN (" + marks + ") ORDER BY created_at",
                    rs -> {
                        matchesByPhone.computeIfAbsent(rs.getString("phone"), k -> new ArrayList<>())
                                .add(new PatientMatch(Db.uuid(rs, "id"), rs.getString("uhid"),
                                        rs.getString("first_name") + " " + rs.getString("last_name"),
                                        Db.ageOn(Db.date(rs, "date_of_birth"), today),
                                        Gender.valueOf(rs.getString("gender"))));
                    }, args.toArray());
        }
        return rows.stream().map(r -> {
            Doctor d = doctorById.get((UUID) r.get("doctor_id"));
            String phone = (String) r.get("phone");
            return new StaffBooking((UUID) r.get("id"), (String) r.get("reference"),
                    ((java.sql.Date) r.get("booking_date")).toLocalDate(),
                    ((java.sql.Time) r.get("slot_time")).toLocalTime(),
                    (String) r.get("patient_name"), phone, ((Number) r.get("age")).intValue(),
                    Gender.valueOf((String) r.get("gender")), (String) r.get("reason"), (String) r.get("language"),
                    d == null ? null : d.getId(), d == null ? "" : d.getFullName(),
                    d == null ? "" : deptNames.getOrDefault(d.getDepartmentId(), ""),
                    (String) r.get("status"), (String) r.get("cancelled_by"), (String) r.get("cancel_reason"),
                    toInstant(r.get("created_at")), (UUID) r.get("patient_id"), (UUID) r.get("appointment_id"),
                    r.get("token_number") == null ? null : ((Number) r.get("token_number")).intValue(),
                    matchesByPhone.getOrDefault(phone, List.of()));
        }).toList();
    }

    /** One request, for the registration form that reception fills in from it. */
    @Transactional(readOnly = true)
    public StaffBooking one(UUID id) {
        UUID h = CurrentUser.get().hospitalId();
        List<java.sql.Date> dates = jdbc.queryForList(
                "SELECT booking_date FROM online_bookings WHERE id = ? AND hospital_id = ?", java.sql.Date.class, id, h);
        if (dates.isEmpty()) {
            throw new NotFoundException("Booking not found");
        }
        return forDay(dates.getFirst().toLocalDate()).stream()
                .filter(b -> b.id().equals(id)).findFirst()
                .orElseThrow(() -> new NotFoundException("Booking not found"));
    }

    /** The person has come to the desk: link the request to their record and put them in the queue. */
    @Transactional
    public AppointmentView arrive(UUID id, ArriveRequest request) {
        CurrentUser me = CurrentUser.get();
        Map<String, Object> b = lockedBooking(me.hospitalId(), id);
        if (!"BOOKED".equals(b.get("status"))) {
            throw new BadRequestException("This booking has already been handled");
        }
        LocalDate date = ((java.sql.Date) b.get("booking_date")).toLocalDate();
        if (!date.equals(IndiaTime.today())) {
            throw new BadRequestException("Patients can only be checked in on the day of their booking");
        }
        String reference = (String) b.get("reference");
        AppointmentView booked = appointments.create(new CreateAppointmentRequest(request.patientId(),
                (UUID) b.get("doctor_id"), false, date, ((java.sql.Time) b.get("slot_time")).toLocalTime(),
                "Online booking " + reference));
        AppointmentView checkedIn = appointments.checkIn(booked.id());
        jdbc.update("UPDATE online_bookings SET status = 'ARRIVED', patient_id = ?, appointment_id = ?, "
                        + "handled_by = ?, handled_at = now() WHERE id = ?",
                request.patientId(), checkedIn.id(), me.userId(), id);
        audit.record(me.hospitalId(), me.userId(), "ONLINE_BOOKING_ARRIVED", "ONLINE_BOOKING", id,
                reference + " checked in as " + checkedIn.uhid() + ", token " + checkedIn.tokenNumber());
        return checkedIn;
    }

    @Transactional
    public void cancelByHospital(UUID id, StaffCancelRequest request) {
        CurrentUser me = CurrentUser.get();
        Map<String, Object> b = lockedBooking(me.hospitalId(), id);
        if (!"BOOKED".equals(b.get("status"))) {
            throw new BadRequestException("This booking has already been handled");
        }
        String reason = request == null || request.reason() == null || request.reason().isBlank()
                ? null : request.reason().trim();
        jdbc.update("UPDATE online_bookings SET status = 'CANCELLED', cancelled_by = 'HOSPITAL', cancel_reason = ?, "
                + "handled_by = ?, handled_at = now() WHERE id = ?", reason, me.userId(), id);
        audit.record(me.hospitalId(), me.userId(), "ONLINE_BOOKING_CANCELLED", "ONLINE_BOOKING", id,
                b.get("reference") + (reason == null ? "" : ": " + reason));
    }

    // ---- Helpers ------------------------------------------------------------------------------

    private Hospital hospitalByCode(String code) {
        if (code == null || !code.matches("^[A-Za-z0-9-]{2,10}$")) {
            throw new BookingException(HttpStatus.NOT_FOUND, "HOSPITAL_NOT_FOUND", "Hospital not found");
        }
        Hospital h = hospitals.findByCode(code.toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "HOSPITAL_NOT_FOUND", "Hospital not found"));
        if (!onlineBookingEnabled(h.getId())) {
            throw new BookingException(HttpStatus.NOT_FOUND, "HOSPITAL_NOT_FOUND", "Hospital not found");
        }
        return h;
    }

    public boolean onlineBookingEnabled(UUID hospitalId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT online_booking_enabled FROM hospitals WHERE id = ?",
                Boolean.class, hospitalId));
    }

    /** The admin switches the public booking page on or off; bookings already made are kept. */
    @Transactional
    public boolean setOnlineBookingEnabled(boolean enabled) {
        com.medicore.hms.identity.CurrentUser me = com.medicore.hms.identity.CurrentUser.get();
        jdbc.update("UPDATE hospitals SET online_booking_enabled = ? WHERE id = ?", enabled, me.hospitalId());
        audit.record(me.hospitalId(), me.userId(), enabled ? "ONLINE_BOOKING_ON" : "ONLINE_BOOKING_OFF", "HOSPITAL",
                me.hospitalId(), null);
        return enabled;
    }

    private Doctor bookableDoctor(Hospital h, UUID doctorId) {
        Doctor d = doctors.findByIdAndHospitalId(doctorId, h.getId())
                .filter(Doctor::isActive)
                .orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "DOCTOR_NOT_FOUND", "Doctor not found"));
        if (!isBookable(d)) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "NOT_BOOKABLE",
                    "This doctor does not take online bookings. Please call the hospital.");
        }
        return d;
    }

    private static boolean isBookable(Doctor d) {
        return !OpdSchedule.days(d.getOpdDays()).isEmpty()
                && !OpdSchedule.slots(OpdSchedule.sessions(d.getOpdTimings())).isEmpty();
    }

    private static PublicDoctor publicDoctor(Doctor d, String department) {
        String timings = d.getOpdTimings() == null ? "" : d.getOpdTimings().toLowerCase(Locale.ROOT);
        boolean allDay = timings.contains("24 h") || timings.contains("24h") || timings.contains("24x7")
                || timings.contains("24 x 7") || timings.contains("round the clock");
        return new PublicDoctor(d.getId(), d.getFullName(), d.getQualification(), department, d.getFeeNew(),
                d.getOpdDays(), d.getOpdTimings(), isBookable(d), allDay);
    }

    private Map<UUID, String> departmentNames(UUID hospitalId) {
        return departments.findAllByHospitalIdOrderByNameAsc(hospitalId).stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (x, y) -> x));
    }

    /**
     * Places already used in each slot ("2026-12-24 10:15" → count): open online requests, plus
     * appointments booked at the desk for a time inside the slot. A request that has arrived is
     * counted once, through its appointment.
     */
    private Map<String, Integer> takenSlots(UUID hospitalId, UUID doctorId, LocalDate from, LocalDate to) {
        Map<String, Integer> taken = new HashMap<>();
        jdbc.query("SELECT booking_date, slot_time FROM online_bookings WHERE hospital_id = ? AND doctor_id = ? "
                        + "AND booking_date BETWEEN ? AND ? AND status = 'BOOKED'",
                rs -> {
                    taken.merge(Db.date(rs, "booking_date") + " " + rs.getObject("slot_time", LocalTime.class), 1, Integer::sum);
                }, hospitalId, doctorId, from, to);
        jdbc.query("SELECT appointment_date, appointment_time FROM appointments WHERE hospital_id = ? AND doctor_id = ? "
                        + "AND appointment_date BETWEEN ? AND ? AND appointment_time IS NOT NULL AND status <> 'CANCELLED'",
                rs -> {
                    LocalTime t = rs.getObject("appointment_time", LocalTime.class);
                    int minutes = t.getHour() * 60 + t.getMinute();
                    int slotStart = minutes - minutes % OpdSchedule.SLOT_MINUTES;
                    LocalTime slot = LocalTime.of(slotStart / 60, slotStart % 60);
                    taken.merge(Db.date(rs, "appointment_date") + " " + slot, 1, Integer::sum);
                }, hospitalId, doctorId, from, to);
        return taken;
    }

    private String newReference(UUID hospitalId) {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                sb.append(REFERENCE_LETTERS.charAt(RANDOM.nextInt(REFERENCE_LETTERS.length())));
            }
            String candidate = sb.toString();
            Integer used = jdbc.queryForObject("SELECT count(*) FROM online_bookings WHERE hospital_id = ? AND reference = ?",
                    Integer.class, hospitalId, candidate);
            if (used == null || used == 0) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not pick a booking reference");
    }

    /** Finds a booking by reference, but only for the mobile number it was made with. */
    private UUID bookingIdFor(Hospital h, String reference, String phone) {
        String ref = reference == null ? "" : reference.trim().toUpperCase(Locale.ROOT);
        List<UUID> ids = jdbc.queryForList("SELECT id FROM online_bookings WHERE hospital_id = ? AND reference = ? AND phone = ?",
                UUID.class, h.getId(), ref, phone == null ? "" : phone.trim());
        if (ids.isEmpty()) {
            throw new BookingException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                    "No booking matches this reference and mobile number");
        }
        return ids.getFirst();
    }

    private Confirmation confirmation(Hospital h, UUID id) {
        Map<String, Object> b = jdbc.queryForMap(
                "SELECT b.*, a.token_number FROM online_bookings b "
                        + "LEFT JOIN appointments a ON a.id = b.appointment_id AND a.hospital_id = b.hospital_id "
                        + "WHERE b.id = ? AND b.hospital_id = ?", id, h.getId());
        Doctor d = doctors.findByIdAndHospitalId((UUID) b.get("doctor_id"), h.getId()).orElseThrow();
        String dept = departments.findAllByHospitalIdOrderByNameAsc(h.getId()).stream()
                .filter(x -> x.getId().equals(d.getDepartmentId())).map(Department::getName).findFirst().orElse("");
        return new Confirmation((String) b.get("reference"), (String) b.get("status"), (String) b.get("patient_name"),
                d.getFullName(), dept, ((java.sql.Date) b.get("booking_date")).toLocalDate(),
                ((java.sql.Time) b.get("slot_time")).toLocalTime(), d.getFeeNew(),
                h.getName(), h.getAddress(), h.getPhone(),
                b.get("token_number") == null ? null : ((Number) b.get("token_number")).intValue());
    }

    private Map<String, Object> lockedBooking(UUID hospitalId, UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM online_bookings WHERE id = ? AND hospital_id = ? FOR UPDATE", id, hospitalId);
        if (rows.isEmpty()) {
            throw new NotFoundException("Booking not found");
        }
        return rows.getFirst();
    }

    private static Instant toInstant(Object value) {
        if (value instanceof java.sql.Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof java.time.OffsetDateTime odt) {
            return odt.toInstant();
        }
        return null;
    }
}
