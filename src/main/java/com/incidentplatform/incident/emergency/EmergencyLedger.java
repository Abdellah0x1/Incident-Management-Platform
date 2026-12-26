package com.incidentplatform.incident.emergency;

import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.incidentplatform.incident.emergency.EmergencyGrant.*;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
@RequiredArgsConstructor
class EmergencyLedger {
    private final JdbcTemplate sql;
    private final EmergencyJournal journal;

    enum State { ISSUED, CLAIMED, SUCCEEDED, FAILED, EXPIRED }

    record Row(UUID id, long actor, long generation, Scope scope, long serviceId,
               IncidentStatus source, Instant expiresAt, State state) {
        boolean expired(Instant now) {
            return !now.isBefore(expiresAt);
        }

        boolean matches(long user, long session, Target type, long target, Action action) {
            return actor == user && generation == session && scope.targetType() == type
                    && target == scope.targetId() && scope.action() == action;
        }
    }

    private Row row(ResultSet rs, int index) throws SQLException {
        var severity = rs.getString("severity");
        var source = rs.getString("source_status");
        var scope = new Scope(Target.valueOf(rs.getString("target_type")), rs.getLong("target_id"),
                Action.valueOf(rs.getString("action")), rs.getObject("assignee_id", Long.class),
                severity == null ? null : IncidentSeverity.valueOf(severity),
                rs.getObject("attachment_id", Long.class), rs.getObject("page_number", Integer.class),
                rs.getObject("page_size", Integer.class));
        return new Row(rs.getObject("id", UUID.class), rs.getLong("actor_id"), rs.getLong("generation"),
                scope, rs.getLong("service_id"), source == null ? null : IncidentStatus.valueOf(source),
                rs.getTimestamp("expires_at").toInstant(), State.valueOf(rs.getString("state")));
    }

    Row lock(UUID id) {
        return sql.query("select * from emergency_grants where id=? for update", this::row, id)
                .stream().findFirst().orElse(null);
    }

    List<Row> pending(Instant now, Instant staleBefore) {
        return sql.query("""
                select * from emergency_grants
                where (state='ISSUED' and expires_at <= ?) or (state='CLAIMED' and changed_at <= ?)
                order by changed_at limit 100 for update skip locked
                """, this::row, Timestamp.from(now), Timestamp.from(staleBefore));
    }

    void move(Row row, State next, Instant now, Long resultId) {
        if (sql.update("update emergency_grants set state=?, changed_at=? where id=? and state=?",
                next.name(), Timestamp.from(now), row.id(), row.state().name()) != 1) {
            throw new IllegalStateException("Emergency grant changed while locked");
        }
        var scope = row.scope();
        journal.append(row.id(), row.actor(), scope.targetType().name(), scope.targetId(), scope.action().name(),
                now, next == State.CLAIMED ? "ATTEMPTED" : next.name(), null, resultId);
    }
}
