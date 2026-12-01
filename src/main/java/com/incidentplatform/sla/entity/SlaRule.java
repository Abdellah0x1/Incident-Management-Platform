package com.incidentplatform.sla.entity;

import com.incidentplatform.incident.entity.IncidentSeverity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sla_rules")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class SlaRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true)
    private IncidentSeverity severity;

    @Column(nullable = false)
    private long responseMinutes;

    @Column(nullable = false)
    private long resolutionMinutes;

    @Column(nullable = false)
    private int warningPercent = 75;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    private void prePersist() {
        this.createdAt = LocalDateTime.now();
    }

    @PreUpdate
    private void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SlaRule slaRule = (SlaRule) o;
        return id != null && id.equals(slaRule.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
