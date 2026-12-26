package com.incidentplatform.incident.emergency;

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
