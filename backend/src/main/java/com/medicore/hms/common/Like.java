package com.medicore.hms.common;

/**
 * Search text for SQL LIKE: the user's % and _ are matched as plain characters (with ESCAPE '\' in the query),
 * so typing "%" does not list everything.
 */
public final class Like {

    private Like() {
    }

    public static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** "%text%" for a contains search, with the text escaped. */
    public static String contains(String text) {
        return "%" + escape(text) + "%";
    }
}
