package com.medicore.hms.demo;

import com.medicore.hms.billing.DiscountStatus;
import com.medicore.hms.billing.Invoice;
import com.medicore.hms.billing.InvoiceLine;
import com.medicore.hms.billing.InvoiceLineRepository;
import com.medicore.hms.billing.InvoiceRepository;
import com.medicore.hms.billing.LineType;
import com.medicore.hms.billing.Payment;
import com.medicore.hms.billing.PaymentMode;
import com.medicore.hms.billing.PaymentRepository;
import com.medicore.hms.clinical.Consultation;
import com.medicore.hms.clinical.ConsultationRepository;
import com.medicore.hms.clinical.ConsultationStatus;
import com.medicore.hms.clinical.PrescriptionItem;
import com.medicore.hms.clinical.PrescriptionItemRepository;
import com.medicore.hms.common.CounterService;
import com.medicore.hms.common.IndiaTime;
import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.facility.Doctor;
import com.medicore.hms.facility.DoctorRepository;
import com.medicore.hms.facility.ServiceItem;
import com.medicore.hms.facility.ServiceItemRepository;
import com.medicore.hms.identity.Role;
import com.medicore.hms.identity.UserAccount;
import com.medicore.hms.identity.UserAccountRepository;
import com.medicore.hms.patient.Gender;
import com.medicore.hms.patient.Patient;
import com.medicore.hms.patient.PatientRepository;
import com.medicore.hms.scheduling.Appointment;
import com.medicore.hms.scheduling.AppointmentRepository;
import com.medicore.hms.scheduling.AppointmentStatus;
import com.medicore.hms.scheduling.VisitType;
import com.medicore.hms.tenant.Hospital;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Fills the last hundred days of a demo hospital with synthetic OPD visits (patients, consultations,
 * prescriptions, bills and payments) so the owner dashboard has history to show. Only days with no
 * visits at all are filled, so real activity is never touched, and the same day always gets the same data.
 * All names and numbers are invented.
 */
@Component
@Profile("demo")
public class DemoHistory {

    static final int DAYS = 100;

    private static final Logger log = LoggerFactory.getLogger(DemoHistory.class);

    private record Med(String name, String dose, String frequency, String duration, String instructions) {
    }

    private record Dept(String department, int weight, List<String> diagnoses, List<Med> medicines,
                           Map<String, Integer> serviceChance, int minAge, int maxAge, Gender onlyGender) {
    }

    private static final List<Dept> PROFILES = List.of(
            new Dept("General Medicine", 38,
                    List.of("Viral fever", "Viral fever", "Acute gastroenteritis", "Hypertension, follow-up",
                            "Type 2 diabetes mellitus", "Upper respiratory tract infection", "Urinary tract infection",
                            "Acid peptic disease", "Dengue fever, suspected"),
                    List.of(new Med("Paracetamol 650 mg Tablet", "1 tablet", "1-0-1", "3 days", "After food"),
                            new Med("Pantoprazole 40 mg Tablet", "1 tablet", "1-0-0", "7 days", "Before breakfast"),
                            new Med("Cetirizine 10 mg Tablet", "1 tablet", "0-0-1", "5 days", "At bedtime"),
                            new Med("Azithromycin 500 mg Tablet", "1 tablet", "1-0-0", "3 days", "After food"),
                            new Med("Oral rehydration salts 21 g Powder", "1 sachet in 1 litre water", "SOS", "3 days", "Sip through the day"),
                            new Med("Amlodipine 5 mg Tablet", "1 tablet", "1-0-0", "30 days", "Same time daily"),
                            new Med("Metformin 500 mg Tablet", "1 tablet", "1-0-1", "30 days", "After food")),
                    Map.of("Blood sugar (random)", 22, "ECG", 10, "Injection charge", 14, "X-ray (single view)", 5), 18, 85, null),
            new Dept("Paediatrics", 18,
                    List.of("Acute upper respiratory infection", "Viral fever", "Acute gastroenteritis with mild dehydration",
                            "Bronchiolitis", "Worm infestation", "Allergic cough"),
                    List.of(new Med("Paracetamol 120 mg/5 ml Syrup", "5 ml", "1-1-1", "3 days", "If fever above 100 F"),
                            new Med("Amoxicillin 250 mg/5 ml Syrup", "5 ml", "1-0-1", "5 days", "After food"),
                            new Med("Zinc 20 mg/5 ml Syrup", "5 ml", "1-0-0", "14 days", "After food"),
                            new Med("Ondansetron 2 mg/5 ml Syrup", "2.5 ml", "SOS", "2 days", "For vomiting"),
                            new Med("Salbutamol 2 mg/5 ml Syrup", "2.5 ml", "1-1-1", "5 days", "")),
                    Map.of("Nebulization", 16), 1, 14, null),
            new Dept("Orthopaedics", 16,
                    List.of("Low back pain", "Knee osteoarthritis", "Ankle sprain", "Cervical spondylosis",
                            "Frozen shoulder", "Fracture distal radius, follow-up"),
                    List.of(new Med("Aceclofenac + Paracetamol 100/325 mg Tablet", "1 tablet", "1-0-1", "5 days", "After food"),
                            new Med("Diclofenac 1% Gel", "Apply locally", "1-1-1", "7 days", "Massage gently"),
                            new Med("Thiocolchicoside 4 mg Capsule", "1 capsule", "1-0-1", "5 days", "After food"),
                            new Med("Calcium + Vitamin D3 500 mg/250 IU Tablet", "1 tablet", "0-1-0", "30 days", "After lunch"),
                            new Med("Pantoprazole 40 mg Tablet", "1 tablet", "1-0-0", "5 days", "Before breakfast")),
                    Map.of("Plaster application", 8, "Dressing", 10, "X-ray (single view)", 30, "Physiotherapy session", 10), 20, 80, null),
            new Dept("Obstetrics & Gynaecology", 18,
                    List.of("Antenatal check-up", "Antenatal check-up", "Polycystic ovary syndrome", "Dysmenorrhoea",
                            "Vaginal candidiasis", "Iron deficiency anaemia"),
                    List.of(new Med("Iron + Folic acid 100 mg/0.5 mg Tablet", "1 tablet", "0-1-0", "30 days", "After lunch"),
                            new Med("Calcium + Vitamin D3 500 mg/250 IU Tablet", "1 tablet", "0-0-1", "30 days", "After dinner"),
                            new Med("Mefenamic acid 250 mg Tablet", "1 tablet", "SOS", "3 days", "For pain"),
                            new Med("Clotrimazole 1% Cream", "Apply locally", "1-0-1", "7 days", ""),
                            new Med("Folic acid 5 mg Tablet", "1 tablet", "1-0-0", "30 days", "")),
                    Map.of("Sonography (USG)", 35), 19, 42, Gender.FEMALE),
            new Dept("General Surgery", 10,
                    List.of("Inguinal hernia", "Gallstones (cholelithiasis)", "Haemorrhoids", "Skin abscess",
                            "Acute appendicitis, post-operative review", "Diabetic foot wound"),
                    List.of(new Med("Amoxicillin + Clavulanic acid 625 mg Tablet", "1 tablet", "1-0-1", "5 days", "After food"),
                            new Med("Aceclofenac + Paracetamol 100/325 mg Tablet", "1 tablet", "1-0-1", "5 days", "After food"),
                            new Med("Pantoprazole 40 mg Tablet", "1 tablet", "1-0-0", "5 days", "Before breakfast"),
                            new Med("Paracetamol 650 mg Tablet", "1 tablet", "1-0-1", "3 days", "After food")),
                    Map.of("Dressing", 35, "Sonography (USG)", 15, "Suturing", 6), 18, 80, null));

    private static final List<String> MALE = List.of("Rahul", "Amit", "Suresh", "Vijay", "Sachin", "Prakash", "Rohit",
            "Nitin", "Sandeep", "Mahesh", "Ganesh", "Anil", "Ajay", "Vikas", "Omkar", "Yash", "Aditya", "Pranav",
            "Siddharth", "Tushar", "Mangesh", "Dattatray");
    private static final List<String> FEMALE = List.of("Priya", "Sneha", "Pooja", "Anjali", "Sunita", "Kavita", "Meena",
            "Swati", "Neha", "Rutuja", "Shweta", "Manisha", "Aarti", "Vaishali", "Pallavi", "Snehal", "Ashwini", "Komal",
            "Shubhangi", "Madhuri");
    private static final List<String> CHILD_MALE = List.of("Aarav", "Vihaan", "Arjun", "Ishaan", "Reyansh", "Atharva", "Shlok");
    private static final List<String> CHILD_FEMALE = List.of("Anaya", "Myra", "Saanvi", "Aadhya", "Kiara", "Ira", "Mrunal");
    private static final List<String> SURNAMES = List.of("Patil", "Pawar", "Jadhav", "Shinde", "Kulkarni", "Deshmukh",
            "Joshi", "More", "Gaikwad", "Chavan", "Kale", "Bhosale", "Kadam", "Sawant", "Deshpande", "Mane", "Shirke",
            "Thakur", "Naik", "Salunkhe", "Wagh", "Lokhande");
    private static final List<String> AREAS = List.of("Chopda", "Chopda", "Chopda", "Adavad", "Dhanora", "Lasur",
            "Chahardi", "Yawal", "Amalner", "Jalgaon", "Shirpur", "Ghodgaon");

    private final AppointmentRepository appointments;
    private final PatientRepository patients;
    private final DoctorRepository doctors;
    private final DepartmentRepository departments;
    private final ConsultationRepository consultations;
    private final PrescriptionItemRepository prescriptionItems;
    private final InvoiceRepository invoices;
    private final InvoiceLineRepository invoiceLines;
    private final PaymentRepository payments;
    private final ServiceItemRepository services;
    private final UserAccountRepository users;
    private final CounterService counters;

    public DemoHistory(AppointmentRepository appointments, PatientRepository patients, DoctorRepository doctors,
                       DepartmentRepository departments, ConsultationRepository consultations,
                       PrescriptionItemRepository prescriptionItems, InvoiceRepository invoices,
                       InvoiceLineRepository invoiceLines, PaymentRepository payments, ServiceItemRepository services,
                       UserAccountRepository users, CounterService counters) {
        this.appointments = appointments;
        this.patients = patients;
        this.doctors = doctors;
        this.departments = departments;
        this.consultations = consultations;
        this.prescriptionItems = prescriptionItems;
        this.invoices = invoices;
        this.invoiceLines = invoiceLines;
        this.payments = payments;
        this.services = services;
        this.users = users;
        this.counters = counters;
    }

    /** Adds visits to each past OPD day (Monday to Saturday) in the last hundred days that has none yet. */
    @Transactional
    public void fillPastDays(Hospital hospital) {
        UUID h = hospital.getId();
        LocalDate today = IndiaTime.today();
        Map<String, UUID> deptIdByName = departments.findAllByHospitalIdOrderByNameAsc(h).stream()
                .collect(Collectors.toMap(Department::getName, Department::getId, (x, y) -> x));
        Map<String, Doctor> doctorByDept = new HashMap<>();
        for (Doctor d : doctors.findAllByHospitalIdOrderByFullNameAsc(h)) {
            for (Dept p : PROFILES) {
                if (d.isActive() && d.getDepartmentId().equals(deptIdByName.get(p.department()))) {
                    doctorByDept.putIfAbsent(p.department(), d);
                }
            }
        }
        List<Dept> profiles = PROFILES.stream().filter(p -> doctorByDept.containsKey(p.department())).toList();
        if (profiles.isEmpty()) {
            return;
        }
        Set<LocalDate> daysWithVisits = appointments
                .findAllByHospitalIdAndAppointmentDateBetween(h, today.minusDays(DAYS), today.minusDays(1)).stream()
                .map(Appointment::getAppointmentDate).collect(Collectors.toSet());
        Map<String, ServiceItem> serviceByName = services.findAllByHospitalIdOrderByNameAsc(h).stream()
                .collect(Collectors.toMap(ServiceItem::getName, Function.identity(), (x, y) -> x));
        UUID cashier = users.findAllByHospitalIdOrderByFullNameAsc(h).stream()
                .filter(u -> u.getRole() == Role.CASHIER || u.getRole() == Role.ADMIN)
                .map(UserAccount::getId).findFirst().orElse(null);
        if (cashier == null) {
            return;
        }

        Map<String, List<Patient>> poolByDept = new HashMap<>();
        poolByDept.put("General Medicine", new ArrayList<>(patients
                .findAllByHospitalIdOrderByCreatedAtDesc(h, PageRequest.of(0, 50)).stream()
                .filter(p -> p.ageOn(today) >= 18).toList()));
        Map<String, LocalDate> lastVisit = new HashMap<>();

        int generated = 0;
        for (int back = DAYS; back >= 1; back--) {
            LocalDate day = today.minusDays(back);
            if (day.getDayOfWeek() == DayOfWeek.SUNDAY || daysWithVisits.contains(day)) {
                continue;
            }
            Random r = new Random(day.toEpochDay() * 7919L + hospital.getCode().hashCode());
            // A hospital growing steadily: about 11 visits a day three months ago, about 27 now.
            int base = back <= 45 ? 16 + (45 - back) / 4 : 16 - (back - 45) / 12;
            int count = base + (day.getDayOfWeek() == DayOfWeek.MONDAY ? 6 : 0) + r.nextInt(7) - 3;
            Map<UUID, Integer> tokens = new HashMap<>();
            for (int i = 0; i < count; i++) {
                Dept profile = pick(profiles, r);
                Doctor doctor = doctorByDept.get(profile.department());
                visit(hospital, day, profile, doctor, r, tokens, poolByDept, lastVisit, serviceByName, cashier);
                generated++;
            }
        }
        if (generated > 0) {
            log.info("Demo history: added {} past visits for {}", generated, hospital.getName());
        }
    }

    private void visit(Hospital hospital, LocalDate day, Dept profile, Doctor doctor, Random r,
                       Map<UUID, Integer> tokens, Map<String, List<Patient>> poolByDept,
                       Map<String, LocalDate> lastVisit, Map<String, ServiceItem> serviceByName, UUID cashier) {
        UUID h = hospital.getId();
        boolean morning = r.nextInt(100) < 70;
        LocalTime arrivalTime = morning
                ? LocalTime.of(10, 0).plusMinutes(r.nextInt(225))
                : LocalTime.of(17, 0).plusMinutes(r.nextInt(165));
        Instant arrival = day.atTime(arrivalTime).atZone(IndiaTime.ZONE).toInstant();

        List<Patient> pool = poolByDept.computeIfAbsent(profile.department(), k -> new ArrayList<>());
        Patient patient;
        if (!pool.isEmpty() && r.nextInt(100) < 42) {
            patient = pool.get(r.nextInt(pool.size()));
        } else {
            patient = newPatient(hospital, profile, r, day, arrival.minusSeconds(300));
            pool.add(patient);
        }
        String key = patient.getId() + ":" + doctor.getId();
        LocalDate previous = lastVisit.get(key);
        boolean followUp = previous != null && !previous.isBefore(day.minusDays(7));
        lastVisit.put(key, day);

        boolean walkIn = r.nextInt(100) < 72;
        Appointment a = new Appointment(h, patient.getId(), doctor.getId(), walkIn, null);
        a.setAppointmentDate(day);
        a.setAppointmentTime(walkIn ? null : arrivalTime.withMinute(arrivalTime.getMinute() / 15 * 15));
        a.setVisitType(followUp ? VisitType.FOLLOW_UP : VisitType.NEW);
        a.setCreatedAt(walkIn ? arrival : arrival.minusSeconds(86400L + r.nextInt(86400)));
        if (r.nextInt(100) < 4) {
            a.setStatus(AppointmentStatus.CANCELLED);
            a.setCancelReason("Patient did not come");
            appointments.save(a);
            return;
        }
        a.setTokenNumber(tokens.merge(doctor.getId(), 1, Integer::sum));
        a.setCheckedInAt(arrival);
        a.setStatus(AppointmentStatus.COMPLETED);
        appointments.save(a);

        Instant seen = arrival.plusSeconds(60L * (5 + r.nextInt(38)));
        Instant finalized = seen.plusSeconds(60L * (6 + r.nextInt(10)));
        Consultation c = new Consultation(h, a.getId(), patient.getId(), doctor.getId());
        c.setCreatedAt(seen);
        c.setFinalizedAt(finalized);
        c.setUpdatedAt(finalized);
        c.setStatus(ConsultationStatus.FINALIZED);
        String diagnosis = profile.diagnoses().get(r.nextInt(profile.diagnoses().size()));
        c.setDiagnosis(diagnosis);
        c.setSymptoms(symptomsFor(diagnosis));
        boolean child = patient.ageOn(day) < 14;
        c.setTemperatureC(BigDecimal.valueOf(diagnosis.toLowerCase().contains("fever") ? 380 + r.nextInt(16) : 365 + r.nextInt(8), 1));
        c.setPulse((child ? 95 : 70) + r.nextInt(25));
        if (!child) {
            boolean hypertensive = diagnosis.startsWith("Hypertension");
            c.setBpSystolic((hypertensive ? 138 : 112) + r.nextInt(18));
            c.setBpDiastolic((hypertensive ? 88 : 72) + r.nextInt(10));
        }
        c.setSpo2(95 + r.nextInt(5));
        c.setWeightKg(BigDecimal.valueOf(child ? 120 + r.nextInt(250) : 480 + r.nextInt(400), 1));
        c.setTreatmentPlan("Advice explained. Review if symptoms persist.");
        if (r.nextInt(100) < 30) {
            c.setLabTests(r.nextBoolean() ? "CBC" : "CBC\nBlood sugar fasting");
        }
        if (r.nextInt(100) < 25) {
            c.setFollowUpDate(day.plusDays(5 + r.nextInt(10)));
        }
        consultations.save(c);
        int medicineCount = 1 + r.nextInt(3);
        List<PrescriptionItem> lines = new ArrayList<>();
        List<Med> available = new ArrayList<>(profile.medicines());
        for (int i = 0; i < medicineCount && !available.isEmpty(); i++) {
            Med m = available.remove(r.nextInt(available.size()));
            lines.add(new PrescriptionItem(h, c.getId(), null, m.name(), m.dose(), m.frequency(), m.duration(),
                    m.instructions().isBlank() ? null : m.instructions(), i));
        }
        prescriptionItems.saveAll(lines);

        String fy = IndiaTime.financialYear(day);
        String number = "INV/" + fy + "/" + String.format("%06d", counters.next(h, "INV:" + fy));
        Invoice inv = new Invoice(h, number, a.getId(), patient.getId(), cashier);
        inv.setCreatedAt(finalized.plusSeconds(120));
        invoices.save(inv);
        BigDecimal fee = followUp ? doctor.getFeeFollowUp() : doctor.getFeeNew();
        BigDecimal subtotal = fee;
        invoiceLines.save(new InvoiceLine(h, inv.getId(), LineType.CONSULTATION, null,
                "Consultation, " + doctor.getFullName() + (followUp ? " (follow-up)" : " (new visit)"), 1, fee));
        for (Map.Entry<String, Integer> s : profile.serviceChance().entrySet()) {
            ServiceItem item = serviceByName.get(s.getKey());
            if (item != null && r.nextInt(100) < s.getValue()) {
                invoiceLines.save(new InvoiceLine(h, inv.getId(), LineType.SERVICE, item.getId(), item.getName(), 1, item.getPrice()));
                subtotal = subtotal.add(item.getPrice());
            }
        }
        if (r.nextInt(100) < 7) {
            BigDecimal discount = subtotal.multiply(new BigDecimal("0.10")).setScale(0, RoundingMode.DOWN);
            inv.setDiscount(discount, DiscountStatus.APPROVED, "Senior citizen", cashier, cashier);
        }
        inv.recalculate(subtotal);

        int unpaid = r.nextInt(100);
        if (unpaid < 3) {
            return;
        }
        BigDecimal amount = unpaid < 5
                ? inv.getTotalAmount().divide(BigDecimal.valueOf(2), 0, RoundingMode.DOWN)
                : inv.getTotalAmount();
        int modeRoll = r.nextInt(100);
        PaymentMode mode = modeRoll < 55 ? PaymentMode.UPI : modeRoll < 90 ? PaymentMode.CASH : PaymentMode.CARD;
        String reference = mode == PaymentMode.UPI ? "UTR" + (400000000000L + Math.abs(r.nextLong() % 99999999999L))
                : mode == PaymentMode.CARD ? "APP" + (100000 + r.nextInt(899999)) : null;
        String receipt = "RCP/" + fy + "/" + String.format("%06d", counters.next(h, "RCP:" + fy));
        Payment payment = new Payment(h, inv.getId(), receipt, amount, mode, reference,
                "demo-" + inv.getId(), cashier);
        payment.setReceivedAt(finalized.plusSeconds(60L * (3 + r.nextInt(12))));
        payments.save(payment);
        inv.addPayment(amount);
    }

    private Patient newPatient(Hospital hospital, Dept profile, Random r, LocalDate day, Instant registeredAt) {
        Gender gender = profile.onlyGender() != null ? profile.onlyGender() : (r.nextBoolean() ? Gender.MALE : Gender.FEMALE);
        int age = profile.minAge() + r.nextInt(profile.maxAge() - profile.minAge() + 1);
        boolean child = age < 14;
        List<String> firstNames = gender == Gender.MALE ? (child ? CHILD_MALE : MALE) : (child ? CHILD_FEMALE : FEMALE);
        String uhid = hospital.getCode() + "-" + String.format("%06d", counters.next(hospital.getId(), "UHID"));
        Patient p = new Patient(hospital.getId(), uhid, null);
        p.setFirstName(firstNames.get(r.nextInt(firstNames.size())));
        p.setLastName(SURNAMES.get(r.nextInt(SURNAMES.size())));
        p.setGender(gender);
        p.setDateOfBirth(day.minusYears(age).minusDays(r.nextInt(365)));
        p.setPhone(String.valueOf(7 + r.nextInt(3)) + String.format("%09d", r.nextInt(1_000_000_000)));
        p.setCity(AREAS.get(r.nextInt(AREAS.size())));
        if (r.nextInt(100) < 8) {
            p.setAllergies(r.nextBoolean() ? "Penicillin" : "Sulfa drugs");
        }
        p.setCreatedAt(registeredAt);
        return patients.save(p);
    }

    private static Dept pick(List<Dept> profiles, Random r) {
        int total = profiles.stream().mapToInt(Dept::weight).sum();
        int roll = r.nextInt(total);
        for (Dept p : profiles) {
            roll -= p.weight();
            if (roll < 0) {
                return p;
            }
        }
        return profiles.getLast();
    }

    private static String symptomsFor(String diagnosis) {
        String d = diagnosis.toLowerCase();
        if (d.contains("fever")) return "Fever with body ache for 2 to 3 days";
        if (d.contains("gastro")) return "Loose motions and vomiting since yesterday";
        if (d.contains("respiratory") || d.contains("cough") || d.contains("bronch")) return "Cough and cold for 4 days";
        if (d.contains("back") || d.contains("knee") || d.contains("shoulder") || d.contains("spondyl")) return "Pain and stiffness, worse in the morning";
        if (d.contains("antenatal")) return "Routine antenatal visit";
        if (d.contains("pharyng") || d.contains("sinus")) return "Sore throat and headache";
        if (d.contains("ear") || d.contains("otitis") || d.contains("wax")) return "Ear pain and blocked feeling";
        return "Review of complaints";
    }
}
