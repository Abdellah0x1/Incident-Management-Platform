package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.incident.access.IncidentAccessPolicy;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.dto.response.AssigneeChoice;
import com.incidentplatform.incident.repository.AssigneeChoices;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.service.repository.ServiceRepository;
import com.incidentplatform.team.entity.TeamRole;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
// Evaluate actor, service mapping, results and totals against the same snapshot.
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class IncidentAssigneeService {
    private static final Set<TeamRole> RESPONDERS = Arrays.stream(TeamRole.values())
            .filter(TeamRole::canRespond).collect(Collectors.toUnmodifiableSet());

    private final IncidentRepository incidents;
    private final ServiceRepository services;
    private final IncidentAccessPolicy access;
    private final AuthUtils auth;
    private final AssigneeChoices candidates;

    public PageResponse<AssigneeChoice> forCreation(Long serviceId, String query, Pageable page) {
        if (!services.existsById(serviceId)) throw new ResourceNotFoundException("Service", "id", serviceId);
        if (!access.canCreate(auth.getCurrentUser(), serviceId)) {
            throw new AccessDeniedException("Cannot create incidents on this service");
        }
        return search(serviceId, query, page);
    }

    public PageResponse<AssigneeChoice> forIncident(Long incidentId, String query, Pageable page) {
        var incident = incidents.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", incidentId));
        access.requireAction(auth.getCurrentUser(), incident, IncidentAction.ASSIGN);
        return search(incident.getService().getId(), query, page);
    }

    private PageResponse<AssigneeChoice> search(Long serviceId, String query, Pageable page) {
        var teams = services.operationalTeamIds(serviceId);
        var stable = PageRequest.of(page.getPageNumber(), page.getPageSize());
        return PageResponse.from(candidates.search(AccountState.ACTIVE, teams, RESPONDERS, query.strip(), stable));
    }
}
