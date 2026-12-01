package com.incidentplatform.sla.dto.response;

import com.incidentplatform.incident.entity.IncidentSeverity;

public record SlaRuleResponse(
        Long id,
        IncidentSeverity severity,
        long responseMinutes,
        long resolutionMinutes,
        int warningPercent
) {
}
