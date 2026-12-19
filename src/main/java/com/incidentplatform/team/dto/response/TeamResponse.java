package com.incidentplatform.team.dto.response;

import java.time.LocalDateTime;
import java.util.List;

public record TeamResponse(
        Long id,
        String name,
        String description,
        List<TeamMemberResponse> members,
        LocalDateTime createdAt
) {
}
