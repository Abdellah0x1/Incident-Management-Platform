package com.incidentplatform.service.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "services")
@Getter
@Setter
@NoArgsConstructor
@DynamicUpdate
public class Service {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String title;

    @Column(nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ServiceStatus status = ServiceStatus.OPERATIONAL;

    private LocalDateTime createdAt;

    @Setter(AccessLevel.NONE)
    private Long ownerTeamId;

    @ElementCollection
    @CollectionTable(name = "service_support_teams", joinColumns = @JoinColumn(name = "service_id"))
    @Column(name = "team_id", nullable = false)
    @BatchSize(size = 100)
    @Setter(AccessLevel.NONE)
    private Set<Long> supportingTeamIds = new HashSet<>();

    public Set<Long> getSupportingTeamIds() {
        return Collections.unmodifiableSet(supportingTeamIds);
    }

    public ServiceOwnership ownership() {
        return ownerTeamId == null ? null : new ServiceOwnership(ownerTeamId, supportingTeamIds.stream().toList());
    }

    public void assignOwnership(ServiceOwnership ownership) {
        ownerTeamId = ownership.ownerTeamId();
        supportingTeamIds.clear();
        supportingTeamIds.addAll(ownership.supportingTeamIds());
    }

    @PrePersist
    public void prePersist() {
        this.createdAt = LocalDateTime.now();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Service service = (Service) o;
        return id != null && id.equals(service.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
