import java.util.regex.*;
/** Times every regular expression in the backend on long adversarial strings. Run: java RegexBench.java */
public class RegexBench {
    static void t(String name, Runnable r) {
        long s = System.nanoTime(); r.run();
        System.out.printf("%-60s %8.1f ms%n", name, (System.nanoTime() - s) / 1e6);
    }
    public static void main(String[] a) {
        Pattern RANGE = Pattern.compile("([01]?\\d|2[0-3]):([0-5]\\d)\\s*[-–to]+\\s*([01]?\\d|2[0-4]):([0-5]\\d)");
        Pattern AMOUNT = Pattern.compile("^(\\d+(?:\\.\\d+)?|½|1/2|¼|1/4|¾|3/4)\\s*(.*)$", Pattern.CASE_INSENSITIVE);
        Pattern SLOTS = Pattern.compile("^(\\d+(?:\\.\\d+)?|½|1/2)(\\s*-\\s*(\\d+(?:\\.\\d+)?|½|1/2)){2,3}$");
        Pattern NAME = Pattern.compile("^[\\p{L}\\p{M} .'-]+$");
        for (int n : new int[]{6000, 100_000, 1_000_000}) {
            if (n <= 6000) { // quadratic: 6,000 (the @Size limit) is enough to show it; 100,000 takes ~40 s
                String sp = "a" + " ".repeat(n) + "a";
                t("shortAdvice \\s*\\n\\s* on 'a'+spaces+'a' n=" + n, () -> sp.replaceAll("\\s*\\n\\s*", "; "));
                String sp2 = "a" + " ".repeat(2 * n) + "a";
                t("shortAdvice \\s*\\n\\s* on 'a'+spaces+'a' n=" + 2 * n, () -> sp2.replaceAll("\\s*\\n\\s*", "; "));
            }
            String dashes = "1:00" + "-".repeat(n);
            t("OpdSchedule RANGE find on '1:00'+dashes n=" + n, () -> { Matcher m = RANGE.matcher(dashes); while (m.find()) {} });
            String rep = "10:00 -".repeat(n / 7);
            t("OpdSchedule RANGE find on repeated '10:00 -' n=" + n, () -> { Matcher m = RANGE.matcher(rep); while (m.find()) {} });
            String digits = "1".repeat(n) + "\n\nx";
            t("Marathi AMOUNT on digits+newlines n=" + n, () -> AMOUNT.matcher(digits).matches());
            String sl = "1-".repeat(n / 2);
            t("Marathi SLOTS on 1-1-1-... n=" + n, () -> SLOTS.matcher(sl).matches());
            String nm = "a".repeat(n) + "1";
            t("booking name on letters+digit n=" + n, () -> NAME.matcher(nm).matches());
            String w = ("x and ").repeat(n / 6);
            t("OpdSchedule rest replaceAll n=" + n, () -> w.replaceAll("[\\s,;&]|and", ""));
        }
    }
}
