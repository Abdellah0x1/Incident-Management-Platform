package com.incidentplatform.incident.access;

import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.team.entity.TeamRole;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Capabilities on an existing incident. Status changes also require a legal transition. */
public enum IncidentAction {
    READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE,
    READ_COMMENTS, READ_ATTACHMENTS, DOWNLOAD_ATTACHMENT, READ_AUDIT,
    EDIT, ASSIGN, CHANGE_SEVERITY, COMMENT, UPLOAD_ATTACHMENT,
    ACKNOWLEDGE, INVESTIGATE, RESOLVE, REOPEN, CLOSE;

    static Set<IncidentAction> permitted(IncidentStatus status, Collection<TeamRole> scopedRoles) {
        var actions = EnumSet.copyOf(grantedByRoles(scopedRoles));
        for (IncidentStatus target : IncidentStatus.values()) {
            if (!status.canTransitionTo(target)) {
                actions.remove(forTargetStatus(target));
            }
        }

        return Collections.unmodifiableSet(actions);
    }

    static IncidentAction forTargetStatus(IncidentStatus target) {
        return switch (target) {
            case OPEN -> REOPEN;
            case CLOSED -> CLOSE;
            case INVESTIGATING -> INVESTIGATE;
            case RESOLVED -> RESOLVE;
            case ACKNOWLEDGED -> ACKNOWLEDGE;
        };
    }

    static Set<IncidentAction> grantedByRoles(Collection<TeamRole> scopedRoles) {
        var actions = EnumSet.of(READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE);

        if (scopedRoles.stream().anyMatch(TeamRole::canRespond)) {
            actions.addAll(EnumSet.of(READ_COMMENTS, READ_ATTACHMENTS, DOWNLOAD_ATTACHMENT, READ_AUDIT,
                    EDIT, ASSIGN, CHANGE_SEVERITY, COMMENT, UPLOAD_ATTACHMENT,
                    ACKNOWLEDGE, INVESTIGATE, RESOLVE, REOPEN));
        }
        if (scopedRoles.contains(TeamRole.TEAM_LEAD)) {
            actions.add(CLOSE);
        }

        return Collections.unmodifiableSet(actions);
    }
}
