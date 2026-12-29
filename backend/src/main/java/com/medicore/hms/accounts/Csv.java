package com.medicore.hms.accounts;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A CSV file (also used by the Form F monthly report) that Excel opens as it should: UTF-8 with a byte-order mark (so ₹ and Marathi names show),
 * CRLF line ends, fields quoted when needed, and text that starts like a formula made harmless.
 */
public final class Csv {

    private final StringBuilder out = new StringBuilder("\uFEFF");

    public Csv(String... header) {
        row((Object[]) header);
    }

    public Csv row(Object... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) out.append(',');
            out.append(cell(cells[i]));
        }
        out.append("\r\n");
        return this;
    }

    public static String cell(Object value) {
        if (value == null) return "";
        if (value instanceof BigDecimal d) return d.setScale(Math.max(0, Math.min(2, d.scale())), RoundingMode.HALF_UP).toPlainString();
        if (value instanceof Number n) return n.toString();
        String s = value.toString();
        // A cell starting with = + - @ would run as a formula in Excel.
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s;
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    @Override
    public String toString() {
        return out.toString();
    }
}
