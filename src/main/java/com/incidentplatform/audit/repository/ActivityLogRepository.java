package com.incidentplatform.audit.repository;

import com.incidentplatform.audit.entity.ActivityLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import com.incidentplatform.incident.access.IncidentScope;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface ActivityLogRepository extends JpaRepository<ActivityLog, Long> {

    String VISIBLE = """
            from ActivityLog l
            where (:admin = true and l.entityType in ('User', 'TeamMembership', 'ServiceOwnership'))
               or (l.entityType = 'Incident' and l.entityId in
            """ + IncidentScope.INVESTIGATION_IDS + ")";

    @EntityGraph(attributePaths = "actor")
    @Query(value = "select l " + VISIBLE + " order by l.timestamp desc, l.id desc",
            countQuery = "select count(l) " + VISIBLE)
    Page<ActivityLog> visibleTo(Long userId, boolean admin, Pageable pageable);

    @EntityGraph(attributePaths = "actor")
    Page<ActivityLog> findByEntityTypeAndEntityIdOrderByTimestampDescIdDesc(
            String entityType, Long entityId, Pageable pageable);
}
