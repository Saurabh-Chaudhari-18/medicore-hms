package com.medicore.hms.demo;

import com.medicore.hms.facility.Department;
import com.medicore.hms.facility.DepartmentRepository;
import com.medicore.hms.identity.Role;
import com.medicore.hms.identity.UserAccount;
import com.medicore.hms.identity.UserAccountRepository;
import com.medicore.hms.tenant.Hospital;
import com.medicore.hms.tenant.HospitalRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Loads two fictional hospitals with demo staff on first start (profile "demo" only).
 * All data is synthetic. Never enable this profile where real patient data is stored.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements CommandLineRunner {

    /** Shared demo password for every seeded account. Demo use only. */
    public static final String DEMO_PASSWORD = "Demo@12345";

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final HospitalRepository hospitals;
    private final UserAccountRepository users;
    private final DepartmentRepository departments;
    private final PasswordEncoder passwordEncoder;

    public DemoDataSeeder(HospitalRepository hospitals, UserAccountRepository users,
                          DepartmentRepository departments, PasswordEncoder passwordEncoder) {
        this.hospitals = hospitals;
        this.users = users;
        this.departments = departments;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (hospitals.count() > 0) {
            return;
        }
        String hash = passwordEncoder.encode(DEMO_PASSWORD);

        Hospital a = hospitals.save(new Hospital("DHA", "Demo Hospital A", "Pune"));
        users.save(new UserAccount(a.getId(), "admin@hospital-a.demo", hash, "Asha Kulkarni", Role.ADMIN));
        users.save(new UserAccount(a.getId(), "reception@hospital-a.demo", hash, "Rohan Patil", Role.RECEPTIONIST));
        users.save(new UserAccount(a.getId(), "doctor@hospital-a.demo", hash, "Dr. Meera Joshi", Role.DOCTOR));
        users.save(new UserAccount(a.getId(), "cashier@hospital-a.demo", hash, "Sunil Deshmukh", Role.CASHIER));
        for (String name : List.of("General Medicine", "Paediatrics", "Orthopaedics", "Gynaecology", "ENT")) {
            departments.save(new Department(a.getId(), name));
        }

        Hospital b = hospitals.save(new Hospital("DHB", "Demo Hospital B", "Nashik"));
        users.save(new UserAccount(b.getId(), "admin@hospital-b.demo", hash, "Vikram Shinde", Role.ADMIN));
        for (String name : List.of("General Medicine", "Cardiology")) {
            departments.save(new Department(b.getId(), name));
        }

        log.info("Demo data loaded: 2 hospitals, 5 staff accounts (synthetic data only)");
    }
}
