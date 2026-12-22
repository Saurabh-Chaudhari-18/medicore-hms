package com.medicore.hms.tenant;

import com.medicore.hms.identity.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/hospital")
public class HospitalController {

    public record HospitalView(UUID id, String code, String name, String city, String address, String phone) {
        public static HospitalView of(Hospital h) {
            return new HospitalView(h.getId(), h.getCode(), h.getName(), h.getCity(), h.getAddress(), h.getPhone());
        }
    }

    private final HospitalRepository hospitals;

    public HospitalController(HospitalRepository hospitals) {
        this.hospitals = hospitals;
    }

    /** The signed-in user's own hospital, used for headers on printed prescriptions and receipts. */
    @GetMapping
    public HospitalView mine() {
        return HospitalView.of(hospitals.findById(CurrentUser.get().hospitalId()).orElseThrow());
    }
}
