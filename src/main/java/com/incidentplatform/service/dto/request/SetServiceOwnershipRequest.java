package com.incidentplatform.service.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record SetServiceOwnershipRequest(
        @NotNull @Positive Long ownerTeamId,
        @NotNull List<@NotNull @Positive Long> supportingTeamIds
) {
    @JsonAnySetter
    public void rejectUnexpectedField(String field, Object value) {
        throw new IllegalArgumentException("Only ownerTeamId and supportingTeamIds are accepted");
    }
}
