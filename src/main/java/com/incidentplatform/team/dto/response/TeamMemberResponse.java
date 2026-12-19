package com.incidentplatform.team.dto.response;

import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.team.entity.TeamRole;

public record TeamMemberResponse(Long id, String username, String email, TeamRole teamRole, AccountState accountState) {
}
