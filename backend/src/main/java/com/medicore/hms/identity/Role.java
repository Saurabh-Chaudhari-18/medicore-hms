package com.medicore.hms.identity;

/** Staff roles. Each maps to a Spring Security authority "ROLE_<name>". */
public enum Role {
    ADMIN,
    RECEPTIONIST,
    DOCTOR,
    CASHIER,
    NURSE,
    LAB_TECH,
    PHARMACIST
}
