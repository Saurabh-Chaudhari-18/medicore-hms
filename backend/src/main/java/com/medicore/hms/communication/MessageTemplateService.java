package com.medicore.hms.communication;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.Db;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;

/** The wording of each WhatsApp message per hospital and language, and the messaging settings. */
@Service
public class MessageTemplateService {

    public record TemplateView(String type, String label, String language, String body, String defaultBody,
                               boolean customised, List<String> placeholders, String updatedByName, Instant updatedAt) {
    }

    public record TemplateRequest(@NotBlank @Size(max = 2000) String body) {
    }

    public record SettingsView(String hospitalNameMr, String ownerName, String ownerPhone, String ownerLanguage) {
    }

    public record SettingsRequest(@Size(max = 200) String hospitalNameMr,
                                  @Size(max = 150) String ownerName,
                                  @Pattern(regexp = "^$|^[6-9][0-9]{9}$", message = "Enter a 10-digit mobile number") String ownerPhone,
                                  @Pattern(regexp = "^(en|mr)?$") String ownerLanguage) {
    }

    private static final java.util.regex.Pattern PLACEHOLDER = java.util.regex.Pattern.compile("\\{([a-z_]+)}");

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public MessageTemplateService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ templates

    /** The wording in use: the hospital's own if the admin wrote one, else the built-in one. */
    public String body(UUID hospitalId, MessageType type, String language) {
        List<String> own = jdbc.queryForList(
                "SELECT body FROM whatsapp_templates WHERE hospital_id = ? AND message_type = ? AND language = ?",
                String.class, hospitalId, type.name(), language);
        return own.isEmpty() ? type.defaultBody(language) : own.get(0);
    }

    @Transactional(readOnly = true)
    public List<TemplateView> list() {
        UUID h = CurrentUser.get().hospitalId();
        List<TemplateView> out = new ArrayList<>();
        for (MessageType type : MessageType.values()) {
            for (String lang : List.of("mr", "en")) {
                out.add(view(h, type, lang));
            }
        }
        return out;
    }

    private TemplateView view(UUID h, MessageType type, String lang) {
        List<Map<String, Object>> own = jdbc.queryForList("""
                SELECT t.body, t.updated_at, u.full_name FROM whatsapp_templates t
                LEFT JOIN user_accounts u ON u.id = t.updated_by
                WHERE t.hospital_id = ? AND t.message_type = ? AND t.language = ?
                """, h, type.name(), lang);
        String def = type.defaultBody(lang);
        if (own.isEmpty()) {
            return new TemplateView(type.name(), type.label(), lang, def, def, false, type.placeholders(), null, null);
        }
        Map<String, Object> r = own.get(0);
        return new TemplateView(type.name(), type.label(), lang, (String) r.get("body"), def, true, type.placeholders(),
                (String) r.get("full_name"), r.get("updated_at") instanceof java.sql.Timestamp ts ? ts.toInstant() : null);
    }

    @Transactional
    public TemplateView save(MessageType type, String language, TemplateRequest request) {
        CurrentUser me = CurrentUser.get();
        checkLanguage(language);
        String body = request.body().strip().replace("\r\n", "\n");
        Set<String> unknown = unknownPlaceholders(type, body);
        if (!unknown.isEmpty()) {
            throw new BadRequestException("This message cannot use " + String.join(", ", unknown.stream().map(p -> "{" + p + "}").toList())
                    + ". It can use: " + String.join(", ", type.placeholders().stream().map(p -> "{" + p + "}").toList()));
        }
        jdbc.update("""
                INSERT INTO whatsapp_templates (hospital_id, message_type, language, body, updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (hospital_id, message_type, language)
                DO UPDATE SET body = EXCLUDED.body, updated_by = EXCLUDED.updated_by, updated_at = EXCLUDED.updated_at
                """, me.hospitalId(), type.name(), language, body, me.userId(), Db.ts(Instant.now()));
        audit.record(me.hospitalId(), me.userId(), "WHATSAPP_TEMPLATE_CHANGED", "WHATSAPP_TEMPLATE", null,
                type.name() + " " + language);
        return view(me.hospitalId(), type, language);
    }

    @Transactional
    public TemplateView reset(MessageType type, String language) {
        CurrentUser me = CurrentUser.get();
        checkLanguage(language);
        int removed = jdbc.update("DELETE FROM whatsapp_templates WHERE hospital_id = ? AND message_type = ? AND language = ?",
                me.hospitalId(), type.name(), language);
        if (removed > 0) {
            audit.record(me.hospitalId(), me.userId(), "WHATSAPP_TEMPLATE_RESET", "WHATSAPP_TEMPLATE", null,
                    type.name() + " " + language);
        }
        return view(me.hospitalId(), type, language);
    }

    static Set<String> unknownPlaceholders(MessageType type, String body) {
        Set<String> unknown = new LinkedHashSet<>();
        Matcher m = PLACEHOLDER.matcher(body);
        while (m.find()) {
            if (!type.placeholders().contains(m.group(1))) unknown.add(m.group(1));
        }
        return unknown;
    }

    /** Fills in {placeholders}. A value that is missing becomes an empty string, never the raw {name}. */
    public static String render(String body, Map<String, String> values) {
        Matcher m = PLACEHOLDER.matcher(body);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            String value = values.containsKey(key) ? values.get(key) : m.group(0);
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? "" : value));
        }
        m.appendTail(out);
        return out.toString().strip();
    }

    private static void checkLanguage(String language) {
        if (!"en".equals(language) && !"mr".equals(language)) {
            throw new BadRequestException("Language must be mr (Marathi) or en (English)");
        }
    }

    // ------------------------------------------------------------------ settings

    public SettingsView settings(UUID hospitalId) {
        List<SettingsView> rows = jdbc.query("""
                SELECT hospital_name_mr, owner_name, owner_phone, owner_language FROM messaging_settings WHERE hospital_id = ?
                """, (rs, i) -> new SettingsView(rs.getString("hospital_name_mr"), rs.getString("owner_name"),
                rs.getString("owner_phone"), rs.getString("owner_language")), hospitalId);
        return rows.isEmpty() ? new SettingsView(null, null, null, "en") : rows.get(0);
    }

    @Transactional
    public SettingsView saveSettings(SettingsRequest r) {
        CurrentUser me = CurrentUser.get();
        String lang = r.ownerLanguage() == null || r.ownerLanguage().isBlank() ? "en" : r.ownerLanguage();
        jdbc.update("""
                INSERT INTO messaging_settings (hospital_id, hospital_name_mr, owner_name, owner_phone, owner_language,
                    updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (hospital_id) DO UPDATE SET hospital_name_mr = EXCLUDED.hospital_name_mr,
                    owner_name = EXCLUDED.owner_name, owner_phone = EXCLUDED.owner_phone,
                    owner_language = EXCLUDED.owner_language, updated_by = EXCLUDED.updated_by,
                    updated_at = EXCLUDED.updated_at
                """, me.hospitalId(), clean(r.hospitalNameMr()), clean(r.ownerName()), clean(r.ownerPhone()), lang,
                me.userId(), Db.ts(Instant.now()));
        audit.record(me.hospitalId(), me.userId(), "MESSAGING_SETTINGS_CHANGED", "HOSPITAL", me.hospitalId(),
                "Owner's WhatsApp number " + (clean(r.ownerPhone()) == null ? "removed" : "set"));
        return settings(me.hospitalId());
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
