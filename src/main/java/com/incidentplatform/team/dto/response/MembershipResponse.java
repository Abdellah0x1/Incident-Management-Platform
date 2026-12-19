package com.incidentplatform.team.dto.response;

import com.incidentplatform.team.entity.TeamRole;

import java.time.Instant;

public record MembershipResponse(Long teamId, Long userId, TeamRole teamRole, Long changedBy, Instant changedAt) {
}
