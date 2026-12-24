package com.medicore.hms.tenant;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/hospital")
public class HospitalController {

    public record HospitalView(UUID id, String code, String name, String city, String address, String phone, String gstin) {
        public static HospitalView of(Hospital h) {
            return new HospitalView(h.getId(), h.getCode(), h.getName(), h.getCity(), h.getAddress(), h.getPhone(), h.getGstin());
        }
    }

    public record ProfileRequest(@Size(max = 300) String address, @Size(max = 20) String phone, @Size(max = 15) String gstin) {
    }

    private final HospitalRepository hospitals;
    private final AuditService audit;

    public HospitalController(HospitalRepository hospitals, AuditService audit) {
        this.hospitals = hospitals;
        this.audit = audit;
    }

    /** The signed-in user's own hospital, used for headers on printed prescriptions and receipts. */
    @GetMapping
    public HospitalView mine() {
        return HospitalView.of(hospitals.findById(CurrentUser.get().hospitalId()).orElseThrow());
    }

    /** Letterhead details and the GSTIN printed on pharmacy bills. The name and code stay as registered. */
    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public HospitalView update(@Valid @RequestBody ProfileRequest r) {
        CurrentUser me = CurrentUser.get();
        Hospital h = hospitals.findById(me.hospitalId()).orElseThrow();
        String gstin = r.gstin() == null || r.gstin().isBlank() ? null : r.gstin().trim().toUpperCase(Locale.ROOT);
        if (gstin != null && !validGstin(gstin)) {
            throw new BadRequestException("This GSTIN is not valid. It has 15 characters, for example 27AAAAA0000A1Z2; check it on the GST certificate.");
        }
        h.setAddress(r.address() == null || r.address().isBlank() ? null : r.address().trim());
        h.setPhone(r.phone() == null || r.phone().isBlank() ? null : r.phone().trim());
        String before = h.getGstin();
        h.setGstin(gstin);
        hospitals.save(h);
        audit.record(me.hospitalId(), me.userId(), "HOSPITAL_PROFILE_CHANGED", "HOSPITAL", h.getId(),
                java.util.Objects.equals(before, gstin) ? "Address or phone" : "GSTIN " + before + " -> " + gstin);
        return HospitalView.of(h);
    }

    private static final String GSTIN_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    /** Format (state code, PAN, entity number, Z) and the check character in the last place. */
    public static boolean validGstin(String g) {
        if (g == null || !g.matches("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]")) {
            return false;
        }
        return g.charAt(14) == gstinCheckChar(g.substring(0, 14));
    }

    public static char gstinCheckChar(String first14) {
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int value = GSTIN_CHARS.indexOf(first14.charAt(i));
            int product = value * (i % 2 == 0 ? 1 : 2);
            sum += product / 36 + product % 36;
        }
        return GSTIN_CHARS.charAt((36 - sum % 36) % 36);
    }
}
