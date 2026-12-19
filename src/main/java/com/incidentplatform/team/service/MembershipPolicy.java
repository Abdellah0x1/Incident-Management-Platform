package com.incidentplatform.team.service;

import com.incidentplatform.identity.entity.User;
import com.incidentplatform.team.entity.TeamRole;
import org.springframework.security.access.AccessDeniedException;

record MembershipPolicy(User actor, TeamRole actorRole) {
    void requireManager() {
        if (!actor.isPlatformAdmin() && actorRole != TeamRole.TEAM_LEAD) {
            throw new AccessDeniedException("Team management permission required");
        }
    }

    void requireChange(Long targetId, TeamRole current, TeamRole requested) {
        requireManager();
        if (actor.getId().equals(targetId)) {
            throw new AccessDeniedException("You cannot change your own membership");
        }
        if (!actor.isPlatformAdmin() && (current == TeamRole.TEAM_LEAD || requested == TeamRole.TEAM_LEAD)) {
            throw new AccessDeniedException("Only platform administrators can manage leads");
        }
    }
}
