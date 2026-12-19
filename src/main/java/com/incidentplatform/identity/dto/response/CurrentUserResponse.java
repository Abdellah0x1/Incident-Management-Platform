package com.incidentplatform.identity.dto.response;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.incidentplatform.team.dto.response.MembershipSummary;

import java.util.List;

public record CurrentUserResponse(@JsonUnwrapped UserResponse user, List<MembershipSummary> memberships) {
}
