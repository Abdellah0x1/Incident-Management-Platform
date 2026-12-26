package com.incidentplatform.incident.emergency;

import com.incidentplatform.common.dto.PageResponse;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
class EmergencyJournal {
    private final JdbcTemplate sql;

    record Entry(long id, Long issueEventId, Instant timestamp, long actorId, String targetType,
                 long targetId, String action, String event, String reason, Long resultId) {}

    PageResponse<Entry> history(int page, int size) {
        var request = PageRequest.of(page, size);
        var rows = sql.query("""
                select e.id, issued.id as issue_id, e.occurred_at, e.actor_id, e.target_type,
                       e.target_id, e.action, e.event, e.reason, e.result_id
                  from emergency_audit_events e
                  left join emergency_audit_events issued
                    on issued.grant_id=e.grant_id and issued.event='ISSUED'
                 order by e.occurred_at desc, e.id desc limit ? offset ?
                """, (rs, index) -> new Entry(rs.getLong("id"), rs.getObject("issue_id", Long.class),
                rs.getTimestamp("occurred_at").toInstant(), rs.getLong("actor_id"), rs.getString("target_type"),
                rs.getLong("target_id"), rs.getString("action"), rs.getString("event"), rs.getString("reason"),
                rs.getObject("result_id", Long.class)), size, request.getOffset());
        long total = sql.queryForObject("select count(*) from emergency_audit_events", Long.class);
        return PageResponse.from(new PageImpl<>(rows, request, total));
    }

    void append(UUID grant, long actor, String targetType, long target, String action,
                Instant when, String event, String reason, Long resultId) {
        int rows = sql.update("""
                insert into emergency_audit_events
                    (grant_id, actor_id, target_type, target_id, action, occurred_at, event, reason, result_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, grant, actor, targetType, target, action, Timestamp.from(when), event, reason, resultId);
        if (rows != 1) throw new org.springframework.dao.DataIntegrityViolationException("Missing audit event");
    }
}
