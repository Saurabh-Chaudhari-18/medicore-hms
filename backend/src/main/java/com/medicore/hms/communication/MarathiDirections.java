package com.medicore.hms.communication;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the doctor's shorthand on a prescription line (dose "1 tablet", frequency "1-0-1" or "BD",
 * duration "5 days", instructions "After food") into plain Marathi for patients, such as
 * "सकाळी १ गोळी, रात्री १ गोळी · जेवणानंतर · ५ दिवस".
 *
 * Doctors type these fields freely, so only the common patterns are translated. A part that is not
 * recognised is left in English exactly as the doctor wrote it, never guessed.
 *
 * The wording was written for ordinary rural patients; a native Marathi speaker at the hospital should
 * read it once before it is used with patients.
 */
public final class MarathiDirections {

    private MarathiDirections() {
    }

    /** One prescription line in Marathi; {@code complete} is false when some part was left in English. */
    public record Line(String text, boolean complete) {
    }

    private static final char[] DIGITS = {'०', '१', '२', '३', '४', '५', '६', '७', '८', '९'};

    /** 0-9 as Devanagari digits ("12" → "१२"); everything else unchanged. */
    public static String digits(String s) {
        if (s == null) return null;
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            out.append(c >= '0' && c <= '9' ? DIGITS[c - '0'] : c);
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ dates and times

    private static final Map<DayOfWeek, String> WEEKDAYS = Map.of(
            DayOfWeek.MONDAY, "सोमवार", DayOfWeek.TUESDAY, "मंगळवार", DayOfWeek.WEDNESDAY, "बुधवार",
            DayOfWeek.THURSDAY, "गुरुवार", DayOfWeek.FRIDAY, "शुक्रवार", DayOfWeek.SATURDAY, "शनिवार",
            DayOfWeek.SUNDAY, "रविवार");

    private static final Map<DayOfWeek, String> WEEKDAYS_EN = Map.of(
            DayOfWeek.MONDAY, "Monday", DayOfWeek.TUESDAY, "Tuesday", DayOfWeek.WEDNESDAY, "Wednesday",
            DayOfWeek.THURSDAY, "Thursday", DayOfWeek.FRIDAY, "Friday", DayOfWeek.SATURDAY, "Saturday",
            DayOfWeek.SUNDAY, "Sunday");

    /** "२५-१२-२०२६ (शुक्रवार)" or "25-12-2026 (Friday)". */
    public static String date(LocalDate d, String language) {
        if (d == null) return "";
        String dmy = String.format("%02d-%02d-%04d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
        return "mr".equals(language)
                ? digits(dmy) + " (" + WEEKDAYS.get(d.getDayOfWeek()) + ")"
                : dmy + " (" + WEEKDAYS_EN.get(d.getDayOfWeek()) + ")";
    }

    /** "सकाळी १०:३०", "संध्याकाळी ६:१५" or "10:30 am", "6:15 pm". */
    public static String time(LocalTime t, String language) {
        if (t == null) return "";
        int hour12 = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
        String hm = hour12 + ":" + String.format("%02d", t.getMinute());
        if (!"mr".equals(language)) {
            return hm + (t.getHour() < 12 ? " am" : " pm");
        }
        String part = t.getHour() < 12 ? "सकाळी" : t.getHour() < 16 ? "दुपारी" : t.getHour() < 20 ? "संध्याकाळी" : "रात्री";
        return part + " " + digits(hm);
    }

    // ------------------------------------------------------------------ one prescription line

    /** The whole line: dose with frequency, then instructions, then duration, joined by " · ". */
    public static Line line(String medicineName, String dose, String frequency, String duration, String instructions) {
        List<String> parts = new ArrayList<>();
        boolean complete = true;
        String freq = blank(frequency) ? null : frequency.trim();
        String doseText = blank(dose) ? null : dose.trim();

        // "0-0-1" with "At bedtime" reads best as one phrase: "रात्री झोपताना १ गोळी".
        String merged = timedDose(medicineName, doseText, freq, instructions);
        if (merged != null) {
            parts.add(merged);
            instructions = null;
        } else if (freq != null || doseText != null) {
            String when = doseAndFrequency(medicineName, doseText, freq);
            if (when == null) {
                complete = false;
                parts.add(String.join(" ", nonBlank(doseText, freq)));
            } else {
                parts.add(when);
            }
        }
        if (!blank(instructions)) {
            String mr = instructions(instructions);
            if (mr == null) {
                complete = false;
                parts.add(instructions.trim());
            } else {
                parts.add(mr);
            }
        }
        if (!blank(duration)) {
            String mr = duration(duration);
            if (mr == null) {
                complete = false;
                parts.add(duration.trim());
            } else {
                parts.add(mr);
            }
        }
        return new Line(String.join(" · ", parts), complete);
    }

    // ------------------------------------------------------------------ dose and frequency

    /** What one dose is: an amount and a unit ("१ गोळी", "५ मिली"), or an action ("लावा"). */
    private record Dose(Double amount, String unit, String action) {
    }

    private static final Pattern AMOUNT = Pattern.compile(
            "^(\\d+(?:\\.\\d+)?|½|1/2|¼|1/4|¾|3/4)\\s*(.*)$", Pattern.CASE_INSENSITIVE);

    private static final Map<String, String> UNITS = new LinkedHashMap<>();
    static {
        UNITS.put("tablets?|tabs?|tab\\.", "गोळी");
        UNITS.put("capsules?|caps?|cap\\.", "कॅप्सूल");
        UNITS.put("ml|mls|millilit(?:re|er)s?", "मिली");
        UNITS.put("drops?|gtts?", "थेंब");
        UNITS.put("sachets?|packets?", "पुडी");
        UNITS.put("puffs?", "पफ");
        UNITS.put("teaspoons?|tsp|spoons?", "चमचा");
        UNITS.put("units?|iu", "युनिट");
        UNITS.put("mg", "मि.ग्रॅ.");
    }

    private static final Map<String, String> ACTIONS = new LinkedHashMap<>();
    static {
        ACTIONS.put("apply( locally| thinly| on the affected area| on affected area)?", "लावा");
        ACTIONS.put("local application", "लावा");
        ACTIONS.put("gargle", "गुळण्या करा");
        ACTIONS.put("inhale|inhalation", "वाफ / श्वासाने घ्या");
        ACTIONS.put("nebuli[sz]e|nebuli[sz]ation", "नेब्युलायझर द्या");
        ACTIONS.put("as directed", "सांगितल्याप्रमाणे घ्या");
    }

    private static Dose parseDose(String medicineName, String dose) {
        if (dose == null) {
            String unit = unitFromName(medicineName);
            return unit == null ? null : new Dose(null, unit, null);
        }
        String d = dose.trim().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> a : ACTIONS.entrySet()) {
            if (d.matches(a.getKey())) return new Dose(null, null, a.getValue());
        }
        Matcher m = AMOUNT.matcher(d);
        if (!m.matches()) return null;
        double amount = switch (m.group(1)) {
            case "½", "1/2" -> 0.5;
            case "¼", "1/4" -> 0.25;
            case "¾", "3/4" -> 0.75;
            default -> Double.parseDouble(m.group(1));
        };
        String rest = m.group(2).trim();
        // "1 sachet in 1 litre water": keep the first unit, the rest is the instruction.
        String unitWord = rest.split("\\s+")[0];
        if (unitWord.isEmpty()) {
            String unit = unitFromName(medicineName);
            return unit == null ? null : new Dose(amount, unit, null);
        }
        for (Map.Entry<String, String> u : UNITS.entrySet()) {
            if (unitWord.matches(u.getKey())) {
                String extra = rest.substring(unitWord.length()).trim();
                if (!extra.isEmpty() && !extra.matches("(?i)in 1 (litre|liter) (of )?water")) {
                    return null;
                }
                return new Dose(amount, u.getValue() + (extra.isEmpty() ? "" : " (१ लिटर पाण्यात)"), null);
            }
        }
        return null;
    }

    /** The unit from the medicine's form when the dose field is empty: "Paracetamol 650 mg Tablet" → गोळी. */
    private static String unitFromName(String name) {
        if (name == null) return null;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.matches(".*\\b(tablet|tab)\\b.*")) return "गोळी";
        if (n.matches(".*\\b(capsule|cap)\\b.*")) return "कॅप्सूल";
        return null;
    }

    /** Morning / afternoon / evening / night, for "1-0-1" (three parts) or "1-1-1-1" (four). */
    private static final String[] THREE = {"सकाळी", "दुपारी", "रात्री"};
    private static final String[] FOUR = {"सकाळी", "दुपारी", "संध्याकाळी", "रात्री"};

    private static final Pattern SLOTS = Pattern.compile("^(\\d+(?:\\.\\d+)?|½|1/2)(\\s*-\\s*(\\d+(?:\\.\\d+)?|½|1/2)){2,3}$");

    /** Named frequencies: the Marathi words, and how many times a day (0 = not every day). */
    private record Named(String words, String[] times) {
    }

    private static final Map<String, Named> NAMED = new LinkedHashMap<>();
    static {
        NAMED.put("od|qd|once daily|once a day|1 time a day|daily", new Named("दिवसातून एकदा", null));
        NAMED.put("bd|bid|twice daily|twice a day|2 times a day", new Named("दिवसातून दोन वेळा", new String[]{"सकाळी", "रात्री"}));
        NAMED.put("tds|tid|thrice daily|three times a day|3 times a day", new Named("दिवसातून तीन वेळा", THREE));
        NAMED.put("qid|qds|four times a day|4 times a day", new Named("दिवसातून चार वेळा", FOUR));
        NAMED.put("hs|at bedtime|bedtime|at night|night", new Named("रात्री झोपताना", null));
        NAMED.put("sos|prn|as needed|when needed|if needed|when required", new Named("गरज असेल तेव्हाच", null));
        NAMED.put("stat|immediately", new Named("लगेच एकदा", null));
        NAMED.put("om|in the morning|morning", new Named("सकाळी", null));
        NAMED.put("once a week|once weekly|weekly", new Named("आठवड्यातून एकदा", null));
        NAMED.put("alternate days?|on alternate days|every other day", new Named("एक दिवस आड", null));
    }

    static String doseAndFrequency(String medicineName, String dose, String frequency) {
        Dose d = parseDose(medicineName, dose);
        if (dose != null && d == null) {
            return null;
        }
        if (frequency == null) {
            return d == null ? null : amountText(d, 1);
        }
        String f = frequency.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (SLOTS.matcher(f.replace(" ", "")).matches()) {
            String[] parts = f.replace(" ", "").split("-");
            String[] names = parts.length == 3 ? THREE : FOUR;
            List<String> times = new ArrayList<>();
            List<String> out = new ArrayList<>();
            for (int i = 0; i < parts.length; i++) {
                double n = parts[i].equals("½") || parts[i].equals("1/2") ? 0.5 : Double.parseDouble(parts[i]);
                if (n == 0) continue;
                times.add(names[i]);
                if (d != null && d.action() == null) out.add(names[i] + " " + slotText(d, n));
            }
            if (times.isEmpty()) return null;
            if (d == null) return joinTimes(times);
            if (d.action() != null) return joinTimes(times) + " " + d.action();
            return String.join(", ", out);
        }
        for (Map.Entry<String, Named> e : NAMED.entrySet()) {
            if (f.matches(e.getKey())) {
                Named named = e.getValue();
                if (d == null) return named.words();
                // "BD" with "1 tablet": spelt out per time of day, as patients follow it best.
                if (named.times() != null && d.action() == null) {
                    List<String> out = new ArrayList<>();
                    for (String t : named.times()) out.add(t + " " + amountText(d, 1));
                    return String.join(", ", out);
                }
                return named.words() + " " + amountText(d, 1);
            }
        }
        return null;
    }

    /**
     * The amount for one time of day. With a tablet or capsule the number in "1-0-1" is the count;
     * with a measured dose ("5 ml") a 1 means "one dose".
     */
    private static String slotText(Dose d, double n) {
        if (d.amount() == null) return number(n) + " " + unit(d.unit(), n);
        boolean counted = d.unit().startsWith("गोळी") || d.unit().startsWith("कॅप्सूल");
        double amount = counted && d.amount() == 1 ? n : d.amount() * n;
        return number(amount) + " " + unit(d.unit(), amount);
    }

    private static String amountText(Dose d, double times) {
        if (d.action() != null) return d.action();
        double amount = d.amount() == null ? times : d.amount() * times;
        return number(amount) + " " + unit(d.unit(), amount);
    }

    /** Plural where Marathi changes the word: २ गोळ्या, २ पुड्या, २ चमचे. */
    private static String unit(String unit, double amount) {
        if (amount <= 1.5) return unit;
        return unit.replaceFirst("^गोळी", "गोळ्या").replaceFirst("^पुडी", "पुड्या").replaceFirst("^चमचा", "चमचे");
    }

    /** "सकाळी व रात्री", "सकाळी, दुपारी व रात्री". */
    private static String joinTimes(List<String> times) {
        if (times.size() == 1) return times.get(0);
        return String.join(", ", times.subList(0, times.size() - 1)) + " व " + times.get(times.size() - 1);
    }

    private static String number(double n) {
        if (n == 0.5) return "अर्धी";
        if (n == 0.25) return "पाव";
        if (n == 1.5) return "दीड";
        if (n == Math.rint(n)) return digits(String.valueOf((long) n));
        return digits(String.valueOf(n));
    }

    /** Instructions that name one time of day: 0 morning, 1 afternoon, 2 night (in a three-part pattern). */
    private static final Map<String, Integer> TIMED = Map.of(
            "at bedtime", 2, "bedtime", 2, "before breakfast", 0, "after breakfast", 0,
            "before lunch", 1, "after lunch", 1, "before dinner", 2, "after dinner", 2);

    private static String timedDose(String medicineName, String dose, String frequency, String instructions) {
        if (frequency == null || blank(instructions)) return null;
        Integer slot = TIMED.get(instructions.trim().toLowerCase(Locale.ROOT).replaceAll("[.]+$", ""));
        if (slot == null) return null;
        String f = frequency.toLowerCase(Locale.ROOT).replace(" ", "");
        double n;
        if (f.equals("hs") && slot == 2) {
            n = 1;
        } else if (SLOTS.matcher(f).matches()) {
            String[] parts = f.split("-");
            if (parts.length != 3) return null;
            int active = -1;
            for (int i = 0; i < 3; i++) {
                if (!parts[i].equals("0")) {
                    if (active >= 0) return null;
                    active = i;
                }
            }
            if (active != slot) return null;
            n = parts[active].equals("½") || parts[active].equals("1/2") ? 0.5 : Double.parseDouble(parts[active]);
        } else {
            return null;
        }
        Dose d = parseDose(medicineName, dose);
        if (d == null || d.action() != null) return null;
        return instructions(instructions) + " " + slotText(d, n);
    }

    // ------------------------------------------------------------------ instructions

    private static final Map<String, String> INSTRUCTIONS = new LinkedHashMap<>();
    static {
        INSTRUCTIONS.put("after (food|meals?|eating)|pc", "जेवणानंतर");
        INSTRUCTIONS.put("before (food|meals?|eating)|ac", "जेवणाआधी");
        INSTRUCTIONS.put("with (food|meals?)", "जेवणासोबत");
        INSTRUCTIONS.put("before breakfast", "सकाळी नाश्त्याआधी");
        INSTRUCTIONS.put("after breakfast", "सकाळी नाश्त्यानंतर");
        INSTRUCTIONS.put("after lunch", "दुपारच्या जेवणानंतर");
        INSTRUCTIONS.put("before lunch", "दुपारच्या जेवणाआधी");
        INSTRUCTIONS.put("after dinner", "रात्रीच्या जेवणानंतर");
        INSTRUCTIONS.put("before dinner", "रात्रीच्या जेवणाआधी");
        INSTRUCTIONS.put("(on an? )?empty stomach", "उपाशीपोटी");
        INSTRUCTIONS.put("at bedtime|bedtime|at night before sleep", "रात्री झोपताना");
        INSTRUCTIONS.put("same time (every day|daily)", "रोज एकाच वेळी");
        INSTRUCTIONS.put("with (plenty of )?water", "भरपूर पाण्यासोबत");
        INSTRUCTIONS.put("with milk", "दुधासोबत");
        INSTRUCTIONS.put("(for|if) pain|in case of pain", "दुखत असल्यास");
        INSTRUCTIONS.put("(for|if) fever|in case of fever", "ताप असल्यास");
        INSTRUCTIONS.put("if fever above (\\d+) ?(f|°f)", "ताप $1°F पेक्षा जास्त असल्यास");
        INSTRUCTIONS.put("(for|if) vomiting|in case of vomiting", "उलटी होत असल्यास");
        INSTRUCTIONS.put("(for|if) loose motions?", "जुलाब होत असल्यास");
        INSTRUCTIONS.put("(for|if) cough", "खोकला असल्यास");
        INSTRUCTIONS.put("(for|if) acidity", "ॲसिडिटी असल्यास");
        INSTRUCTIONS.put("sip through the day|sip slowly through the day", "दिवसभर थोडे थोडे प्या");
        INSTRUCTIONS.put("massage gently", "हलक्या हाताने चोळा");
        INSTRUCTIONS.put("apply (locally|thinly)", "पातळ थर लावा");
        INSTRUCTIONS.put("do not chew|swallow whole", "चावू नका, पूर्ण गिळा");
        INSTRUCTIONS.put("chew", "चावून खा");
        INSTRUCTIONS.put("shake well( before use)?", "वापरण्याआधी बाटली चांगली हलवा");
        INSTRUCTIONS.put("dissolve in water", "पाण्यात विरघळवून घ्या");
        INSTRUCTIONS.put("complete the course", "औषधांचा पूर्ण कोर्स करा");
        INSTRUCTIONS.put("avoid alcohol", "दारू टाळा");
    }

    static String instructions(String text) {
        if (blank(text)) return null;
        List<String> out = new ArrayList<>();
        // "After food, at bedtime" → each part on its own.
        for (String part : text.trim().split("\\s*[,;]\\s*|\\s+and\\s+")) {
            String p = part.trim().toLowerCase(Locale.ROOT).replaceAll("[.]+$", "").replaceAll("\\s+", " ");
            if (p.isEmpty()) continue;
            String found = null;
            for (Map.Entry<String, String> e : INSTRUCTIONS.entrySet()) {
                if (p.matches(e.getKey())) {
                    found = digits(p.replaceAll(e.getKey(), e.getValue()));
                    break;
                }
            }
            if (found == null) return null;
            out.add(found);
        }
        return out.isEmpty() ? null : String.join(", ", out);
    }

    // ------------------------------------------------------------------ duration

    private static final Pattern DURATION = Pattern.compile(
            "^(?:for\\s+|x\\s*)?(\\d+)\\s*(days?|d|weeks?|wks?|w|months?|mths?|m)$", Pattern.CASE_INSENSITIVE);

    static String duration(String text) {
        if (blank(text)) return null;
        String t = text.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replaceAll("[.]+$", "");
        switch (t) {
            case "continue", "to continue", "continue as before", "long term", "lifelong", "regular" -> {
                return "डॉक्टर सांगेपर्यंत रोज चालू ठेवा";
            }
            case "till next visit", "until next visit", "till review", "till follow-up", "till follow up" -> {
                return "पुढच्या तपासणीपर्यंत";
            }
            case "1 day", "one day", "single dose", "once" -> {
                return "फक्त १ दिवस";
            }
            default -> {
            }
        }
        Matcher m = DURATION.matcher(t);
        if (!m.matches()) return null;
        int n = Integer.parseInt(m.group(1));
        String unit = m.group(2).toLowerCase(Locale.ROOT);
        String word;
        if (unit.startsWith("d")) {
            word = "दिवस";
        } else if (unit.startsWith("w")) {
            word = n == 1 ? "आठवडा" : "आठवडे";
        } else {
            word = n == 1 ? "महिना" : "महिने";
        }
        return digits(String.valueOf(n)) + " " + word;
    }

    // ------------------------------------------------------------------ helpers

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static List<String> nonBlank(String... values) {
        List<String> out = new ArrayList<>();
        for (String v : values) if (!blank(v)) out.add(v.trim());
        return out;
    }

    // ------------------------------------------------------------------ English for WhatsApp

    /** The same line in plain English for an English-reading patient: "1 tablet, 1-0-1 · After food · 5 days". */
    public static String english(String dose, String frequency, String duration, String instructions) {
        List<String> parts = new ArrayList<>();
        String freq = blank(frequency) ? null : englishFrequency(frequency.trim());
        List<String> first = nonBlank(dose, freq);
        if (!first.isEmpty()) parts.add(String.join(", ", first));
        if (!blank(instructions)) parts.add(instructions.trim());
        if (!blank(duration)) parts.add(duration.trim());
        return String.join(" · ", parts);
    }

    private static String englishFrequency(String f) {
        String l = f.toLowerCase(Locale.ROOT).replace(" ", "");
        if (SLOTS.matcher(l).matches()) {
            String[] parts = l.split("-");
            String[] names = parts.length == 3
                    ? new String[]{"morning", "afternoon", "night"}
                    : new String[]{"morning", "afternoon", "evening", "night"};
            List<String> out = new ArrayList<>();
            for (int i = 0; i < parts.length; i++) {
                if (!parts[i].equals("0")) out.add(names[i]);
            }
            return out.isEmpty() ? f : f + " (" + String.join(", ", out) + ")";
        }
        return switch (l) {
            case "od" -> "once a day";
            case "bd", "bid" -> "twice a day";
            case "tds", "tid" -> "three times a day";
            case "qid" -> "four times a day";
            case "hs" -> "at bedtime";
            case "sos", "prn" -> "only when needed";
            default -> f;
        };
    }
}
