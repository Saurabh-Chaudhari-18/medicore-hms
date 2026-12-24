package com.medicore.hms.identity;

import com.medicore.hms.common.BadRequestException;

/** Minimum password rule for staff accounts. */
public final class PasswordPolicy {

    private PasswordPolicy() {
    }

    /** Passwords people pick first; refused even though they meet the length rule. */
    private static final java.util.Set<String> COMMON = java.util.Set.of(
            "password1", "password12", "password123", "password@123", "passw0rd", "admin123", "admin@123", "welcome1",
            "welcome123", "welcome@123", "hospital1", "hospital123", "hospital@123", "qwerty123", "abc12345", "abcd1234",
            "12345678a", "1q2w3e4r", "india123", "india@123", "doctor123", "doctor@123", "nurse123", "medicore1",
            "medicore123", "patil123", "test1234", "iloveyou1", "changeme1");

    /** bcrypt only uses the first 72 bytes; longer passwords are refused rather than silently cut. */
    public static boolean tooLong(String password) {
        return password != null && password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72;
    }

    public static void check(String password) {
        if (tooLong(password)) {
            throw new BadRequestException("Password is too long. Use at most 72 characters.");
        }
        if (password != null && COMMON.contains(password.toLowerCase())) {
            throw new BadRequestException("This password is too easy to guess. Choose another one.");
        }
        if (password == null || password.length() < 8
                || !password.chars().anyMatch(Character::isLetter)
                || !password.chars().anyMatch(Character::isDigit)) {
            throw new BadRequestException("Password must be at least 8 characters and include a letter and a number");
        }
    }
}
