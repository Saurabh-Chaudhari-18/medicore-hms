package com.medicore.hms.claims;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The hospital's own package list for schemes and TPAs. Rates are the hospital's to keep up to date. */
@Service
public class PackageService {

    public record PackageRequest(@NotBlank @Pattern(regexp = "PMJAY|MJPJAY|INSURANCE|CORPORATE") String scheme,
                                 @NotBlank @Size(max = 20) String code,
                                 @NotBlank @Size(max = 200) String name,
                                 @Size(max = 100) String speciality,
                                 @NotNull @DecimalMin("1") @DecimalMax("5000000") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                 Boolean active) {
    }

    public record PackageView(UUID id, String scheme, String schemeLabel, String code, String name, String speciality,
                              BigDecimal amount, boolean sample, boolean active) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public PackageService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<PackageView> list(String scheme, boolean includeInactive) {
        UUID h = CurrentUser.get().hospitalId();
        StringBuilder sql = new StringBuilder("SELECT * FROM scheme_packages WHERE hospital_id = ?");
        List<Object> args = new ArrayList<>(List.of(h));
        if (scheme != null && !scheme.isBlank()) {
            sql.append(" AND scheme = ?");
            args.add(scheme);
        }
        if (!includeInactive) {
            sql.append(" AND active");
        }
        sql.append(" ORDER BY scheme, speciality NULLS LAST, name");
        return jdbc.query(sql.toString(), (rs, i) -> new PackageView(Db.uuid(rs, "id"), rs.getString("scheme"),
                Payers.label(rs.getString("scheme")), rs.getString("code"), rs.getString("name"), rs.getString("speciality"),
                Db.money(rs, "amount"), rs.getBoolean("sample"), rs.getBoolean("active")), args.toArray());
    }

    @Transactional
    public PackageView create(PackageRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    INSERT INTO scheme_packages (id, hospital_id, scheme, code, name, speciality, amount, sample, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, FALSE, TRUE)
                    """, id, me.hospitalId(), r.scheme(), r.code().trim(), r.name().trim(), blank(r.speciality()),
                    r.amount().setScale(2, RoundingMode.HALF_UP));
        } catch (DuplicateKeyException e) {
            throw new ConflictException("A " + Payers.label(r.scheme()) + " package with code " + r.code().trim() + " already exists");
        }
        audit.record(me.hospitalId(), me.userId(), "PACKAGE_ADDED", "SCHEME_PACKAGE", id, r.code() + " ₹" + r.amount());
        return get(me.hospitalId(), id);
    }

    /** Saving a sample package with the hospital's own figures makes it a real one. Claims already made keep their amounts. */
    @Transactional
    public PackageView update(UUID id, PackageRequest r) {
        CurrentUser me = CurrentUser.get();
        int n;
        try {
            n = jdbc.update("""
                    UPDATE scheme_packages SET scheme = ?, code = ?, name = ?, speciality = ?, amount = ?, active = ?, sample = FALSE
                    WHERE id = ? AND hospital_id = ?
                    """, r.scheme(), r.code().trim(), r.name().trim(), blank(r.speciality()), r.amount().setScale(2, RoundingMode.HALF_UP),
                    r.active() == null || r.active(), id, me.hospitalId());
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Another " + Payers.label(r.scheme()) + " package already has code " + r.code().trim());
        }
        if (n == 0) {
            throw new NotFoundException("Package not found");
        }
        audit.record(me.hospitalId(), me.userId(), "PACKAGE_CHANGED", "SCHEME_PACKAGE", id, r.code() + " ₹" + r.amount()
                + (r.active() != null && !r.active() ? " (withdrawn)" : ""));
        return get(me.hospitalId(), id);
    }

    private PackageView get(UUID h, UUID id) {
        return jdbc.query("SELECT * FROM scheme_packages WHERE id = ? AND hospital_id = ?", (rs, i) -> new PackageView(
                Db.uuid(rs, "id"), rs.getString("scheme"), Payers.label(rs.getString("scheme")), rs.getString("code"),
                rs.getString("name"), rs.getString("speciality"), Db.money(rs, "amount"), rs.getBoolean("sample"),
                rs.getBoolean("active")), id, h).stream().findFirst().orElseThrow(() -> new NotFoundException("Package not found"));
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
