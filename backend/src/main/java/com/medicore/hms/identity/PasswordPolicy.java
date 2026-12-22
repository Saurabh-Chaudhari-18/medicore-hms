package com.medicore.hms.identity;

import com.medicore.hms.common.BadRequestException;

/** Minimum password rule for staff accounts. */
public final class PasswordPolicy {

    private PasswordPolicy() {
    }

    public static void check(String password) {
        if (password == null || password.length() < 8
                || !password.chars().anyMatch(Character::isLetter)
                || !password.chars().anyMatch(Character::isDigit)) {
            throw new BadRequestException("Password must be at least 8 characters and include a letter and a number");
        }
    }
}
