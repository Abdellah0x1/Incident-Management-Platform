package com.incidentplatform.incident.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.incidentplatform.incident.entity.IncidentStatus;

import java.time.LocalDateTime;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PublicTimelineEvent(Type type, LocalDateTime timestamp, IncidentStatus fromStatus, IncidentStatus toStatus) {
    public enum Type { CREATED, STATUS_CHANGED }
}
