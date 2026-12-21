package com.medicore.hms.identity;

/** Staff roles in the MVP. Each maps to a Spring Security authority "ROLE_<name>". */
public enum Role {
    ADMIN,
    RECEPTIONIST,
    DOCTOR,
    CASHIER
}
