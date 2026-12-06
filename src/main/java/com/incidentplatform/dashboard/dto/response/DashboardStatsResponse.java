package com.incidentplatform.dashboard.dto.response;

import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.service.entity.ServiceStatus;

import java.util.Map;

public record DashboardStatsResponse(
        long totalIncidents,
        long activeIncidents,
        long closedOrResolvedIncidents,
        Map<IncidentStatus, Long> incidentsByStatus,
        Map<IncidentSeverity, Long> incidentsBySeverity,
        Map<ServiceStatus, Long> servicesByStatus,
        long slaWarningCount,
        long slaBreachedCount,
        Double averageResolutionMinutes
) {
}
