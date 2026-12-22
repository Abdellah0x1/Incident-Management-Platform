package com.incidentplatform.incident.repository;

import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.response.AssigneeChoice;
import com.incidentplatform.team.entity.TeamRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Set;

public interface AssigneeChoices extends Repository<User, Long> {
    @Query("""
            select new com.incidentplatform.incident.dto.response.AssigneeChoice(u.id, u.username)
            from User u
            where u.accountState = :state and locate(lower(:q), lower(u.username)) > 0
              and exists (select 1 from TeamMembership m where m.user.id = u.id
                          and m.team.id in :teams and m.teamRole in :roles)
            order by lower(u.username), u.id
            """)
    Page<AssigneeChoice> search(AccountState state, Set<Long> teams, Set<TeamRole> roles,
                                String q, Pageable pageable);
}
