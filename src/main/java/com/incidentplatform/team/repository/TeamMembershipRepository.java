package com.incidentplatform.team.repository;

import com.incidentplatform.team.TeamMembershipLookup;
import com.incidentplatform.team.dto.response.MembershipSummary;
import com.incidentplatform.team.dto.response.TeamMemberResponse;
import com.incidentplatform.team.entity.TeamMembership;
import com.incidentplatform.team.entity.TeamMembershipId;
import com.incidentplatform.team.entity.TeamRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface TeamMembershipRepository extends JpaRepository<TeamMembership, TeamMembershipId>, TeamMembershipLookup {
    boolean existsByTeam_Id(Long teamId);

    @Query("select m.teamRole from TeamMembership m where m.team.id = :teamId and m.user.id = :userId")
    Optional<TeamRole> roleInTeam(Long teamId, Long userId);

    @Override
    @Query("""
            select new com.incidentplatform.team.dto.response.MembershipSummary(t.id, t.name, m.teamRole)
            from TeamMembership m join m.team t
            where m.user.id = :userId order by t.id
            """)
    List<MembershipSummary> forUser(Long userId);

    @Query("""
            select new com.incidentplatform.team.dto.response.TeamMemberResponse(
                u.id, u.username, u.email, m.teamRole, u.accountState)
            from TeamMembership m join m.user u where m.team.id = :teamId
              and (locate(lower(:q), lower(u.username)) > 0 or locate(lower(:q), lower(u.email)) > 0)
            order by lower(u.username), u.id
            """)
    Page<TeamMemberResponse> roster(Long teamId, String q, Pageable page);
}
