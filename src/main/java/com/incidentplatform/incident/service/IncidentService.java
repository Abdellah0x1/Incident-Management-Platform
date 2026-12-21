package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.common.Exception.InvalidTransitionException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import com.incidentplatform.incident.access.IncidentAccessPolicy;
import com.incidentplatform.incident.dto.request.CreateIncidentRequest;
import com.incidentplatform.incident.dto.request.UpdateIncidentRequest;
import com.incidentplatform.incident.dto.response.IncidentResponse;
import com.incidentplatform.incident.dto.response.IncidentSummaryResponse;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.event.IncidentAssignedEvent;
import com.incidentplatform.incident.event.IncidentCreatedEvent;
import com.incidentplatform.incident.event.IncidentDeletedEvent;
import com.incidentplatform.incident.event.IncidentStatusChangedEvent;
import com.incidentplatform.incident.event.IncidentUpdatedEvent;
import com.incidentplatform.incident.mapper.IncidentMapper;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.incident.spec.IncidentSpecifications;
import com.incidentplatform.service.dto.response.ServiceChoice;
import com.incidentplatform.service.repository.ServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class IncidentService {

    private final IncidentRepository incidentRepository;
    private final UserRepository userRepository;
    private final ServiceRepository serviceRepository;
    private final IncidentMapper mapper;
    private final AuthUtils authUtils;
    private final ApplicationEventPublisher eventPublisher;
    private final IncidentAccessPolicy access;

    @Transactional(readOnly = true)
    public PageResponse<ServiceChoice> creationServices(String query, Pageable page) {
        return PageResponse.from(access.creationServices(authUtils.getCurrentUser(), query, page));
    }

    @Transactional
    public IncidentResponse createIncident(CreateIncidentRequest request) {
        User assignee = request.assignedToId() == null ? null : activeAssignee(request.assignedToId());
        User currentUser = authUtils.getCurrentUser();

        Incident incident = new Incident();
        incident.setTitle(request.title());
        incident.setDescription(request.description());
        incident.setSeverity(request.severity());
        incident.setStatus(IncidentStatus.OPEN);
        incident.setCreatedBy(currentUser);

        incident.setAssignedTo(assignee);
        if (request.serviceId() != null) {
            incident.setService(findServiceOrThrow(request.serviceId()));
        }

        Incident saved = incidentRepository.save(incident);
        eventPublisher.publishEvent(new IncidentCreatedEvent(saved, currentUser));
        return detail(saved, currentUser);
    }

    @Transactional(readOnly = true)
    public IncidentResponse getIncident(Long incidentId) {
        return detail(findIncidentOrThrow(incidentId), authUtils.getCurrentUser());
    }

    private IncidentResponse detail(Incident incident, User actor) {
        return mapper.toResponse(incident, null, access.allowedActions(actor, incident.getId()));
    }

    @Transactional(readOnly = true)
    public PageResponse<IncidentSummaryResponse> searchIncidents(
            IncidentStatus status,
            IncidentSeverity severity,
            Long assignedToId,
            Long serviceId,
            LocalDateTime from,
            LocalDateTime to,
            String keyword,
            Pageable pageable) {
        Specification<Incident> spec = Specification.allOf(
                IncidentSpecifications.hasStatus(status),
                IncidentSpecifications.hasSeverity(severity),
                IncidentSpecifications.assignedTo(assignedToId),
                IncidentSpecifications.forService(serviceId),
                IncidentSpecifications.createdBetween(from, to),
                IncidentSpecifications.searchKeyword(keyword)
        );
        Page<IncidentSummaryResponse> page = incidentRepository.findAll(spec, pageable).map(mapper::toSummary);
        return PageResponse.from(page);
    }

    @Transactional
    public IncidentResponse updateIncident(Long incidentId, UpdateIncidentRequest request) {
        Incident incident = findIncidentOrThrow(incidentId);

        if (request.title() != null && !request.title().isBlank()) {
            incident.setTitle(request.title());
        }
        if (request.description() != null) {
            incident.setDescription(request.description());
        }
        if (request.severity() != null) {
            incident.setSeverity(request.severity());
        }
        if (request.serviceId() != null) {
            incident.setService(findServiceOrThrow(request.serviceId()));
        }

        Incident saved = incidentRepository.save(incident);
        User actor = authUtils.getCurrentUser();
        eventPublisher.publishEvent(new IncidentUpdatedEvent(saved, actor, saved.getTitle()));
        return detail(saved, actor);
    }

    @Transactional
    public IncidentResponse transitionStatus(Long incidentId, IncidentStatus targetStatus) {
        Incident incident = findIncidentOrThrow(incidentId);
        IncidentStatus currentStatus = incident.getStatus();

        if (!currentStatus.canTransitionTo(targetStatus)) {
            throw new InvalidTransitionException(currentStatus, targetStatus);
        }

        incident.setStatus(targetStatus);
        recordTransitionTimestamp(incident, targetStatus);

        Incident saved = incidentRepository.save(incident);
        User actor = authUtils.getCurrentUser();
        eventPublisher.publishEvent(new IncidentStatusChangedEvent(saved, currentStatus, targetStatus, actor));
        return detail(saved, actor);
    }

    @Transactional
    public IncidentResponse assignIncident(Long incidentId, Long assignedToId) {
        Incident incident = findIncidentOrThrow(incidentId);
        User previousAssignee = incident.getAssignedTo();
        User newAssignee = assignedToId != null ? activeAssignee(assignedToId) : null;
        incident.setAssignedTo(newAssignee);

        Incident saved = incidentRepository.save(incident);
        User actor = authUtils.getCurrentUser();
        eventPublisher.publishEvent(new IncidentAssignedEvent(saved, previousAssignee, newAssignee, actor));
        return detail(saved, actor);
    }

    @Transactional
    public void deleteIncident(Long incidentId) {
        Incident incident = findIncidentOrThrow(incidentId);
        String title = incident.getTitle();
        eventPublisher.publishEvent(new IncidentDeletedEvent(incidentId, title, authUtils.getCurrentUser()));
        incidentRepository.delete(incident);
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

    private User activeAssignee(Long userId) {
        User user = userRepository.findForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));
        if (!user.isActive()) {
            throw new ConflictException("INACTIVE_ASSIGNEE", "Choose an active assignee");
        }
        return user;
    }

    private com.incidentplatform.service.entity.Service findServiceOrThrow(Long serviceId) {
        return serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service", "id", serviceId));
    }
}
