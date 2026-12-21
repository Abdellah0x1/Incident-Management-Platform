package com.incidentplatform.incident.access;

import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.team.entity.TeamRole;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import static com.incidentplatform.incident.entity.IncidentStatus.*;

/** Capabilities on an existing incident. Status changes also require a legal transition. */
public enum IncidentAction {
    READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE,
    READ_COMMENTS, READ_ATTACHMENTS, DOWNLOAD_ATTACHMENT, READ_AUDIT,
    EDIT, ASSIGN, CHANGE_SEVERITY, COMMENT, UPLOAD_ATTACHMENT,
    ACKNOWLEDGE, INVESTIGATE, RESOLVE, REOPEN, CLOSE;

    static Set<IncidentAction> permitted(IncidentStatus status, Collection<TeamRole> scopedRoles) {
        var actions = EnumSet.of(READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE);
        if (scopedRoles.stream().anyMatch(TeamRole::canRespond)) {
            actions.addAll(EnumSet.of(READ_COMMENTS, READ_ATTACHMENTS, DOWNLOAD_ATTACHMENT, READ_AUDIT,
                    EDIT, ASSIGN, CHANGE_SEVERITY, COMMENT, UPLOAD_ATTACHMENT));
            if (status.canTransitionTo(ACKNOWLEDGED)) actions.add(ACKNOWLEDGE);
            if (status.canTransitionTo(INVESTIGATING)) actions.add(INVESTIGATE);
            if (status.canTransitionTo(RESOLVED)) actions.add(RESOLVE);
            if (status.canTransitionTo(OPEN)) actions.add(REOPEN);
            if (scopedRoles.contains(TeamRole.TEAM_LEAD) && status.canTransitionTo(CLOSED)) {
                actions.add(CLOSE);
            }
        }
        return Collections.unmodifiableSet(actions);
    }
}
