package com.incidentplatform.sla.repository;

import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.sla.entity.SlaRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface SlaRuleRepository extends JpaRepository<SlaRule, Long> {

    Optional<SlaRule> findBySeverity(IncidentSeverity severity);

    boolean existsBySeverity(IncidentSeverity severity);
}
