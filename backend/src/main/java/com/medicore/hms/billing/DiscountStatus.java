package com.medicore.hms.billing;

/** A cashier's discount above 10% of the bill waits for admin approval (PENDING). */
public enum DiscountStatus {
    NONE,
    PENDING,
    APPROVED,
    REJECTED
}
