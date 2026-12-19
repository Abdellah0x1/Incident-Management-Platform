package com.incidentplatform.team.repository;

import com.incidentplatform.team.dto.response.MembershipReviewRow;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.function.Consumer;

@Repository
@RequiredArgsConstructor
public class MembershipReviewRepository {
    // Separate findings retain both reasons when an inactive account has a migrated grant.
    private static final String FINDINGS = """
            with findings(user_id, team_id, team_role, reason) as (
                select user_id, team_id, team_role, 'MIGRATED_OBSERVER'
                from user_teams where changed_by is null and team_role = 'OBSERVER'
                union all
                select u.id, null, null, 'MANAGER_WITHOUT_TEAM'
                from users u where u.role = 'INCIDENT_MANAGER'
                    and not exists (select from user_teams m where m.user_id = u.id)
                union all
                select m.user_id, m.team_id, m.team_role, 'INACTIVE_MEMBERSHIP'
                from user_teams m join users u on u.id = m.user_id where u.account_state = 'INACTIVE'
                union all
                select null, t.id, null, 'NO_ACTIVE_LEAD'
                from teams t where not exists (
                    select from user_teams m join users u on u.id = m.user_id
                    where m.team_id = t.id and m.team_role = 'TEAM_LEAD' and u.account_state = 'ACTIVE'
                )
            )
            """;
    private static final String ROWS = FINDINGS + """
            select f.user_id, u.account_state, u.role as legacy_role, u.platform_role,
                   f.team_id, f.team_role, f.reason
            from findings f left join users u on u.id = f.user_id
            order by f.reason, f.team_id nulls last, f.user_id nulls last
            """;
    private static final RowMapper<MembershipReviewRow> MAPPER = new DataClassRowMapper<>(MembershipReviewRow.class);
    private final JdbcTemplate sql;

    public Page<MembershipReviewRow> page(Pageable page) {
        long count = sql.queryForObject(FINDINGS + "select count(*) from findings", Long.class);
        var rows = sql.query(ROWS + " limit ? offset ?", MAPPER, page.getPageSize(), page.getOffset());
        return new PageImpl<>(rows, page, count);
    }

    public void forEach(Consumer<MembershipReviewRow> consumer) {
        sql.query(ROWS, statement -> statement.setFetchSize(256),
                (RowCallbackHandler) rs -> consumer.accept(MAPPER.mapRow(rs, rs.getRow())));
    }
}
