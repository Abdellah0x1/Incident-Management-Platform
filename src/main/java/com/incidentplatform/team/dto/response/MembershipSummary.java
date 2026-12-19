package com.incidentplatform.team.dto.response;

import com.incidentplatform.team.entity.TeamRole;

public record MembershipSummary(Long teamId, String teamName, TeamRole teamRole) {
}
