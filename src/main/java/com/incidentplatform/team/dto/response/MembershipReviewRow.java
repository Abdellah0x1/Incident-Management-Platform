package com.incidentplatform.team.dto.response;

import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.team.entity.TeamRole;

public record MembershipReviewRow(Long userId, AccountState accountState, ROLE legacyRole,
                                  PlatformRole platformRole, Long teamId, TeamRole teamRole, Reason reason) {
    public enum Reason {
        MIGRATED_OBSERVER, MANAGER_WITHOUT_TEAM, INACTIVE_MEMBERSHIP, NO_ACTIVE_LEAD
    }
}
