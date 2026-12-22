package com.incidentplatform.incident.access;

import com.incidentplatform.common.Exception.InvalidTransitionException;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.service.ServiceTeamLookup;
import com.incidentplatform.service.dto.response.ServiceChoice;
import com.incidentplatform.team.TeamMembershipLookup;
import com.incidentplatform.team.dto.response.MembershipSummary;
import com.incidentplatform.team.entity.TeamRole;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.stream.Collectors;

/** The caller supplies the active account loaded by AuthUtils, never request claims. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IncidentAccessPolicy {
    private final IncidentRepository incidents;
    private final ServiceTeamLookup services;
    private final TeamMembershipLookup memberships;

    public boolean allows(User actor, IncidentAction action, Long incidentId) {
        return action != null && allowedActions(actor, incidentId).contains(action);
    }

    public Set<IncidentAction> allowedActions(User actor, Long incidentId) {
        if (!active(actor) || incidentId == null) return Set.of();
        return incidents.findById(incidentId)
                .map(incident -> IncidentAction.permitted(incident.getStatus(), rolesForIncident(actor, incident)))
                .orElseGet(Set::of);
    }

    public void requireAction(User actor, Incident incident, IncidentAction action) {
        if (!active(actor) || !IncidentAction.permitted(incident.getStatus(), rolesForIncident(actor, incident))
                .contains(action)) {
            throw new AccessDeniedException("Incident action denied");
        }
    }

    public void requireTransition(User actor, Incident incident, IncidentStatus target) {
        // Check role first so a forbidden action stays 403 even for an illegal transition.
        if (!active(actor) || !IncidentAction.grantedByRoles(rolesForIncident(actor, incident))
                .contains(IncidentAction.forTargetStatus(target))) {
            throw new AccessDeniedException("Incident transition denied");
        }
        if (!incident.getStatus().canTransitionTo(target)) {
            throw new InvalidTransitionException(incident.getStatus(), target);
        }
    }

    private Set<TeamRole> rolesForIncident(User actor, Incident incident) {
        var service = incident.getService();
        return rolesFor(actor.getId(), service == null ? null : service.getId());
    }

    public boolean canSubmitReport(User actor) {
        return active(actor);
    }

    public boolean canCreate(User actor, Long serviceId) {
        return canRespond(actor, serviceId);
    }

    public boolean canRespond(User user, Long serviceId) {
        return active(user) && hasResponderRole(user.getId(), serviceId);
    }

    boolean hasResponderRole(Long userId, Long serviceId) {
        return rolesFor(userId, serviceId).stream().anyMatch(TeamRole::canRespond);
    }

    public boolean canTriageService(User actor, Long serviceId) {
        return canCreate(actor, serviceId);
    }

    public Page<ServiceChoice> creationServices(User actor, String query, Pageable page) {
        var stable = PageRequest.of(page.getPageNumber(), page.getPageSize());
        if (!active(actor)) return Page.empty(stable);
        var teams = memberships.forUser(actor.getId()).stream()
                .filter(m -> m.teamRole().canRespond())
                .map(MembershipSummary::teamId)
                .collect(Collectors.toSet());
        if (teams.isEmpty()) return Page.empty(stable);
        return services.mappedServices(teams, query.strip(), stable);
    }

    private Set<TeamRole> rolesFor(Long userId, Long serviceId) {
        if (serviceId == null) return Set.of();
        var teams = services.operationalTeamIds(serviceId);
        if (teams.isEmpty()) return Set.of();
        return memberships.forUser(userId).stream()
                .filter(m -> teams.contains(m.teamId()))
                .map(MembershipSummary::teamRole)
                .collect(Collectors.toSet());
    }

    private boolean active(User actor) {
        return actor != null && actor.getId() != null && actor.isActive();
    }
}
