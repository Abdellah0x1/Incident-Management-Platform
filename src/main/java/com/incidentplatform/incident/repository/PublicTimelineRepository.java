package com.incidentplatform.incident.repository;

import com.incidentplatform.incident.dto.response.PublicTimelineEvent;
import com.incidentplatform.incident.entity.IncidentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class PublicTimelineRepository {
    private final NamedParameterJdbcTemplate jdbc;

    // The closed set of exact enum pairs excludes malformed legacy text before counting or paging.
    private static final List<String> TRANSITIONS = Arrays.stream(IncidentStatus.values())
            .flatMap(from -> Arrays.stream(IncidentStatus.values()).filter(from::canTransitionTo)
                    .map(to -> from.name() + ">" + to.name()))
            .toList();

    private static final String EVENTS = """
            select 'CREATED' as kind, created_at as occurred, null as previous, null as current_status, null as tie_id
            from incidents where id = :id
            union all
            select 'STATUS_CHANGED', timestamp, old_value, new_value, id
            from activity_logs
            where entity_type = 'Incident' and entity_id = :id and action = 'STATUS_CHANGED'
              and (old_value || '>' || new_value) in (:transitions)
            """;

    public Page<PublicTimelineEvent> page(Long incidentId, Pageable page) {
        var params = Map.of("id", incidentId, "transitions", TRANSITIONS,
                "limit", page.getPageSize(), "offset", page.getOffset());
        long total = jdbc.queryForObject("select count(*) from (" + EVENTS + ") events", params, Long.class);
        var content = jdbc.query(EVENTS + " order by occurred desc, tie_id desc nulls last limit :limit offset :offset",
                params, (rs, row) -> {
                    var type = PublicTimelineEvent.Type.valueOf(rs.getString("kind"));
                    var time = rs.getObject("occurred", LocalDateTime.class);
                    if (type == PublicTimelineEvent.Type.CREATED) {
                        return new PublicTimelineEvent(type, time, null, null);
                    }
                    return new PublicTimelineEvent(type, time,
                            IncidentStatus.valueOf(rs.getString("previous")),
                            IncidentStatus.valueOf(rs.getString("current_status")));
                });
        return new PageImpl<>(content, page, total);
    }
}
