package com.incidentplatform.incident.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Positive;

public record AssignIncidentRequest(
        @JsonProperty(required = true) @Positive Long assignedToId
) implements IncidentRequest {
}
