package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.access.IncidentAccessPolicy;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.access.IncidentCommands;
import com.incidentplatform.incident.emergency.EmergencyPermit;
import com.incidentplatform.incident.dto.request.CreateIncidentRequest;
import com.incidentplatform.incident.dto.request.UpdateIncidentRequest;
import com.incidentplatform.incident.dto.response.IncidentResponse;
import com.incidentplatform.incident.dto.response.IncidentSummaryResponse;
import com.incidentplatform.incident.dto.response.InvestigationSummary;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.event.IncidentAssignedEvent;
import com.incidentplatform.incident.event.IncidentCreatedEvent;
import com.incidentplatform.incident.event.IncidentStatusChangedEvent;
import com.incidentplatform.incident.event.IncidentUpdatedEvent;
import com.incidentplatform.incident.mapper.IncidentMapper;
import com.incidentplatform.incident.repository.AttachmentRepository;
import com.incidentplatform.incident.repository.CommentRepository;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.incident.spec.IncidentSpecifications;
import com.incidentplatform.service.dto.response.ServiceChoice;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class IncidentService {

    // A caller-controlled association sort can join private collections into public pages.
    private static final Set<String> PUBLIC_SORTS = Set.of("id", "title", "severity", "status", "createdAt",
            "updatedAt", "acknowledgedAt", "resolvedAt", "closedAt", "assignedTo.username", "createdBy.username",
            "service.title");

    private final IncidentRepository incidentRepository;
    private final IncidentCommands commands;
    private final IncidentMapper mapper;
    private final AuthUtils authUtils;
    private final ApplicationEventPublisher eventPublisher;
    private final IncidentAccessPolicy access;
    private final CommentRepository comments;
    private final AttachmentRepository attachments;

    @Transactional(readOnly = true)
    public PageResponse<ServiceChoice> creationServices(String query, Pageable page) {
        return PageResponse.from(access.creationServices(authUtils.getCurrentUser(), query, page));
    }

    @Transactional
    public IncidentResponse createIncident(CreateIncidentRequest request) {
        return create(request, commands.create(request.serviceId(), request.assignedToId()));
    }

    private IncidentResponse create(CreateIncidentRequest request, IncidentCommands.Creation creation) {
        User currentUser = creation.actor();

        Incident incident = new Incident();
        incident.setTitle(request.title());
        incident.setDescription(request.description());
        incident.setSeverity(request.severity());
        incident.setStatus(IncidentStatus.OPEN);
        incident.setCreatedBy(currentUser);

        incident.setAssignedTo(creation.assignee());
        incident.setService(creation.service());

        Incident saved = incidentRepository.save(incident);
        eventPublisher.publishEvent(new IncidentCreatedEvent(saved, currentUser));
        return detail(saved, currentUser);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public IncidentResponse getIncident(Long incidentId) {
        return detail(findIncidentOrThrow(incidentId), authUtils.getCurrentUser());
    }

    private IncidentResponse detail(Incident incident, User actor) {
        var id = incident.getId();
        var actions = access.allowedActions(actor, id);
        Long commentCount = actions.contains(IncidentAction.READ_COMMENTS) ? comments.countByIncidentId(id) : null;
        Long fileCount = actions.contains(IncidentAction.READ_ATTACHMENTS) ? attachments.countByIncidentId(id) : null;
        var investigation = commentCount == null && fileCount == null
                ? null : new InvestigationSummary(commentCount, fileCount);
        return mapper.toResponse(incident, null, investigation, actions);
    }

    @Transactional(readOnly = true)
    public PageResponse<IncidentSummaryResponse> searchIncidents(
            IncidentStatus status,
            IncidentSeverity severity,
            Long assignedToId,
            Long serviceId,
            Long teamId,
            LocalDateTime from,
            LocalDateTime to,
            String keyword,
            Pageable pageable) {
        if (teamId != null && teamId <= 0) throw new ApiException("teamId must be positive");
        for (var order : pageable.getSort()) {
            if (!PUBLIC_SORTS.contains(order.getProperty())) throw new ApiException("Unsupported incident sort field");
        }
        Specification<Incident> spec = Specification.allOf(
                IncidentSpecifications.hasStatus(status),
                IncidentSpecifications.hasSeverity(severity),
                IncidentSpecifications.assignedTo(assignedToId),
                IncidentSpecifications.forService(serviceId),
                IncidentSpecifications.forTeam(teamId),
                IncidentSpecifications.createdBetween(from, to),
                IncidentSpecifications.searchKeyword(keyword)
        );
        Page<IncidentSummaryResponse> page = incidentRepository.findAll(spec, pageable).map(mapper::toSummary);
        return PageResponse.from(page);
    }

    @Transactional
    public IncidentResponse updateIncident(Long incidentId, UpdateIncidentRequest request) {
        var command = commands.require(incidentId, IncidentAction.EDIT);
        Incident incident = command.incident();
        User actor = command.actor();
        if (request.getServiceId() != null && !request.getServiceId().equals(incident.getService().getId())) {
            throw new ConflictException("PRIMARY_SERVICE_IMMUTABLE", "Cannot change the primary service through an edit");
        }
        if (request.getSeverity() != null && request.getSeverity() != incident.getSeverity()) {
            access.requireAction(actor, incident, IncidentAction.CHANGE_SEVERITY);
            incident.setSeverity(request.getSeverity());
        }
        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            incident.setTitle(request.getTitle());
        }
        if (request.getDescription() != null) {
            incident.setDescription(request.getDescription());
        }

        return saveEdit(incident, actor);
    }

    public IncidentResponse emergency(EmergencyPermit permit, String title, String description) {
        var scope = permit.scope();
        var command = permit.require(scope.action());
        var actor = command.actor();
        var incident = command.incident();
        return switch (scope.action()) {
            case CREATE -> create(new CreateIncidentRequest(title, description, scope.severity(),
                            scope.assigneeId(), scope.targetId()),
                    new IncidentCommands.Creation(command.service(), actor, command.assignee()));
            case ASSIGN -> assign(new IncidentCommands.Assignment(incident, actor, command.assignee()));
            case CHANGE_SEVERITY -> {
                incident.setSeverity(scope.severity());
                yield saveEdit(incident, actor);
            }
            case EDIT -> {
                if (title != null) incident.setTitle(title);
                if (description != null) incident.setDescription(description);
                yield saveEdit(incident, actor);
            }
            case ACKNOWLEDGE, INVESTIGATE, RESOLVE, REOPEN, CLOSE ->
                    transition(new IncidentCommands.Authorized(incident, actor), scope.action().destination());
            default -> throw new AccessDeniedException("Unsupported incident command");
        };
    }

    private IncidentResponse saveEdit(Incident incident, User actor) {
        Incident saved = incidentRepository.save(incident);
        eventPublisher.publishEvent(new IncidentUpdatedEvent(saved, actor, saved.getTitle()));
        return detail(saved, actor);
    }

    @Transactional
    public IncidentResponse transitionStatus(Long incidentId, IncidentStatus targetStatus) {
        return transition(commands.transition(incidentId, targetStatus), targetStatus);
    }

    private IncidentResponse transition(IncidentCommands.Authorized command, IncidentStatus targetStatus) {
        Incident incident = command.incident();
        User actor = command.actor();
        IncidentStatus currentStatus = incident.getStatus();
        incident.setStatus(targetStatus);
        recordTransitionTimestamp(incident, targetStatus);

        Incident saved = incidentRepository.save(incident);
        eventPublisher.publishEvent(new IncidentStatusChangedEvent(saved, currentStatus, targetStatus, actor));
        return detail(saved, actor);
    }

    @Transactional
    public IncidentResponse assignIncident(Long incidentId, Long assignedToId) {
        return assign(commands.assign(incidentId, assignedToId));
    }

    private IncidentResponse assign(IncidentCommands.Assignment assignment) {
        Incident incident = assignment.incident();
        User previousAssignee = incident.getAssignedTo();
        User newAssignee = assignment.assignee();
        incident.setAssignedTo(newAssignee);

        Incident saved = incidentRepository.save(incident);
        User actor = assignment.actor();
        eventPublisher.publishEvent(new IncidentAssignedEvent(saved, previousAssignee, newAssignee, actor));
        return detail(saved, actor);
    }

    public void deleteIncident(Long incidentId) {
        throw new AccessDeniedException("Incident deletion is disabled");
    }

    private void recordTransitionTimestamp(Incident incident, IncidentStatus targetStatus) {
        LocalDateTime now = LocalDateTime.now();
        switch (targetStatus) {
            case ACKNOWLEDGED -> incident.setAcknowledgedAt(now);
            case RESOLVED -> incident.setResolvedAt(now);
            case CLOSED -> incident.setClosedAt(now);
            case OPEN -> {
                incident.setResolvedAt(null);
                incident.setClosedAt(null);
            }
            case INVESTIGATING -> {
                if (incident.getAcknowledgedAt() == null) {
                    incident.setAcknowledgedAt(now);
                }
            }
        }
    }

    private Incident findIncidentOrThrow(Long incidentId) {
        return incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", incidentId));
    }
}
