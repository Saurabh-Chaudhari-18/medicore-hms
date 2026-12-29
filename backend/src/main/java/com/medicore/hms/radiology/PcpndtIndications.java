package com.medicore.hms.radiology;

import java.util.ArrayList;
import java.util.List;

/**
 * Indications for a non-invasive (ultrasound) procedure on a pregnant woman, numbered as on Form F, Section B.
 * The hospital checks this list against the printed Form F it uses (the screens say so).
 */
public final class PcpndtIndications {

    public record Indication(int code, String text) {
    }

    public static final List<String> TEXT = List.of(
            "To diagnose intra-uterine and/or ectopic pregnancy and confirm viability",
            "Estimation of gestational age (dating)",
            "Detection of number of foetuses and their chorionicity",
            "Suspected pregnancy with IUCD in situ or suspected pregnancy following contraceptive failure/MTP failure",
            "Vaginal bleeding/leaking",
            "Follow-up of cases of abortion",
            "Assessment of cervical canal and diameter of internal os",
            "Discrepancy between uterine size and period of amenorrhoea",
            "Any suspected adnexal or uterine pathology/abnormality",
            "Detection of chromosomal abnormalities, foetal structural defects and other abnormalities and their follow-up",
            "To evaluate foetal presentation and position",
            "Assessment of liquor amnii",
            "Preterm labour/preterm premature rupture of membranes",
            "Evaluation of placental position, thickness, grading and abnormalities",
            "Evaluation of umbilical cord: presentation, insertion, nuchal encirclement, number of vessels and presence of true knot",
            "Evaluation of previous caesarean section scars",
            "Evaluation of foetal growth parameters, foetal weight and foetal well-being",
            "Colour flow mapping and duplex Doppler studies",
            "Ultrasound-guided procedures such as medical termination of pregnancy, external cephalic version etc. and their follow-up",
            "Adjunct to diagnostic and therapeutic invasive interventions such as chorionic villus sampling, amniocentesis, foetal blood sampling etc.",
            "Observation of intra-partum events",
            "Medical/surgical conditions complicating pregnancy",
            "Research/scientific studies in recognised institutions");

    private PcpndtIndications() {
    }

    public static List<Indication> all() {
        List<Indication> out = new ArrayList<>();
        for (int i = 0; i < TEXT.size(); i++) {
            out.add(new Indication(i + 1, TEXT.get(i)));
        }
        return out;
    }

    public static boolean valid(int code) {
        return code >= 1 && code <= TEXT.size();
    }

    /** "2, 17" from the stored "2,17". */
    public static List<Integer> parse(String stored) {
        List<Integer> out = new ArrayList<>();
        if (stored == null || stored.isBlank()) return out;
        for (String part : stored.split(",")) {
            try {
                int code = Integer.parseInt(part.trim());
                if (valid(code)) out.add(code);
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        return out;
    }
}
