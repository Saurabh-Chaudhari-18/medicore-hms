package com.medicore.hms.facility;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "departments")
public class Department {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "hospital_id", nullable = false, updatable = false)
    private UUID hospitalId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Department() {
    }

    public Department(UUID hospitalId, String name) {
        this.hospitalId = hospitalId;
        this.name = name.trim();
    }

    public UUID getId() { return id; }
    public UUID getHospitalId() { return hospitalId; }
    public String getName() { return name; }
    public Instant getCreatedAt() { return createdAt; }
}
