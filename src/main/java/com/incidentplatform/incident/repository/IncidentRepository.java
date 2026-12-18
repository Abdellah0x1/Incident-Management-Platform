package com.incidentplatform.incident.repository;

import com.incidentplatform.incident.dto.response.OutstandingAssignment;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface IncidentRepository extends JpaRepository<Incident, Long>, JpaSpecificationExecutor<Incident> {

    Incident getIncidentById(Long id);

    long countByAssignedTo_IdAndStatusIn(Long userId, List<IncidentStatus> statuses);

    @Query("""
            select new com.incidentplatform.incident.dto.response.OutstandingAssignment(
                i.id, i.title, i.status, s.id)
            from Incident i left join i.service s
            where i.assignedTo.id = :userId and i.status in :statuses
            order by i.id
            """)
    Page<OutstandingAssignment> outstandingAssignments(Long userId, List<IncidentStatus> statuses, Pageable page);

    @Query("SELECT i.status, COUNT(i) FROM Incident i GROUP BY i.status")
    List<Object[]> countByStatusGrouped();

    @Query("SELECT i.severity, COUNT(i) FROM Incident i GROUP BY i.severity")
    List<Object[]> countBySeverityGrouped();

    @Query(value = "SELECT AVG(EXTRACT(EPOCH FROM (resolved_at - created_at)) / 60.0) FROM incidents WHERE resolved_at IS NOT NULL", nativeQuery = true)
    Double findAverageResolutionMinutes();
}
