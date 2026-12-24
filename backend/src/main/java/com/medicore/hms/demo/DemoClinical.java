package com.medicore.hms.demo;

import com.medicore.hms.tenant.Hospital;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Demo data for the clinical modules: theatres and the procedure list with sample charges, booked and finished
 * surgeries, pregnant women with antenatal visits, deliveries with their babies, ICU charts for the patients in
 * ICU beds, and medicine charts on the wards. All synthetic. Each part is added only if that part is still empty.
 */
@Component
@Profile("demo")
public class DemoClinical {

    private static final Logger log = LoggerFactory.getLogger(DemoClinical.class);

    /** name | speciality | minutes | charge (₹, theatre and surgeon's fee; implants billed separately). */
    static final List<String> PROCEDURES = List.of(
            "Lower segment caesarean section (LSCS)|Obstetrics & Gynaecology|60|25000",
            "Dilatation and curettage (D&C)|Obstetrics & Gynaecology|30|6000",
            "Total abdominal hysterectomy|Obstetrics & Gynaecology|120|35000",
            "Laparoscopic tubal ligation|Obstetrics & Gynaecology|30|5000",
            "Cervical encerclage|Obstetrics & Gynaecology|30|8000",
            "Inguinal hernia repair (mesh hernioplasty)|General Surgery|75|22000",
            "Laparoscopic cholecystectomy|General Surgery|90|35000",
            "Appendicectomy|General Surgery|60|20000",
            "Haemorrhoidectomy|General Surgery|45|15000",
            "Excision of lipoma or cyst|General Surgery|30|5000",
            "Incision and drainage of abscess|General Surgery|20|3000",
            "Circumcision|General Surgery|30|6000",
            "Open reduction and internal fixation (ORIF)|Orthopaedics|120|40000",
            "Knee arthroscopy|Orthopaedics|90|35000",
            "Hemiarthroplasty of hip|Orthopaedics|120|55000",
            "Total knee replacement|Orthopaedics|150|120000",
            "Closed reduction and plaster|Orthopaedics|30|5000",
            "Implant removal|Orthopaedics|45|12000");

    private final JdbcTemplate jdbc;

    public DemoClinical(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void seed(Hospital hospital) {
        UUID h = hospital.getId();
        theatres(h);
    }

    // ------------------------------------------------------------------ theatres and procedures

    private void theatres(UUID h) {
        if (count("SELECT count(*) FROM ot_rooms WHERE hospital_id = ?", h) == 0) {
            jdbc.update("INSERT INTO ot_rooms (id, hospital_id, name, description, sort_order) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), h, "OT-1 Major", "Major theatre: caesareans, laparoscopy, joint and fracture surgery", 1);
            jdbc.update("INSERT INTO ot_rooms (id, hospital_id, name, description, sort_order) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), h, "OT-2 Minor", "Minor theatre: D&C, abscess drainage, excisions, plasters", 2);
        }
        if (count("SELECT count(*) FROM ot_procedures WHERE hospital_id = ?", h) == 0) {
            for (String row : PROCEDURES) {
                String[] p = row.split("\\|");
                jdbc.update("""
                        INSERT INTO ot_procedures (id, hospital_id, name, speciality, typical_minutes, default_charge)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), h, p[0], p[1], Integer.parseInt(p[2]), new BigDecimal(p[3]));
            }
            log.info("Demo OT: theatres and {} procedures", PROCEDURES.size());
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
