package com.incidentplatform.team.repository;

import com.incidentplatform.team.dto.response.TeamSummaryResponse;
import com.incidentplatform.team.entity.Team;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TeamRepository extends JpaRepository<Team, Long> {
    boolean existsByNameIgnoreCase(String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Team t where t.id = :id")
    Optional<Team> findForUpdate(Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select t from Team t where t.id in :ids order by t.id")
    List<Team> lockForServiceMapping(List<Long> ids);

    @Query(value = """
            select new com.incidentplatform.team.dto.response.TeamSummaryResponse(
                t.id, t.name, t.description, count(m.id.userId), t.createdAt)
            from Team t left join TeamMembership m on m.team = t
            group by t.id, t.name, t.description, t.createdAt
            """, countQuery = "select count(t) from Team t")
    Page<TeamSummaryResponse> summaries(Pageable pageable);
}
