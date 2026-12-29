package com.medicore.hms.patient;

import com.medicore.hms.common.BadRequestException;

import java.util.regex.Pattern;

/**
 * ABHA (Ayushman Bharat Health Account) number and address, as written on the patient's ABHA card. Checked for
 * shape only: confirming that a number really belongs to the patient needs the ABDM gateway, which needs the
 * hospital's own registration with the National Health Authority (HFR, HPR and sandbox keys). Nothing here calls ABDM.
 */
public final class Abha {

    /** 14 digits, with or without the dashes or spaces of XX-XXXX-XXXX-XXXX. Empty means "not given". */
    public static final String NUMBER_PATTERN = "^$|^\\s*[0-9]{2}[- ]?[0-9]{4}[- ]?[0-9]{4}[- ]?[0-9]{4}\\s*$";
    public static final String NUMBER_MESSAGE = "Enter the 14-digit ABHA number, like 91-1234-5678-9012";

    /**
     * name@abdm (or name@sbx in the ABDM sandbox). The name is 8 to 18 letters or digits, with at most one dot and
     * one underscore, not at the start or the end (the rule of the ABHA app). Empty means "not given".
     */
    public static final String ADDRESS_PATTERN = "^$|^\\s*(?i)[a-z0-9][a-z0-9._]{6,16}[a-z0-9]@(abdm|sbx)\\s*$";
    public static final String ADDRESS_MESSAGE = "Enter the ABHA address as on the card, like rameshpatil@abdm";

    private static final Pattern DIGITS = Pattern.compile("^[0-9]{14}$");

    private Abha() {
    }

    /** The number as 14 digits, or null when none was given. */
    public static String number(String value) {
        if (value == null || value.isBlank()) return null;
        String digits = value.replaceAll("[\\s-]", "");
        if (!DIGITS.matcher(digits).matches()) {
            throw new BadRequestException(NUMBER_MESSAGE);
        }
        return digits;
    }

    /** The address in lower case, or null when none was given. */
    public static String address(String value) {
        if (value == null || value.isBlank()) return null;
        String a = value.trim().toLowerCase();
        if (!a.matches(ADDRESS_PATTERN.replace("(?i)", ""))) {
            throw new BadRequestException(ADDRESS_MESSAGE);
        }
        String name = a.substring(0, a.indexOf('@'));
        if (name.chars().filter(c -> c == '.').count() > 1 || name.chars().filter(c -> c == '_').count() > 1
                || name.contains("._") || name.contains("_.")) {
            throw new BadRequestException("An ABHA address can have at most one dot and one underscore, not next to each other");
        }
        return a;
    }

    /** XX-XXXX-XXXX-XXXX for display and print. */
    public static String formatted(String digits) {
        if (digits == null || digits.length() != 14) return digits;
        return digits.substring(0, 2) + "-" + digits.substring(2, 6) + "-" + digits.substring(6, 10) + "-" + digits.substring(10);
    }

    /** The digits of a search text that is an ABHA number, or null when it is not one. */
    public static String searchNumber(String q) {
        if (q == null) return null;
        String digits = q.replaceAll("[\\s-]", "");
        return DIGITS.matcher(digits).matches() ? digits : null;
    }
}
