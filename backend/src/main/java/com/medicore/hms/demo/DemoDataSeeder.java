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
import org.springframework.beans.factory.annotation.Value;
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
 * Loads the client hospital (Patil Hospital, Chopda: public details only) and a second, fictional hospital
 * with staff, doctors, services, a medicine catalogue and sample patients (profile "demo" only). Each part is added only if missing, so it is safe to run on every start.
 * All data is synthetic. Never enable this profile where real patient data is stored.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements CommandLineRunner {

    /** Default shared password for every seeded account, for a demo on your own computer only. */
    public static final String DEMO_PASSWORD = "Demo@12345";

    private static final String OPD_DAYS = "Mon to Sat";
    private static final String OPD_TIMINGS = "10:00-14:00, 18:00-21:00";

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
    private final DemoOnlineBookings onlineBookings;
    private final DemoPatientMessaging patientMessaging;
    private final DemoMoney money;
    private final DemoClinical clinical;
    private final DemoRadiology radiology;
    private final DemoLegal legal;
    private final DemoWard ward;
    private final String demoPassword;
    /** Stores round: controlled-drug registers, consumables store, biomedical waste. */
    @org.springframework.beans.factory.annotation.Autowired
    private DemoStores stores;

    public DemoDataSeeder(HospitalRepository hospitals, UserAccountRepository users, DepartmentRepository departments,
                          DoctorRepository doctors, ServiceItemRepository services, MedicineRepository medicines,
                          PatientRepository patients, CounterService counters, PasswordEncoder passwordEncoder,
                          DemoHistory history, DemoHospitalOps ops, DemoOnlineBookings onlineBookings,
                          DemoPatientMessaging patientMessaging, DemoMoney money, DemoClinical clinical,
                          DemoRadiology radiology, DemoLegal legal, DemoWard ward,
                          @Value("${app.demo.password:" + DEMO_PASSWORD + "}") String demoPassword,
                          @Value("${app.cookie.secure:false}") boolean httpsServer) {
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
        this.onlineBookings = onlineBookings;
        this.patientMessaging = patientMessaging;
        this.money = money;
        this.clinical = clinical;
        this.radiology = radiology;
        this.legal = legal;
        this.ward = ward;
        // A server on the internet sets its own password (DEMO_PASSWORD); the default is public in the README.
        if (demoPassword == null || demoPassword.length() < 8) {
            throw new IllegalStateException("app.demo.password must be at least 8 characters");
        }
        // A server reached over HTTPS is on a network others use: never with the password printed in the README.
        if (httpsServer && DEMO_PASSWORD.equals(demoPassword)) {
            throw new IllegalStateException("Set DEMO_PASSWORD to your own password on a server; the default one is public.");
        }
        this.demoPassword = demoPassword;
    }

    @Override
    @Transactional
    public void run(String... args) {
        String hash = passwordEncoder.encode(demoPassword);

        // The client hospital. Name, address, phone, departments and doctors are from its public website
        // (patilhospital.org). Staff accounts, patients and every clinical record are synthetic.
        Hospital a = hospital("PHC", "Patil Hospital Multispeciality & Critical Care (ICU) Centre", "Chopda",
                "81-110, Narayan Wadi, College Road, Chopda, Dist. Jalgaon, Maharashtra 425107", "02586-202022");
        user(a, "admin@patilhospital.demo", "Asha Kulkarni", Role.ADMIN, hash);
        user(a, "reception@patilhospital.demo", "Rohan Mahajan", Role.RECEPTIONIST, hash);
        user(a, "cashier@patilhospital.demo", "Sunil Chaudhari", Role.CASHIER, hash);
        departmentsFor(a, List.of("General Medicine", "Obstetrics & Gynaecology", "Orthopaedics", "Paediatrics",
                "General Surgery", "ENT", "Ophthalmology", "Casualty & Emergency"));
        if (!doctors.existsByHospitalId(a.getId())) {
            // In-house team. Registration numbers are left blank: the hospital fills in the real ones.
            doctor(a, "doctor@patilhospital.demo", "Dr. Sharad Patil", "MBBS, MD (Medicine), PGPC", "General Medicine", "300", "200", OPD_DAYS, OPD_TIMINGS, hash);
            doctor(a, "dr.pratibha@patilhospital.demo", "Dr. Pratibha Patil", "MBBS, DGO", "Obstetrics & Gynaecology", "300", "200", OPD_DAYS, OPD_TIMINGS, hash);
            doctor(a, "dr.bharat@patilhospital.demo", "Dr. Bharat Patil", "MBBS, D.Ortho", "Orthopaedics", "300", "200", OPD_DAYS, OPD_TIMINGS, hash);
            doctor(a, "dr.prafulla@patilhospital.demo", "Dr. Prafulla Patil", "BAMS, DCH", "Paediatrics", "250", "150", OPD_DAYS, OPD_TIMINGS, hash);
            doctor(a, "dr.chandrakant@patilhospital.demo", "Dr. Chandrakant Barela", "MBBS", "Casualty & Emergency", "200", "150", "All days", "24 hours", hash);
            doctor(a, "dr.sharvari@patilhospital.demo", "Dr. Sharvari Patil", "BAMS", "Casualty & Emergency", "200", "150", "All days", "24 hours", hash);
            // Visiting panel.
            doctor(a, "dr.somani@patilhospital.demo", "Dr. Bhushan Somani", "MBBS, MS, FMAS, DMAS", "General Surgery", "500", "300", "Visiting", "By appointment", hash);
            doctor(a, "dr.rajule@patilhospital.demo", "Dr. Rajesh Rajule", "MBBS, MS (Ortho), Fellowship in Joint Replacement & Arthroscopy", "Orthopaedics", "500", "300", "Visiting", "By appointment", hash);
        }
        servicesFor(a);
        medicinesFor(a);
        if (!patients.existsByHospitalId(a.getId())) {
            patient(a, "Ramesh", "Shinde", Gender.MALE, LocalDate.of(1968, 3, 14), "9800000001", "Chopda", "B+", "Penicillin", "Type 2 diabetes for 8 years");
            patient(a, "Sunita", "Pawar", Gender.FEMALE, LocalDate.of(1985, 7, 2), "9800000002", "Adavad", "O+", null, null);
            patient(a, "Aarav", "Mahajan", Gender.MALE, LocalDate.of(2019, 11, 20), "9800000003", "Chopda", null, null, "Asthma");
            patient(a, "Priya", "Chaudhari", Gender.FEMALE, LocalDate.of(1992, 1, 9), "9800000004", "Dhanora", "A+", "Sulfa drugs", null);
            patient(a, "Vijay", "Sonawane", Gender.MALE, LocalDate.of(1955, 9, 30), "9800000005", "Yawal", "AB+", null, "Hypertension");
            patient(a, "Anjali", "Borse", Gender.FEMALE, LocalDate.of(2001, 5, 17), "9800000006", "Chopda", null, null, null);
        }

        // About three months of past visits, so the owner dashboard has trends to show.
        history.fillPastDays(a);

        // The hospital side: inpatients on the bed board, lab reports and pharmacy stock.
        UserAccount nurse = user(a, "nurse@patilhospital.demo", "Rekha Patil", Role.NURSE, hash);
        UserAccount labTech = user(a, "lab@patilhospital.demo", "Amol Wagh", Role.LAB_TECH, hash);
        UserAccount pharmacist = user(a, "pharmacy@patilhospital.demo", "Nikhil Bari", Role.PHARMACIST, hash);
        UserAccount cashier = user(a, "cashier@patilhospital.demo", "Sunil Chaudhari", Role.CASHIER, hash);
        ops.seed(a, nurse.getId(), labTech.getId(), pharmacist.getId(), cashier.getId());
        onlineBookings.seed(a);
        patientMessaging.seed(a);
        // Before the cash days are closed, so the walk-in imaging payments are in their totals.
        radiology.seed(a);
        money.seed(a);
        clinical.seed(a);
        legal.seed(a);
        ward.seed(a, hash);
        stores.seed(a);

        Hospital b = hospital("DHB", "Demo Hospital B", "Nashik", "4 Sample Lane, College Road, Nashik 422005", "0253-0000001");
        user(b, "admin@hospital-b.demo", "Vikram Shinde", Role.ADMIN, hash);
        departmentsFor(b, List.of("General Medicine", "Cardiology"));
        if (!doctors.existsByHospitalId(b.getId())) {
            doctor(b, "doctor@hospital-b.demo", "Dr. Amit Pawar", "MBBS, MD (Medicine)", "General Medicine", "500", "300", OPD_DAYS, OPD_TIMINGS, hash);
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

    private void doctor(Hospital h, String email, String name, String qualification, String departmentName,
                        String feeNew, String feeFollowUp, String opdDays, String opdTimings, String hash) {
        UserAccount account = user(h, email, name, Role.DOCTOR, hash);
        Map<String, UUID> deptIds = departments.findAllByHospitalIdOrderByNameAsc(h.getId()).stream()
                .collect(Collectors.toMap(Department::getName, Department::getId, (x, y) -> x));
        Doctor d = new Doctor(h.getId(), account.getId());
        d.setFullName(name);
        d.setDepartmentId(deptIds.get(departmentName));
        d.setQualification(qualification);
        d.setFeeNew(new BigDecimal(feeNew));
        d.setFeeFollowUp(new BigDecimal(feeFollowUp));
        d.setOpdDays(opdDays);
        d.setOpdTimings(opdTimings);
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
                "Plaster application", "800.00",
                "Sonography (USG)", "800.00",
                "X-ray (single view)", "400.00",
                "Physiotherapy session", "300.00");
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
