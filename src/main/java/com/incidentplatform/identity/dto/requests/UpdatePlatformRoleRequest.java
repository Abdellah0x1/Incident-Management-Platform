package com.incidentplatform.identity.dto.requests;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.incidentplatform.identity.entity.PlatformRole;
import jakarta.validation.constraints.NotNull;

public record UpdatePlatformRoleRequest(@NotNull PlatformRole platformRole) {
    @JsonAnySetter
    public void rejectUnexpectedField(String field, Object value) {
        throw new IllegalArgumentException("Only platformRole is accepted");
    }
}
