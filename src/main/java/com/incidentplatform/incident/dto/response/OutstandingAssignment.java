package com.incidentplatform.incident.dto.response;

import com.incidentplatform.incident.entity.IncidentStatus;

public record OutstandingAssignment(Long id, String title, IncidentStatus status, Long serviceId) {
}
