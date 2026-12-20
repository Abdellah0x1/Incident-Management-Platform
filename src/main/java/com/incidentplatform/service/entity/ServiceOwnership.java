package com.incidentplatform.service.entity;

import com.incidentplatform.common.Exception.ApiException;

import java.util.HashSet;
import java.util.List;

/** A complete, canonical mapping. Only legacy services can lack one. */
public record ServiceOwnership(Long ownerTeamId, List<Long> supportingTeamIds) {
    public ServiceOwnership {
        if (ownerTeamId == null || ownerTeamId <= 0) {
            throw new ApiException("An owning team is required");
        }
        if (supportingTeamIds == null || supportingTeamIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new ApiException("Provide a list of valid supporting team IDs");
        }
        if (supportingTeamIds.contains(ownerTeamId)) {
            throw new ApiException("The owner cannot also be a supporting team");
        }
        if (new HashSet<>(supportingTeamIds).size() != supportingTeamIds.size()) {
            throw new ApiException("Supporting teams must be unique");
        }
        supportingTeamIds = supportingTeamIds.stream().sorted().toList();
    }
}
