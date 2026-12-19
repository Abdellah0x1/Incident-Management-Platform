package com.incidentplatform.team.mapper;

import com.incidentplatform.team.dto.response.TeamMemberResponse;
import com.incidentplatform.team.dto.response.TeamResponse;
import com.incidentplatform.team.entity.Team;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class TeamMapper {
    public TeamResponse toResponse(Team team, List<TeamMemberResponse> members) {
        return new TeamResponse(team.getId(), team.getName(), team.getDescription(), members, team.getCreatedAt());
    }
}
