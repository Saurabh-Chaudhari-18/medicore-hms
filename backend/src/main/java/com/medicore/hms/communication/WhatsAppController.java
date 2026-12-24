package com.medicore.hms.communication;

import com.medicore.hms.communication.MessageTemplateService.SettingsRequest;
import com.medicore.hms.communication.MessageTemplateService.SettingsView;
import com.medicore.hms.communication.MessageTemplateService.TemplateRequest;
import com.medicore.hms.communication.MessageTemplateService.TemplateView;
import com.medicore.hms.communication.WhatsAppService.ConsentView;
import com.medicore.hms.communication.WhatsAppService.LogEntry;
import com.medicore.hms.communication.WhatsAppService.Preview;
import com.medicore.hms.communication.WhatsAppService.SendResult;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * WhatsApp messages to patients through wa.me links. Who may send which message is decided per message
 * (see {@link MessageType}); the rules on consent and the number are in {@link WhatsAppService}.
 */
@RestController
@RequestMapping("/api/whatsapp")
public class WhatsAppController {

    public record SendRequest(@NotNull MessageType type, @NotNull UUID refId) {
    }

    public record TemplatePreviewRequest(@NotNull MessageType type, @NotBlank String language,
                                         @NotBlank @Size(max = 2000) String body) {
    }

    private final WhatsAppService service;
    private final MessageTemplateService templates;

    public WhatsAppController(WhatsAppService service, MessageTemplateService templates) {
        this.service = service;
        this.templates = templates;
    }

    /** The message as it would go, and whether it may go (with the reason if not). Nothing is logged. */
    @GetMapping("/preview")
    public Preview preview(@RequestParam("type") MessageType type, @RequestParam("refId") UUID refId) {
        return service.preview(type, refId);
    }

    /** Logs the message and answers with the WhatsApp link to open. */
    @PostMapping("/send")
    public SendResult send(@Valid @RequestBody SendRequest request) {
        return service.send(request.type(), request.refId());
    }

    @GetMapping("/consent")
    public List<ConsentView> consent(@RequestParam("patientIds") List<UUID> patientIds) {
        return service.consent(patientIds);
    }

    /** One patient's messages; without patientId, the latest for the whole hospital (admin only). */
    @GetMapping("/messages")
    @PreAuthorize("hasAnyRole('ADMIN', 'RECEPTIONIST', 'DOCTOR')")
    public List<LogEntry> messages(@RequestParam(name = "patientId", required = false) UUID patientId) {
        return service.messages(patientId);
    }

    @GetMapping("/templates")
    @PreAuthorize("hasRole('ADMIN')")
    public List<TemplateView> templates() {
        return templates.list();
    }

    @PutMapping("/templates/{type}/{language}")
    @PreAuthorize("hasRole('ADMIN')")
    public TemplateView saveTemplate(@PathVariable MessageType type, @PathVariable String language,
                                     @Valid @RequestBody TemplateRequest request) {
        return templates.save(type, language, request);
    }

    @DeleteMapping("/templates/{type}/{language}")
    @PreAuthorize("hasRole('ADMIN')")
    public TemplateView resetTemplate(@PathVariable MessageType type, @PathVariable String language) {
        return templates.reset(type, language);
    }

    /** The wording filled in with made-up sample values, for the admin to check while editing. */
    @PostMapping("/templates/preview")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> previewTemplate(@Valid @RequestBody TemplatePreviewRequest request) {
        String lang = "mr".equals(request.language()) ? "mr" : "en";
        Map<String, String> values = new java.util.HashMap<>(SampleValues.of(request.type(), lang));
        values.putAll(service.hospitalValues(CurrentUser.get().hospitalId(), lang));
        return Map.of("text", MessageTemplateService.render(request.body(), values),
                "unknown", MessageTemplateService.unknownPlaceholders(request.type(), request.body()));
    }

    @GetMapping("/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public SettingsView settings() {
        return templates.settings(CurrentUser.get().hospitalId());
    }

    @PutMapping("/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public SettingsView saveSettings(@Valid @RequestBody SettingsRequest request) {
        return templates.saveSettings(request);
    }
}
