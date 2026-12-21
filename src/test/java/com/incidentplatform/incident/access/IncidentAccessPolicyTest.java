package com.incidentplatform.incident.access;

import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.service.ServiceTeamLookup;
import com.incidentplatform.service.entity.Service;
import com.incidentplatform.team.TeamMembershipLookup;
import com.incidentplatform.team.dto.response.MembershipSummary;
import com.incidentplatform.team.entity.TeamRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.incidentplatform.incident.access.IncidentAction.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IncidentAccessPolicyTest {
    private final IncidentRepository incidents = mock(IncidentRepository.class);
    private final ServiceTeamLookup services = mock(ServiceTeamLookup.class);
    private final TeamMembershipLookup memberships = mock(TeamMembershipLookup.class);
    private final IncidentAccessPolicy policy = new IncidentAccessPolicy(incidents, services, memberships);
    private final User actor = new User();
    private final Incident incident = new Incident();

    @BeforeEach
    void setup() {
        actor.setId(102L);
        actor.setRole(ROLE.INCIDENT_MANAGER);
        var service = new Service();
        service.setId(301L);
        incident.setService(service);
        when(incidents.findById(401L)).thenReturn(Optional.of(incident));
        when(services.operationalTeamIds(301L)).thenReturn(Set.of(201L, 203L));
        when(services.operationalTeamIds(302L)).thenReturn(Set.of(202L));
    }

    @ParameterizedTest
    @CsvSource({
            "USER,  ,         , false, false",
            "USER,  201, OBSERVER, false, false",
            "USER,  201, RESPONDER, true, false",
            "USER,  203, RESPONDER, true, false",
            "USER,  201, TEAM_LEAD, true, true",
            "USER,  203, TEAM_LEAD, true, true",
            "USER,  202, TEAM_LEAD, false, false",
            "ADMIN, ,         , false, false",
            "ADMIN, 203, RESPONDER, true, false"
    })
    void routinePermissions(PlatformRole platform, Long team, TeamRole role, boolean responds, boolean leads) {
        actor.setPlatformRole(platform);
        if (platform == PlatformRole.ADMIN) actor.setRole(ROLE.ADMIN);
        if (team != null) {
            when(memberships.forUser(102L)).thenReturn(List.of(new MembershipSummary(team, "Team", role)));
        }
        assertTrue(policy.canSubmitReport(actor));
        assertEquals(responds, policy.canCreate(actor, 301L));
        assertEquals(responds, policy.canTriageService(actor, 301L));
        for (var state : IncidentStatus.values()) {
            incident.setStatus(state);
            var expected = EnumSet.of(READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE);
            if (responds) {
                expected.addAll(EnumSet.of(READ_COMMENTS, READ_ATTACHMENTS, DOWNLOAD_ATTACHMENT, READ_AUDIT,
                        EDIT, ASSIGN, CHANGE_SEVERITY, COMMENT, UPLOAD_ATTACHMENT));
                switch (state) {
                    case OPEN -> expected.add(ACKNOWLEDGE);
                    case ACKNOWLEDGED -> expected.add(INVESTIGATE);
                    case INVESTIGATING -> expected.add(RESOLVE);
                    case RESOLVED -> expected.add(REOPEN);
                    case CLOSED -> { }
                }
            }
            if (leads && state != IncidentStatus.CLOSED) expected.add(CLOSE);
            assertEquals(expected, policy.allowedActions(actor, 401L), state.name());
        }
    }

    @Test
    void dualRoleNeverBorrowsALeadGrantFromAnotherService() {
        when(memberships.forUser(102L)).thenReturn(List.of(
                new MembershipSummary(201L, "Payments", TeamRole.TEAM_LEAD),
                new MembershipSummary(202L, "Orders", TeamRole.OBSERVER)));
        assertTrue(policy.allows(actor, CLOSE, 401L));
        assertFalse(policy.canCreate(actor, 302L));
        incident.getService().setId(302L);
        assertFalse(policy.allows(actor, READ_COMMENTS, 401L));
        assertFalse(policy.allows(actor, CLOSE, 401L));
    }

    @Test
    void missingScopeAndInactiveAccountsFailClosed() {
        assertFalse(policy.canCreate(actor, null));
        assertFalse(policy.canCreate(actor, 999L));
        assertTrue(policy.allowedActions(actor, 999L).isEmpty());
        incident.setService(null);
        assertTrue(policy.allows(actor, READ_DESCRIPTION, 401L));
        assertFalse(policy.allows(actor, EDIT, 401L));
        actor.changeState(AccountState.INACTIVE);
        assertFalse(policy.canSubmitReport(actor));
        assertFalse(policy.canCreate(actor, 301L));
        assertTrue(policy.allowedActions(actor, 401L).isEmpty());
        assertTrue(policy.allowedActions(null, 401L).isEmpty());
    }
}
