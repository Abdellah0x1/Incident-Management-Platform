package com.incidentplatform.incident.emergency;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.InvalidTransitionException;
import com.incidentplatform.common.dto.PageResponse;
import org.springframework.transaction.annotation.Isolation;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import com.incidentplatform.incident.repository.AttachmentRepository;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.service.repository.ServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static com.incidentplatform.incident.emergency.EmergencyGrant.*;

@Service
@Validated
@RequiredArgsConstructor
class EmergencyGrants {
    private final AuthUtils auth;
    private final UserRepository users;
    private final IncidentRepository incidents;
    private final ServiceRepository services;
    private final AttachmentRepository attachments;
    private final JdbcTemplate sql;
    private final EmergencyJournal journal;
    private final Clock clock;

    @Bean
    static Clock emergencyClock() {
        return Clock.systemUTC();
    }

    User admin() {
        var actor = auth.getCurrentUser();
        if (!actor.isPlatformAdmin()) throw new AccessDeniedException("Platform administrator required");
        return actor;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<EmergencyJournal.Entry> history(int page, int size) {
        admin();
        if (page < 0 || size < 1 || size > 50) throw new ApiException("Invalid emergency history page");
        return journal.history(page, size);
    }

    @Transactional
    public Issued issue(@Valid Issue request) {
        var scope = request.scope();
        users.findForUpdate(auth.getCurrentUserId());
        var actor = admin();
        var id = scope.targetId();
        var incident = scope.targetType() == Target.INCIDENT ? incidents.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", id)) : null;
        var service = incident == null ? services.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service", "id", id)) : incident.getService();
        if (service == null || service.getOwnerTeamId() == null) {
            throw new AccessDeniedException("A mapped primary service is required");
        }
        var status = incident == null ? null : incident.getStatus();
        var destination = scope.action().destination();
        if (destination != null && !status.canTransitionTo(destination)) {
            throw new InvalidTransitionException(status, destination);
        }
        if (scope.attachmentId() != null && attachments.findByIdAndIncidentId(scope.attachmentId(), id).isEmpty()) {
            throw new ResourceNotFoundException("Attachment", "id", scope.attachmentId());
        }

        var now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var expiry = now.plus(Duration.ofMinutes(5));
        var grant = UUID.randomUUID();
        sql.update("""
                insert into emergency_grants(id, actor_id, generation, target_type, target_id, action,
                    service_id, source_status, assignee_id, severity, attachment_id, page_number, page_size,
                    issued_at, changed_at, expires_at, state)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ISSUED')
                """, grant, actor.getId(), actor.getSessionGeneration(), scope.targetType().name(), id,
                scope.action().name(), service.getId(), status == null ? null : status.name(), scope.assigneeId(),
                scope.severity() == null ? null : scope.severity().name(), scope.attachmentId(), scope.page(), scope.size(),
                Timestamp.from(now), Timestamp.from(now), Timestamp.from(expiry));
        journal.append(grant, actor.getId(), scope.targetType().name(), id, scope.action().name(),
                now, "ISSUED", request.reason().strip(), null);
        return new Issued(grant, scope, expiry);
    }
}
