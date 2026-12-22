package com.medicore.hms.demo;

import com.medicore.hms.clinical.Medicine;
import com.medicore.hms.clinical.MedicineRepository;
import com.medicore.hms.common.CounterService;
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
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Loads two fictional hospitals with staff, doctors, services, a medicine catalogue and sample patients
 * (profile "demo" only). Each part is added only if missing, so it is safe to run on every start.
 * All data is synthetic. Never enable this profile where real patient data is stored.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements CommandLineRunner {

    /** Shared demo password for every seeded account. Demo use only. */
    public static final String DEMO_PASSWORD = "Demo@12345";

    private static final String OPD_DAYS = "Mon to Sat";
    private static final String OPD_TIMINGS = "10:00-14:00, 17:00-20:00";

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final HospitalRepository hospitals;
    private final UserAccountRepository users;
    private final DepartmentRepository departments;
    private final DoctorRepository doctors;
    private final ServiceItemRepository services;
    private final MedicineRepository medicines;
    private final PatientRepository patients;
    private final CounterService counters;
    private final PasswordEncoder passwordEncoder;
    private final DemoHistory history;
    private final DemoHospitalOps ops;

    public DemoDataSeeder(HospitalRepository hospitals, UserAccountRepository users, DepartmentRepository departments,
                          DoctorRepository doctors, ServiceItemRepository services, MedicineRepository medicines,
                          PatientRepository patients, CounterService counters, PasswordEncoder passwordEncoder,
                          DemoHistory history, DemoHospitalOps ops) {
        this.hospitals = hospitals;
        this.users = users;
        this.departments = departments;
        this.doctors = doctors;
        this.services = services;
        this.medicines = medicines;
        this.patients = patients;
        this.counters = counters;
        this.passwordEncoder = passwordEncoder;
        this.history = history;
        this.ops = ops;
    }

    @Override
    @Transactional
    public void run(String... args) {
        String hash = passwordEncoder.encode(DEMO_PASSWORD);

        Hospital a = hospital("DHA", "Demo Hospital A", "Pune", "12 Demo Road, Kothrud, Pune 411038", "020-00000001");
        user(a, "admin@hospital-a.demo", "Asha Kulkarni", Role.ADMIN, hash);
        user(a, "reception@hospital-a.demo", "Rohan Patil", Role.RECEPTIONIST, hash);
        user(a, "cashier@hospital-a.demo", "Sunil Deshmukh", Role.CASHIER, hash);
        departmentsFor(a, List.of("General Medicine", "Paediatrics", "Orthopaedics", "Gynaecology", "ENT"));
        if (!doctors.existsByHospitalId(a.getId())) {
            doctor(a, "doctor@hospital-a.demo", "Dr. Meera Joshi", "MBBS, MD (Medicine)", "MMC-2010-10001", "General Medicine", hash);
            doctor(a, "doctor2@hospital-a.demo", "Dr. Arjun Rao", "MBBS, MD (Paediatrics)", "MMC-2012-10002", "Paediatrics", hash);
            doctor(a, "doctor3@hospital-a.demo", "Dr. Kavita Nair", "MBBS, MS (Ortho)", "MMC-2011-10003", "Orthopaedics", hash);
            doctor(a, "doctor4@hospital-a.demo", "Dr. Sneha Kulkarni", "MBBS, MS (OBGY)", "MMC-2014-10004", "Gynaecology", hash);
            doctor(a, "doctor5@hospital-a.demo", "Dr. Rahul Deshpande", "MBBS, MS (ENT)", "MMC-2013-10005", "ENT", hash);
        }
        servicesFor(a);
        medicinesFor(a);
        if (!patients.existsByHospitalId(a.getId())) {
            patient(a, "Ramesh", "Shinde", Gender.MALE, LocalDate.of(1968, 3, 14), "9800000001", "Pune", "B+", "Penicillin", "Type 2 diabetes for 8 years");
            patient(a, "Sunita", "Pawar", Gender.FEMALE, LocalDate.of(1985, 7, 2), "9800000002", "Pune", "O+", null, null);
            patient(a, "Aarav", "Kulkarni", Gender.MALE, LocalDate.of(2019, 11, 20), "9800000003", "Pune", null, null, "Asthma");
            patient(a, "Priya", "Deshmukh", Gender.FEMALE, LocalDate.of(1992, 1, 9), "9800000004", "Pimpri", "A+", "Sulfa drugs", null);
            patient(a, "Vijay", "Jadhav", Gender.MALE, LocalDate.of(1955, 9, 30), "9800000005", "Pune", "AB+", null, "Hypertension");
            patient(a, "Anjali", "More", Gender.FEMALE, LocalDate.of(2001, 5, 17), "9800000006", "Hadapsar", null, null, null);
        }

        // Six weeks of past visits, so the owner dashboard has trends to show.
        history.fillPastDays(a);

        // The hospital side: inpatients on the bed board, lab reports and pharmacy stock.
        UserAccount nurse = user(a, "nurse@hospital-a.demo", "Rekha Pawar", Role.NURSE, hash);
        UserAccount labTech = user(a, "lab@hospital-a.demo", "Amol Kale", Role.LAB_TECH, hash);
        UserAccount pharmacist = user(a, "pharmacy@hospital-a.demo", "Nikhil Joshi", Role.PHARMACIST, hash);
        UserAccount cashier = user(a, "cashier@hospital-a.demo", "Sunil Deshmukh", Role.CASHIER, hash);
        ops.seed(a, nurse.getId(), labTech.getId(), pharmacist.getId(), cashier.getId());

        Hospital b = hospital("DHB", "Demo Hospital B", "Nashik", "4 Sample Lane, College Road, Nashik 422005", "0253-0000001");
        user(b, "admin@hospital-b.demo", "Vikram Shinde", Role.ADMIN, hash);
        departmentsFor(b, List.of("General Medicine", "Cardiology"));
        if (!doctors.existsByHospitalId(b.getId())) {
            doctor(b, "doctor@hospital-b.demo", "Dr. Amit Pawar", "MBBS, MD (Medicine)", "MMC-2009-20001", "General Medicine", hash);
        }
        servicesFor(b);
        medicinesFor(b);
        if (!patients.existsByHospitalId(b.getId())) {
            patient(b, "Ganesh", "Patil", Gender.MALE, LocalDate.of(1979, 4, 11), "9800000101", "Nashik", null, null, null);
        }
        log.info("Demo data ready (synthetic data only)");
    }

    private Hospital hospital(String code, String name, String city, String address, String phone) {
        Hospital h = hospitals.findByCode(code).orElseGet(() -> hospitals.save(new Hospital(code, name, city)));
        if (h.getAddress() == null) {
            h.setAddress(address);
            h.setPhone(phone);
        }
        return h;
    }

    private UserAccount user(Hospital h, String email, String name, Role role, String hash) {
        return users.findByEmailIgnoreCase(email)
                .orElseGet(() -> users.save(new UserAccount(h.getId(), email, hash, name, role)));
    }

    private void departmentsFor(Hospital h, List<String> names) {
        for (String name : names) {
            if (!departments.existsByHospitalIdAndNameIgnoreCase(h.getId(), name)) {
                departments.save(new Department(h.getId(), name));
            }
        }
    }

    private void doctor(Hospital h, String email, String name, String qualification, String registration,
                        String departmentName, String hash) {
        UserAccount account = user(h, email, name, Role.DOCTOR, hash);
        Map<String, UUID> deptIds = departments.findAllByHospitalIdOrderByNameAsc(h.getId()).stream()
                .collect(Collectors.toMap(Department::getName, Department::getId, (x, y) -> x));
        Doctor d = new Doctor(h.getId(), account.getId());
        d.setFullName(name);
        d.setDepartmentId(deptIds.get(departmentName));
        d.setQualification(qualification);
        d.setRegistrationNumber(registration);
        d.setFeeNew(new BigDecimal("500.00"));
        d.setFeeFollowUp(new BigDecimal("300.00"));
        d.setOpdDays(OPD_DAYS);
        d.setOpdTimings(OPD_TIMINGS);
        doctors.save(d);
    }

    private void servicesFor(Hospital h) {
        if (services.existsByHospitalId(h.getId())) {
            return;
        }
        Map<String, String> list = Map.of(
                "Dressing", "150.00",
                "Injection charge", "100.00",
                "ECG", "300.00",
                "Nebulization", "200.00",
                "Blood sugar (random)", "80.00",
                "Suturing", "500.00",
                "Plaster application", "800.00");
        list.forEach((name, price) -> services.save(new ServiceItem(h.getId(), name, new BigDecimal(price))));
    }

    private void medicinesFor(Hospital h) {
        if (medicines.existsByHospitalId(h.getId())) {
            return;
        }
        for (String row : DemoMedicines.LIST) {
            String[] parts = row.split("\\|", -1);
            medicines.save(new Medicine(h.getId(), parts[0], parts[1], parts[2].isBlank() ? null : parts[2]));
        }
    }

    private void patient(Hospital h, String first, String last, Gender gender, LocalDate dob, String phone,
                         String city, String bloodGroup, String allergies, String history) {
        String uhid = h.getCode() + "-" + String.format("%06d", counters.next(h.getId(), "UHID"));
        Patient p = new Patient(h.getId(), uhid, null);
        p.setFirstName(first);
        p.setLastName(last);
        p.setGender(gender);
        p.setDateOfBirth(dob);
        p.setPhone(phone);
        p.setCity(city);
        p.setBloodGroup(bloodGroup);
        p.setAllergies(allergies);
        p.setMedicalHistory(history);
        patients.save(p);
    }
}
