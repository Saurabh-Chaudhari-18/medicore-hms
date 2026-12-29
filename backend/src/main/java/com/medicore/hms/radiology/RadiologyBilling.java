package com.medicore.hms.radiology;

import com.medicore.hms.common.Db;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * The billing side of imaging, used by the OPD bill: which studies ordered in a visit are not on its bill yet, and
 * marking a study billed. Each study is billed once: the mark only succeeds while the study has no bill.
 */
@Service
public class RadiologyBilling {

    /** One study to bill: the order, the line text and its price. */
    public record Billable(UUID orderId, String description, BigDecimal price) {
    }

    private final JdbcTemplate jdbc;

    public RadiologyBilling(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Studies the doctor ordered in this OPD visit that are on no bill yet, locked until the transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Billable> unbilledForAppointment(UUID h, UUID appointmentId) {
        return jdbc.query("""
                SELECT o.id, o.study_name, o.price FROM imaging_orders o
                JOIN consultations c ON c.id = o.consultation_id AND c.hospital_id = o.hospital_id
                WHERE c.appointment_id = ? AND o.hospital_id = ? AND o.invoice_id IS NULL AND o.source = 'OPD'
                ORDER BY o.ordered_at, o.order_number
                FOR UPDATE OF o
                """, (rs, i) -> new Billable(Db.uuid(rs, "id"), lineText(rs.getString("study_name")), Db.money(rs, "price")),
                appointmentId, h);
    }

    /** Marks the study billed on this invoice. False when it was already on a bill (nothing is changed then). */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markBilled(UUID h, UUID orderId, UUID invoiceId) {
        return jdbc.update("UPDATE imaging_orders SET invoice_id = ?, version = version + 1 "
                + "WHERE id = ? AND hospital_id = ? AND invoice_id IS NULL", invoiceId, orderId, h) == 1;
    }

    /** "Imaging: X-ray chest PA", the text on the bill. */
    public static String lineText(String studyName) {
        String text = "Imaging: " + studyName;
        return text.length() > 200 ? text.substring(0, 200) : text;
    }
}
