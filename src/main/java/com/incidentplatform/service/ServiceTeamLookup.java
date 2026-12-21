package com.incidentplatform.service;

import com.incidentplatform.service.dto.response.ServiceChoice;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Set;

/** Reads persisted service links. Callers still have to evaluate the actor's current team roles. */
public interface ServiceTeamLookup {
    /** Unknown and unmapped services have no operational teams. */
    Set<Long> operationalTeamIds(Long serviceId);

    Page<ServiceChoice> mappedServices(Set<Long> teamIds, String q, Pageable page);

    boolean referencesTeam(Long teamId);
}
