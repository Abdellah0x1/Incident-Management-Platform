package com.incidentplatform.incident.dto.response;

import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.sla.dto.response.SlaStatusResponse;

import java.time.LocalDateTime;
import java.util.Set;

public record IncidentResponse(
        Long id,
        String title,
        String description,
        IncidentSeverity severity,
        IncidentStatus status,
        UserSummary assignedTo,
        UserSummary createdBy,
        Long serviceId,
        String serviceTitle,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime acknowledgedAt,
        LocalDateTime resolvedAt,
        LocalDateTime closedAt,
        int commentCount,
        int attachmentCount,
        SlaStatusResponse sla,
        Set<IncidentAction> allowedActions
) {
}
