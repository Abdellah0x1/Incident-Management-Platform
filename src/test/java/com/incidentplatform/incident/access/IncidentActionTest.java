package com.incidentplatform.incident.access;

import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.team.entity.TeamRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;

import static com.incidentplatform.incident.access.IncidentAction.*;
import static org.junit.jupiter.api.Assertions.*;

class IncidentActionTest {

    @ParameterizedTest
    @CsvSource({
            "OPEN, REOPEN",
            "CLOSED, CLOSE",
            "INVESTIGATING, INVESTIGATE",
            "ACKNOWLEDGED, ACKNOWLEDGE",
            "RESOLVED, RESOLVE"
    })
    void mapTargetStatusToAction(IncidentStatus targetStatus, IncidentAction expectedAction) {
        assertEquals(expectedAction, IncidentAction.forTargetStatus(targetStatus));
    }

    @Test
    void noMembershipGrantsOnlyPublicActions() {
        var actions = IncidentAction.grantedByRoles(Set.of());
        assertEquals(Set.of(READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE), actions);
    }

    @Test
    void observerGrantsOnlyPublicActions() {
        var actions = IncidentAction.grantedByRoles(Set.of(TeamRole.OBSERVER));
        assertEquals(Set.of(READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE), actions);
    }

    @Test
    void responderCanResolveButCannotClose() {
        var actions = IncidentAction.grantedByRoles(Set.of(TeamRole.RESPONDER));

        assertTrue(actions.contains(RESOLVE));
        assertTrue(actions.contains(COMMENT));
        assertTrue(actions.contains(DOWNLOAD_ATTACHMENT));
        assertFalse(actions.contains(CLOSE));
    }

    @Test
    void teamLeadCanClose() {
        var actions = IncidentAction.grantedByRoles(Set.of(TeamRole.TEAM_LEAD));
        assertTrue(actions.contains(CLOSE));
    }

    @Test
    void multipleRolesPreserveLeadPermissions() {
        var actions = IncidentAction.grantedByRoles(Set.of(TeamRole.OBSERVER, TeamRole.TEAM_LEAD));
        assertTrue(actions.contains(CLOSE));
    }
}
