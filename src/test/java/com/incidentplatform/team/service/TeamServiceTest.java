package com.incidentplatform.team.service;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.service.ServiceTeamLookup;
import com.incidentplatform.team.dto.request.CreateTeamRequest;
import com.incidentplatform.team.dto.request.UpdateTeamRequest;
import com.incidentplatform.team.entity.Team;
import com.incidentplatform.team.mapper.TeamMapper;
import com.incidentplatform.team.repository.TeamMembershipRepository;
import com.incidentplatform.team.repository.TeamRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TeamServiceTest {
    private final TeamRepository teams = mock(TeamRepository.class);
    private final TeamMembershipRepository members = mock(TeamMembershipRepository.class);
    private final ServiceTeamLookup services = mock(ServiceTeamLookup.class);
    private final TeamService service = new TeamService(teams, members, new TeamMapper(), services);

    @Test
    void createTeamRejectsDuplicateName() {
        when(teams.existsByNameIgnoreCase("sre")).thenReturn(true);
        assertThrows(ApiException.class, () -> service.createTeam(new CreateTeamRequest("sre", "Duplicate")));
    }

    @Test
    void updateTeamModifiesFields() {
        var team = new Team();
        team.setId(1L);
        team.setName("Backend");
        when(teams.findById(1L)).thenReturn(Optional.of(team));
        when(members.roster(1L, "", Pageable.unpaged())).thenReturn(Page.empty());
        var updated = service.updateTeam(1L, new UpdateTeamRequest("Core API", "Updated"));
        assertEquals("Core API", updated.name());
        assertEquals("Updated", updated.description());
        assertTrue(updated.members().isEmpty());
    }

    @Test
    void getTeamNotFoundThrowsResourceNotFound() {
        assertThrows(ResourceNotFoundException.class, () -> service.getTeam(1L));
    }

    @Test
    void cannotRemoveAnEmptyTeamReferencedByAService() {
        when(teams.findForUpdate(1L)).thenReturn(Optional.of(new Team()));
        when(services.referencesTeam(1L)).thenReturn(true);
        var failure = assertThrows(ConflictException.class, () -> service.deleteTeam(1L));
        assertEquals("TEAM_REFERENCED_BY_SERVICE", failure.getCode());
        verify(teams, never()).delete(any());
    }

    @Test
    void cannotCascadeDeleteMemberships() {
        when(teams.findForUpdate(1L)).thenReturn(Optional.of(new Team()));
        when(members.existsByTeam_Id(1L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.deleteTeam(1L));
        verify(teams, never()).delete(any());
    }
}
