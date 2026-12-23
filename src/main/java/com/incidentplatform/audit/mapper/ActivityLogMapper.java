package com.incidentplatform.audit.mapper;

import com.incidentplatform.audit.dto.ActivityLogDTO;
import com.incidentplatform.audit.entity.ActivityLog;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
public class ActivityLogMapper {

    // Older COMMENT_ADDED rows can contain the full investigation note.
    private static final Map<String, Set<String>> VALUE_ACTIONS = Map.of(
            "Incident", Set.of("CREATED", "UPDATED", "STATUS_CHANGED", "ASSIGNED", "SLA_WARNING", "SLA_BREACHED"),
            "User", Set.of("USER_DEACTIVATED", "USER_REACTIVATED", "PLATFORM_ROLE_CHANGED"),
            "TeamMembership", Set.of("MEMBER_ADDED", "MEMBER_REMOVED", "MEMBER_ROLE_CHANGED"),
            "ServiceOwnership", Set.of("SERVICE_OWNERSHIP_ASSIGNED", "SERVICE_OWNERSHIP_CHANGED"));

    public ActivityLogDTO toDTO(ActivityLog log) {
        boolean values = VALUE_ACTIONS.getOrDefault(log.getEntityType(), Set.of()).contains(log.getAction());
        return new ActivityLogDTO(
                log.getId(),
                log.getAction(),
                log.getEntityType(),
                log.getEntityId(),
                values ? log.getOldValue() : null,
                values ? log.getNewValue() : null,
                log.getActor() != null ? log.getActor().getId() : null,
                log.getActor() != null ? log.getActor().getUsername() : null,
                log.getTimestamp()
        );
    }
}
