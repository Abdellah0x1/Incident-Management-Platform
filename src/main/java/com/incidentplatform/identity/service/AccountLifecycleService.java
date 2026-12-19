package com.incidentplatform.identity.service;

import com.incidentplatform.audit.entity.ActivityLog;
import com.incidentplatform.audit.repository.ActivityLogRepository;
import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.dto.response.AccountStateResponse;
import com.incidentplatform.identity.dto.response.UserResponse;
import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.mapper.UserMapper;
import com.incidentplatform.identity.repository.UserRepository;
import com.incidentplatform.incident.dto.response.OutstandingAssignment;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.repository.IncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
@RequiredArgsConstructor
public class AccountLifecycleService {

    private static final List<IncidentStatus> OUTSTANDING = List.of(
            IncidentStatus.OPEN, IncidentStatus.ACKNOWLEDGED, IncidentStatus.INVESTIGATING);

    private final UserRepository users;
    private final IncidentRepository incidents;
    private final ActivityLogRepository audit;
    private final UserMapper mapper;
    private final AuthUtils auth;
    private final JdbcTemplate sql;

    @Transactional
    public AccountStateResponse changeState(Long id, AccountState desired) {
        User actor = lockAndCheckAdmin();
        User target = lockTarget(id);
        AccountState previous = target.getAccountState();
        if (previous != desired) {
            if (desired == AccountState.INACTIVE) {
                protectLastAdmin(target);
                if (actor.getId().equals(id)) {
                    throw new ConflictException("SELF_DEACTIVATION", "You cannot deactivate your own account");
                }
            }
            target.changeState(desired);
            String action = target.isActive() ? "USER_REACTIVATED" : "USER_DEACTIVATED";
            record(actor, id, action, previous.name(), desired.name());
        }
        long count = incidents.countByAssignedTo_IdAndStatusIn(id, OUTSTANDING);
        return new AccountStateResponse(mapper.toResponse(target), previous != desired, count,
                "/api/users/" + id + "/outstanding-assignments");
    }

    @Transactional
    public UserResponse updatePlatformRole(Long id, PlatformRole role) {
        User actor = lockAndCheckAdmin();
        User target = lockTarget(id);
        if (!target.isActive()) {
            throw new ConflictException("INACTIVE_ACCOUNT", "Reactivate this account before changing its role");
        }
        if (target.getPlatformRole() != role) {
            protectLastAdmin(target);
            record(actor, id, "PLATFORM_ROLE_CHANGED", target.getPlatformRole().name(), role.name());
            target.setPlatformRole(role);
            if (role == PlatformRole.USER && target.getRole() == ROLE.ADMIN) {
                target.setRole(ROLE.VIEWER);
            }
        }
        return mapper.toResponse(target);
    }

    @Transactional(readOnly = true)
    public PageResponse<OutstandingAssignment> outstandingAssignments(Long id, Pageable page) {
        if (!users.existsById(id)) {
            throw new ResourceNotFoundException("User", "id", id);
        }
        return PageResponse.from(incidents.outstandingAssignments(id, OUTSTANDING,
                PageRequest.of(page.getPageNumber(), page.getPageSize())));
    }

    private User lockAndCheckAdmin() {
        // One transaction-scoped key for changes to the active administrator set across replicas.
        sql.execute("select pg_advisory_xact_lock(41004, 1)");
        User actor = auth.getCurrentUser();
        if (!actor.isPlatformAdmin()) {
            throw new AccessDeniedException("Administrator required");
        }
        return actor;
    }

    private User lockTarget(Long id) {
        return users.findForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", id));
    }

    private void protectLastAdmin(User target) {
        if (target.isPlatformAdmin() && users.countByPlatformRoleAndAccountState(PlatformRole.ADMIN, AccountState.ACTIVE) <= 1) {
            throw new ConflictException("LAST_ACTIVE_ADMIN", "At least one administrator must remain active");
        }
    }

    private void record(User actor, Long id, String action, String previous, String next) {
        ActivityLog log = new ActivityLog();
        log.setActor(actor);
        log.setEntityType("User");
        log.setEntityId(id);
        log.setAction(action);
        log.setOldValue(previous);
        log.setNewValue(next);
        audit.save(log);
    }
}
