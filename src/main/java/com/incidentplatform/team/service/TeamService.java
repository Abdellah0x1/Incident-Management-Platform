package com.incidentplatform.team.service;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.service.ServiceTeamLookup;
import com.incidentplatform.team.dto.request.CreateTeamRequest;
import com.incidentplatform.team.dto.request.UpdateTeamRequest;
import com.incidentplatform.team.dto.response.TeamResponse;
import com.incidentplatform.team.dto.response.TeamSummaryResponse;
import com.incidentplatform.team.entity.Team;
import com.incidentplatform.team.mapper.TeamMapper;
import com.incidentplatform.team.repository.TeamMembershipRepository;
import com.incidentplatform.team.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class TeamService {

    private final TeamRepository teamRepository;
    private final TeamMembershipRepository memberships;
    private final TeamMapper mapper;
    private final ServiceTeamLookup services;

    @Transactional
    public TeamResponse createTeam(CreateTeamRequest request) {
        if (teamRepository.existsByNameIgnoreCase(request.name())) {
            throw new ApiException("Team with name '" + request.name() + "' already exists");
        }

        Team team = new Team();
        team.setName(request.name());
        team.setDescription(request.description());

        return mapper.toResponse(teamRepository.save(team), List.of());
    }

    @Transactional(readOnly = true)
    public TeamResponse getTeam(Long teamId) {
        return details(findTeamOrThrow(teamId));
    }

    @Transactional(readOnly = true)
    public PageResponse<TeamSummaryResponse> getAllTeams(Pageable pageable) {
        return PageResponse.from(teamRepository.summaries(pageable));
    }

    @Transactional
    public TeamResponse updateTeam(Long teamId, UpdateTeamRequest request) {
        Team team = findTeamOrThrow(teamId);

        if (request.name() != null && !request.name().isBlank()) {
            if (!request.name().equalsIgnoreCase(team.getName())
                    && teamRepository.existsByNameIgnoreCase(request.name())) {
                throw new ApiException("Team with name '" + request.name() + "' already exists");
            }
            team.setName(request.name());
        }
        if (request.description() != null) {
            team.setDescription(request.description());
        }

        return details(team);
    }

    @Transactional
    public void deleteTeam(Long teamId) {
        Team team = teamRepository.findForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
        if (memberships.existsByTeam_Id(teamId)) {
            throw new ConflictException("TEAM_HAS_MEMBERS", "Remove all members before deleting the team");
        }
        if (services.referencesTeam(teamId)) {
            throw new ConflictException("TEAM_REFERENCED_BY_SERVICE", "Reassign owned and supported services first");
        }
        teamRepository.delete(team);
    }

    private TeamResponse details(Team team) {
        return mapper.toResponse(team, memberships.roster(team.getId(), "", Pageable.unpaged()).getContent());
    }

    private Team findTeamOrThrow(Long teamId) {
        return teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
    }
}
