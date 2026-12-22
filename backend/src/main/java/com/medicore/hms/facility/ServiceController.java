package com.medicore.hms.facility;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/services")
public class ServiceController {

    public record ServiceView(UUID id, String name, BigDecimal price, boolean active) {
        static ServiceView of(ServiceItem s) {
            return new ServiceView(s.getId(), s.getName(), s.getPrice(), s.isActive());
        }
    }

    public record ServiceRequest(@NotBlank @Size(max = 150) String name,
                                 @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal price,
                                 Boolean active) {
    }

    private final ServiceItemRepository services;
    private final AuditService audit;

    public ServiceController(ServiceItemRepository services, AuditService audit) {
        this.services = services;
        this.audit = audit;
    }

    @GetMapping
    public List<ServiceView> list() {
        return services.findAllByHospitalIdOrderByNameAsc(CurrentUser.get().hospitalId()).stream()
                .map(ServiceView::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public ServiceView create(@Valid @RequestBody ServiceRequest request) {
        CurrentUser me = CurrentUser.get();
        if (services.existsByHospitalIdAndNameIgnoreCase(me.hospitalId(), request.name().trim())) {
            throw new ConflictException("A service with this name already exists");
        }
        ServiceItem saved = services.save(new ServiceItem(me.hospitalId(), request.name(), request.price()));
        audit.record(me.hospitalId(), me.userId(), "SERVICE_CREATED", "SERVICE", saved.getId(),
                saved.getName() + " at Rs " + saved.getPrice());
        return ServiceView.of(saved);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public ServiceView update(@PathVariable UUID id, @Valid @RequestBody ServiceRequest request) {
        CurrentUser me = CurrentUser.get();
        ServiceItem item = services.findByIdAndHospitalId(id, me.hospitalId())
                .orElseThrow(() -> new NotFoundException("Service not found"));
        if (!item.getName().equalsIgnoreCase(request.name().trim())
                && services.existsByHospitalIdAndNameIgnoreCase(me.hospitalId(), request.name().trim())) {
            throw new ConflictException("A service with this name already exists");
        }
        item.setName(request.name());
        item.setPrice(request.price());
        if (request.active() != null) {
            item.setActive(request.active());
        }
        audit.record(me.hospitalId(), me.userId(), "SERVICE_UPDATED", "SERVICE", item.getId(),
                item.getName() + " at Rs " + item.getPrice());
        return ServiceView.of(item);
    }
}
