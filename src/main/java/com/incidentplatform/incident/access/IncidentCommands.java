package com.incidentplatform.incident.access;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.service.entity.Service;
import com.incidentplatform.service.repository.ServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Locks last through the calling service's transaction. */
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class IncidentCommands {
    private final IncidentRepository incidents;
    private final ServiceRepository services;
    private final UserRepository users;
    private final AuthUtils auth;
    private final IncidentAccessPolicy access;

    public record Creation(Service service, User actor, User assignee) {}
    public record Assignment(Incident incident, User actor, User assignee) {}

    public Creation create(Long serviceId, Long targetId) {
        if (serviceId == null || serviceId <= 0) throw new ApiException("A primary service is required");
        var service = lockService(serviceId);
        var participants = lockParticipants(serviceId, targetId);
        var actor = auth.getCurrentUser();
        if (!access.canCreate(actor, serviceId)) throw new AccessDeniedException("Cannot create incident");
        return new Creation(service, actor, eligibleAssignee(participants, targetId, serviceId));
    }

    public Assignment assign(Long incidentId, Long targetId) {
        var incident = lockIncident(incidentId);
        var serviceId = incident.getService().getId();
        var participants = lockParticipants(serviceId, targetId);
        var actor = auth.getCurrentUser();
        access.requireAction(actor, incident, IncidentAction.ASSIGN);
        return new Assignment(incident, actor, eligibleAssignee(participants, targetId, serviceId));
    }

    public record Authorized(Incident incident, User actor) {}

    public record Locked(Incident incident, Service service, User actor, User assignee) {}

    /** Same lock order and candidate checks as normal commands. This returns data, never a grant. */
    public Locked lockEmergency(Long incidentId, Long serviceId, Long targetId, long actorId, long generation) {
        var incident = incidentId == null ? null : incidents.findForUpdate(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", incidentId));
        if (incident != null && (incident.getService() == null || !serviceId.equals(incident.getService().getId()))) {
            throw new ConflictException("SERVICE_CHANGED", "Primary service changed");
        }
        var service = lockService(serviceId);
        var participants = users.lockParticipants(actorId, targetId == null ? actorId : targetId);
        var actor = auth.getCurrentUser();
        if (actor.getId() != actorId || !actor.isPlatformAdmin()
                || actor.getSessionGeneration() != generation || service.getOwnerTeamId() == null) {
            throw new AccessDeniedException("Emergency access denied");
        }
        return new Locked(incident, service, actor, eligibleAssignee(participants, targetId, serviceId));
    }


    public Authorized require(Long incidentId, IncidentAction action) {
        var command = lockCommand(incidentId);
        access.requireAction(command.actor(), command.incident(), action);
        return command;
    }

    public Authorized transition(Long incidentId, IncidentStatus target) {
        var command = lockCommand(incidentId);
        access.requireTransition(command.actor(), command.incident(), target);
        return command;
    }

    private Authorized lockCommand(Long incidentId) {
        var incident = lockIncident(incidentId);
        users.findForUpdate(auth.getCurrentUserId());
        return new Authorized(incident, auth.getCurrentUser());
    }

    private Incident lockIncident(Long id) {
        var incident = incidents.findForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", id));
        if (incident.getService() == null) throw new AccessDeniedException("Missing primary service");
        lockService(incident.getService().getId());
        return incident;
    }

    private Service lockService(Long id) {
        return services.findForCommand(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service", "id", id));
    }

    // Ownership writers lock the service. Membership and account writers lock the user rows.
    // Check scope before touching a supplied target, then recheck with a fresh session under lock.
    private List<User> lockParticipants(Long serviceId, Long targetId) {
        Long actorId = auth.getCurrentUserId();
        if (targetId != null && !access.hasResponderRole(actorId, serviceId)) {
            throw new AccessDeniedException("Cannot assign on this service");
        }
        return users.lockParticipants(actorId, targetId == null ? actorId : targetId);
    }

    private User eligibleAssignee(List<User> participants, Long id, Long serviceId) {
        if (id == null) return null;
        var candidate = participants.stream().filter(user -> id.equals(user.getId())).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", id));
        if (!candidate.isActive()) {
            throw new ConflictException("INACTIVE_ASSIGNEE", "Choose an active assignee");
        }
        if (!access.canRespond(candidate, serviceId)) {
            throw new ConflictException("INELIGIBLE_ASSIGNEE", "Choose a responder or lead on an operational team");
        }
        return candidate;
    }
}
