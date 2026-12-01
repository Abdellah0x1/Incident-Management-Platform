package com.incidentplatform.sla.dto.request;

import com.incidentplatform.incident.entity.IncidentSeverity;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record SlaRuleRequest(
        @NotNull(message = "Severity is required")
        IncidentSeverity severity,

        @Positive(message = "Response minutes must be positive")
        long responseMinutes,

        @Positive(message = "Resolution minutes must be positive")
        long resolutionMinutes,

        @Min(value = 1, message = "Warning percent must be at least 1")
        @Max(value = 99, message = "Warning percent must be at most 99")
        int warningPercent
) {
}
