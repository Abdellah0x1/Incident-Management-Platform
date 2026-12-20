package com.incidentplatform.service.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.incidentplatform.service.entity.ServiceStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateServiceStatusRequest(
        @NotNull(message = "Service status is required")
        ServiceStatus status
) {
    @JsonAnySetter
    public void rejectUnexpectedField(String field, Object value) {
        throw new IllegalArgumentException("Unexpected field in service update");
    }
}
