package com.incidentplatform.team.service;

import com.incidentplatform.audit.entity.ActivityLog;
import com.incidentplatform.audit.repository.ActivityLogRepository;
import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.identity.repository.UserRepository;
import com.incidentplatform.team.dto.response.MembershipResponse;
import com.incidentplatform.team.dto.response.TeamMemberResponse;
import com.incidentplatform.team.dto.response.TeamResponse;
import com.incidentplatform.team.entity.TeamMembership;
import com.incidentplatform.team.entity.TeamMembershipId;
import com.incidentplatform.team.entity.TeamRole;
import com.incidentplatform.team.repository.TeamMembershipRepository;
import com.incidentplatform.team.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class TeamMembershipService {
    private final TeamMembershipRepository memberships;
    private final TeamRepository teams;
    private final TeamService teamService;
    private final UserRepository users;
    private final AuthUtils auth;
    private final ActivityLogRepository audit;
    private final ObjectMapper json;

    public record Result(MembershipResponse membership, boolean created) {}
    private record AuditValue(Long userId, TeamRole teamRole) {}
    private enum Operation { SET, ADD_IF_ABSENT, REMOVE }

    @Transactional(readOnly = true)
    public PageResponse<TeamMemberResponse> roster(Long teamId, String query, Pageable page) {
        policy(auth.getCurrentUser(), teamId).requireManager();
        if (!teams.existsById(teamId)) {
            throw new ResourceNotFoundException("Team", "id", teamId);
        }
        var stable = PageRequest.of(page.getPageNumber(), page.getPageSize());
        return PageResponse.from(memberships.roster(teamId, query.strip(), stable));
    }

    @Transactional
    public Result set(Long teamId, Long userId, TeamRole role) {
        return change(teamId, userId, Operation.SET, Objects.requireNonNull(role));
    }

    @Transactional
    public TeamResponse addObserver(Long teamId, Long userId) {
        change(teamId, userId, Operation.ADD_IF_ABSENT, TeamRole.OBSERVER);
        return teamService.getTeam(teamId);
    }

    @Transactional
    public TeamResponse remove(Long teamId, Long userId) {
        change(teamId, userId, Operation.REMOVE, null);
        return teamService.getTeam(teamId);
    }

    private Result change(Long teamId, Long userId, Operation operation, TeamRole requested) {
        // The team lock covers absent pairs too. Lock both users in ID order before reading grants.
        var team = teams.findForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
        var participants = users.lockParticipants(auth.getCurrentUserId(), userId);
        User actor = auth.getCurrentUser();
        var policy = policy(actor, teamId);
        policy.requireManager();
        var member = memberships.findById(new TeamMembershipId(userId, teamId)).orElse(null);
        TeamRole previous = member == null ? null : member.getTeamRole();
        policy.requireChange(userId, previous, requested);

        if (operation == Operation.REMOVE) {
            if (member == null) {
                throw new ResourceNotFoundException("Team membership", "userId", userId);
            }
            memberships.delete(member);
            record(actor, teamId, userId, "MEMBER_REMOVED", previous, null);
            return new Result(null, false);
        }

        User target = participants.stream().filter(user -> user.getId().equals(userId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));
        if (!target.isActive()) {
            throw new ConflictException("INACTIVE_MEMBER", "Cannot grant a role to an inactive user");
        }
        if (member == null) {
            member = memberships.save(new TeamMembership(target, team, requested, actor));
            record(actor, teamId, userId, "MEMBER_ADDED", null, requested);
        } else if (operation == Operation.SET && previous != requested) {
            member.changeRole(requested, actor);
            record(actor, teamId, userId, "MEMBER_ROLE_CHANGED", previous, requested);
        }
        User editor = member.getChangedBy();
        return new Result(new MembershipResponse(teamId, userId, member.getTeamRole(),
                editor == null ? null : editor.getId(), member.getChangedAt()), previous == null);
    }

    private MembershipPolicy policy(User actor, Long teamId) {
        return new MembershipPolicy(actor, memberships.roleInTeam(teamId, actor.getId()).orElse(null));
    }

    private void record(User actor, Long teamId, Long userId, String action, TeamRole before, TeamRole after) {
        var entry = new ActivityLog();
        entry.setEntityType("TeamMembership");
        entry.setEntityId(teamId);
        entry.setActor(actor);
        entry.setAction(action);
        entry.setOldValue(before == null ? null : json.writeValueAsString(new AuditValue(userId, before)));
        entry.setNewValue(after == null ? null : json.writeValueAsString(new AuditValue(userId, after)));
        audit.save(entry);
    }
}
