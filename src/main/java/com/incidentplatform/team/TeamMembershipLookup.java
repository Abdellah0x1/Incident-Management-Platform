package com.incidentplatform.team;

import com.incidentplatform.team.dto.response.MembershipSummary;

import java.util.List;

public interface TeamMembershipLookup {
    List<MembershipSummary> forUser(Long userId);
}
