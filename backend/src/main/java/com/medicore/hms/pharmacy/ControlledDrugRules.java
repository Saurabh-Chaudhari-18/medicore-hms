package com.medicore.hms.pharmacy;

import com.medicore.hms.common.BadRequestException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Prescription rules for scheduled medicines (Drugs and Cosmetics Rules, NDPS Act), checked on every pharmacy sale.
 * <ul>
 *   <li>Schedule H1, X and narcotic medicines are sold only against a prescription.</li>
 *   <li>A sale from a consultation or to an admission already has its prescriber (the consulting or admitting doctor).</li>
 *   <li>A counter sale of an H1 medicine carries the outside prescriber's name, address and registration number,
 *       and the patient's address, for the H1 register.</li>
 *   <li>Schedule X and narcotic medicines are never sold at the counter: only against this hospital's consultation
 *       (and only if the doctor prescribed that medicine) or to a current admission.</li>
 * </ul>
 */
@Component
public class ControlledDrugRules {

    public static final List<String> SCHEDULES = List.of("NONE", "H", "H1", "X", "NARCOTIC");

    /** Who prescribed, as kept on the sale. Source is CONSULTATION, ADMISSION or OUTSIDE. */
    public record Prescription(String source, String prescriberName, String prescriberAddress, String prescriberRegNo,
                               String patientAddress) {
    }

    private final JdbcTemplate jdbc;

    public ControlledDrugRules(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** True for the schedules that need a prescription and a register. */
    public static boolean needsPrescription(String schedule) {
        return "H1".equals(schedule) || strict(schedule);
    }

    /** Schedule X and narcotic (NDPS) medicines: never sold at the counter. */
    public static boolean strict(String schedule) {
        return "X".equals(schedule) || "NARCOTIC".equals(schedule);
    }

    public static String label(String schedule) {
        return switch (schedule == null ? "NONE" : schedule) {
            case "H" -> "Schedule H";
            case "H1" -> "Schedule H1";
            case "X" -> "Schedule X";
            case "NARCOTIC" -> "narcotic (NDPS)";
            default -> "not scheduled";
        };
    }

    /**
     * Checks the rules for the medicines on a sale and returns who prescribed. The admission id is given only for
     * an issue to an admission. Throws with a message for the pharmacist when a rule is not met.
     */
    public Prescription check(UUID h, UUID consultationId, UUID admissionId, UUID patientId,
                              List<PharmacyService.SaleLineRequest> lines, String prescriberName, String prescriberAddress,
                              String prescriberRegNo, String customerAddress) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (PharmacyService.SaleLineRequest l : lines) {
            ids.add(l.medicineId());
        }
        List<Map<String, Object>> meds = new ArrayList<>();
        for (UUID id : ids) {
            meds.addAll(jdbc.queryForList("SELECT id, name, strength, form, schedule FROM medicines WHERE id = ? AND hospital_id = ?",
                    id, h));
        }
        List<Map<String, Object>> h1 = meds.stream().filter(m -> "H1".equals(m.get("schedule"))).toList();
        List<Map<String, Object>> strict = meds.stream().filter(m -> strict((String) m.get("schedule"))).toList();

        String patientAddress = patientId == null ? null : patientAddress(h, patientId);
        if (consultationId != null) {
            for (Map<String, Object> m : strict) {
                if (!onPrescription(h, consultationId, m)) {
                    throw new BadRequestException(display(m) + " is a " + label((String) m.get("schedule"))
                            + " medicine and is not on this prescription. It can be dispensed only if the doctor has prescribed it.");
                }
            }
            Map<String, Object> d = jdbc.queryForMap("""
                    SELECT d.full_name, d.registration_number FROM consultations c JOIN doctors d ON d.id = c.doctor_id
                    WHERE c.id = ? AND c.hospital_id = ?
                    """, consultationId, h);
            return new Prescription("CONSULTATION", (String) d.get("full_name"), hospitalAddress(h),
                    (String) d.get("registration_number"), patientAddress);
        }
        if (admissionId != null) {
            Map<String, Object> d = jdbc.queryForMap("""
                    SELECT d.full_name, d.registration_number FROM admissions a JOIN doctors d ON d.id = a.doctor_id
                    WHERE a.id = ? AND a.hospital_id = ?
                    """, admissionId, h);
            return new Prescription("ADMISSION", (String) d.get("full_name"), hospitalAddress(h),
                    (String) d.get("registration_number"), patientAddress);
        }
        if (!strict.isEmpty()) {
            Map<String, Object> m = strict.get(0);
            throw new BadRequestException(display(m) + " is a " + label((String) m.get("schedule"))
                    + " medicine. It cannot be sold at the counter: dispense it against this hospital's consultation, or issue it to the patient's admission.");
        }
        String name = trim(prescriberName);
        String address = trim(prescriberAddress);
        String regNo = trim(prescriberRegNo);
        String patientAddr = patientAddress == null ? trim(customerAddress) : patientAddress;
        if (!h1.isEmpty()) {
            String what = display(h1.get(0)) + (h1.size() > 1 ? " and " + (h1.size() - 1) + " more" : "");
            List<String> missing = new ArrayList<>();
            if (name == null) missing.add("the doctor's name");
            if (address == null) missing.add("the doctor's address");
            if (regNo == null) missing.add("the doctor's registration number");
            if (patientAddr == null) missing.add("the patient's address");
            if (!missing.isEmpty()) {
                throw new BadRequestException(what + " is Schedule H1 and needs a prescription. Enter "
                        + String.join(", ", missing) + " from the prescription.");
            }
        }
        return new Prescription("OUTSIDE", name, address, regNo, patientAddr);
    }

    /** Keeps the prescriber on the sale (the H1 register reads it from there). Joins the caller's transaction. */
    public void recordPrescription(UUID h, UUID saleId, Prescription rx) {
        jdbc.update("""
                UPDATE pharmacy_sales SET prescription_source = ?, prescriber_name = ?, prescriber_address = ?,
                    prescriber_reg_no = ?, patient_address = ?
                WHERE id = ? AND hospital_id = ?
                """, rx.source(), cap(rx.prescriberName(), 150), cap(rx.prescriberAddress(), 300), cap(rx.prescriberRegNo(), 50),
                cap(rx.patientAddress(), 300), saleId, h);
    }

    private boolean onPrescription(UUID h, UUID consultationId, Map<String, Object> m) {
        String display = display(m).toLowerCase(Locale.ROOT);
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM prescription_items
                WHERE consultation_id = ? AND hospital_id = ? AND (medicine_id = ? OR lower(trim(medicine_name)) = ?)
                """, Integer.class, consultationId, h, m.get("id"), display);
        return n != null && n > 0;
    }

    String hospitalAddress(UUID h) {
        Map<String, Object> row = jdbc.queryForMap("SELECT name, address, city FROM hospitals WHERE id = ?", h);
        String address = (String) row.get("address");
        return row.get("name") + (address == null || address.isBlank() ? (row.get("city") == null ? "" : ", " + row.get("city")) : ", " + address);
    }

    private String patientAddress(UUID h, UUID patientId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT address, city FROM patients WHERE id = ? AND hospital_id = ?",
                patientId, h);
        if (rows.isEmpty()) return null;
        String address = trim((String) rows.get(0).get("address"));
        String city = trim((String) rows.get(0).get("city"));
        if (address == null) return city;
        return city == null || address.toLowerCase(Locale.ROOT).contains(city.toLowerCase(Locale.ROOT)) ? address : address + ", " + city;
    }

    private static String display(Map<String, Object> m) {
        return PharmacyService.display((String) m.get("name"), (String) m.get("strength"), (String) m.get("form"));
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String cap(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }
}
