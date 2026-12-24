package com.medicore.hms.claims;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Who pays for a stay, with the names staff use for them. */
public final class Payers {

    public static final String SELF = "SELF";
    public static final String PMJAY = "PMJAY";
    public static final String MJPJAY = "MJPJAY";
    public static final String INSURANCE = "INSURANCE";
    public static final String CORPORATE = "CORPORATE";

    public static final List<String> ALL = List.of(SELF, PMJAY, MJPJAY, INSURANCE, CORPORATE);

    /** Government schemes are cashless: the patient pays nothing for treatment the package covers. */
    public static final Set<String> SCHEMES = Set.of(PMJAY, MJPJAY);

    public static final Map<String, String> LABEL = Map.of(
            SELF, "Self pay",
            PMJAY, "Ayushman Bharat (PM-JAY)",
            MJPJAY, "MJPJAY (Maharashtra)",
            INSURANCE, "Private insurance / TPA",
            CORPORATE, "Corporate");

    private Payers() {
    }

    public static boolean isScheme(String payerType) {
        return SCHEMES.contains(payerType);
    }

    public static String label(String payerType) {
        return LABEL.getOrDefault(payerType, payerType);
    }
}
