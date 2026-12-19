package com.incidentplatform.team.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.incidentplatform.team.entity.TeamRole;
import jakarta.validation.constraints.NotNull;

public record SetMembershipRequest(@NotNull TeamRole teamRole) {
    @JsonAnySetter
    public void rejectUnexpectedField(String field, Object value) {
        throw new IllegalArgumentException("Only teamRole is accepted");
    }
}
