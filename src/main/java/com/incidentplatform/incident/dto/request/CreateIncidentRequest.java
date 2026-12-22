package com.incidentplatform.incident.dto.request;

import com.incidentplatform.incident.entity.IncidentSeverity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateIncidentRequest(
        @NotBlank(message = "Title is required")
        @Size(max = 200, message = "Title must not exceed 200 characters")
        String title,

        @NotBlank(message = "Description is required")
        String description,

        @NotNull(message = "Severity is required")
        IncidentSeverity severity,

        @Positive Long assignedToId,
        @NotNull @Positive Long serviceId
) implements IncidentRequest {
}
