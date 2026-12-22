package com.medicore.hms.scheduling;

/**
 * BOOKED (scheduled, not arrived) -> WAITING (checked in, has a token) -> IN_CONSULTATION -> COMPLETED.
 * BOOKED or WAITING can be CANCELLED.
 */
public enum AppointmentStatus {
    BOOKED,
    WAITING,
    IN_CONSULTATION,
    COMPLETED,
    CANCELLED
}
