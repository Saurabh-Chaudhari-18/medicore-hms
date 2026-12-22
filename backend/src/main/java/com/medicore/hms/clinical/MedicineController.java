package com.medicore.hms.clinical;

import com.medicore.hms.identity.CurrentUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/medicines")
public class MedicineController {

    public record MedicineView(UUID id, String name, String form, String strength, String displayName) {
    }

    private final MedicineRepository medicines;

    public MedicineController(MedicineRepository medicines) {
        this.medicines = medicines;
    }

    /** Up to 20 catalogue medicines whose name contains the search text. */
    @GetMapping
    @PreAuthorize("hasAnyRole('DOCTOR', 'ADMIN')")
    public List<MedicineView> search(@RequestParam(name = "q", defaultValue = "") String q) {
        UUID hospitalId = CurrentUser.get().hospitalId();
        return medicines.findTop20ByHospitalIdAndActiveTrueAndNameContainingIgnoreCaseOrderByNameAsc(hospitalId, q.trim())
                .stream()
                .map(m -> new MedicineView(m.getId(), m.getName(), m.getForm(), m.getStrength(), m.displayName()))
                .toList();
    }
}
