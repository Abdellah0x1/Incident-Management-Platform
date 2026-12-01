package com.incidentplatform.sla.entity;

import com.incidentplatform.incident.entity.Incident;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sla_statuses")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@ToString(exclude = {"incident"})
public class SlaStatus {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "incident_id", nullable = false, unique = true)
    private Incident incident;

    @Column(nullable = false)
    private LocalDateTime responseDeadline;

    @Column(nullable = false)
    private LocalDateTime resolutionDeadline;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SlaState responseState = SlaState.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SlaState resolutionState = SlaState.ACTIVE;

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
        SlaStatus slaStatus = (SlaStatus) o;
        return id != null && id.equals(slaStatus.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
