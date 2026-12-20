package com.incidentplatform.service.service;

import com.incidentplatform.audit.entity.ActivityLog;
import com.incidentplatform.audit.repository.ActivityLogRepository;
import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import com.incidentplatform.service.dto.request.CreateServiceRequest;
import com.incidentplatform.service.dto.request.SetServiceOwnershipRequest;
import com.incidentplatform.service.dto.response.ServiceResponse;
import com.incidentplatform.service.entity.Service;
import com.incidentplatform.service.entity.ServiceOwnership;
import com.incidentplatform.service.mapper.ServiceMapper;
import com.incidentplatform.service.repository.ServiceRepository;
import com.incidentplatform.team.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
@Transactional
public class ServiceOwnershipService {
    private final ServiceRepository services;
    private final TeamRepository teams;
    private final UserRepository users;
    private final AuthUtils auth;
    private final ActivityLogRepository audit;
    private final ObjectMapper json;
    private final ServiceMapper mapper;

    public ServiceResponse create(CreateServiceRequest request) {
        if (services.existsByTitleIgnoreCase(request.title())) {
            throw new ApiException("Service with title '" + request.title() + "' already exists");
        }
        var ownership = new ServiceOwnership(request.ownerTeamId(),
                request.supportingTeamIds() == null ? List.of() : request.supportingTeamIds());
        User actor = lockTeamsAndCheckAdmin(ownership);
        var service = new Service();
        service.setTitle(request.title());
        service.setDescription(request.description());
        if (request.status() != null) {
            service.setStatus(request.status());
        }
        service.assignOwnership(ownership);
        services.save(service);
        record(actor, service.getId(), null, ownership);
        return mapper.toResponse(service);
    }

    public ServiceResponse replace(Long serviceId, SetServiceOwnershipRequest request) {
        var next = new ServiceOwnership(request.ownerTeamId(), request.supportingTeamIds());
        var service = services.findForUpdate(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service", "id", serviceId));
        User actor = lockTeamsAndCheckAdmin(next);
        var previous = service.ownership();
        if (!next.equals(previous)) {
            service.assignOwnership(next);
            record(actor, serviceId, previous, next);
        }
        return mapper.toResponse(service);
    }

    private User lockTeamsAndCheckAdmin(ServiceOwnership ownership) {
        // Shared locks in ID order protect both kinds of link against concurrent team deletion.
        var ids = new ArrayList<>(ownership.supportingTeamIds());
        ids.add(ownership.ownerTeamId());
        if (teams.lockForServiceMapping(ids).size() != ids.size()) {
            throw new ApiException("One or more selected teams do not exist");
        }
        users.findForUpdate(auth.getCurrentUserId());
        User actor = auth.getCurrentUser();
        if (!actor.isPlatformAdmin()) {
            throw new AccessDeniedException("Platform administrator required");
        }
        return actor;
    }

    private void record(User actor, Long serviceId, ServiceOwnership previous, ServiceOwnership next) {
        var entry = new ActivityLog();
        entry.setActor(actor);
        entry.setEntityType("ServiceOwnership");
        entry.setEntityId(serviceId);
        entry.setAction(previous == null ? "SERVICE_OWNERSHIP_ASSIGNED" : "SERVICE_OWNERSHIP_CHANGED");
        entry.setOldValue(previous == null ? null : json.writeValueAsString(previous));
        entry.setNewValue(json.writeValueAsString(next));
        audit.save(entry);
    }
}
