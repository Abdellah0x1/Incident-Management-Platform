package com.incidentplatform.sla.repository;

import com.incidentplatform.sla.entity.SlaState;
import com.incidentplatform.sla.entity.SlaStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface SlaStatusRepository extends JpaRepository<SlaStatus, Long> {

    Optional<SlaStatus> findByIncidentId(Long incidentId);

    List<SlaStatus> findByResponseStateIn(Collection<SlaState> states);

    List<SlaStatus> findByResolutionStateIn(Collection<SlaState> states);

    @Query("SELECT COUNT(s) FROM SlaStatus s  WHERE  s.responseState = :state OR s.resolutionState = :state")
    long countByResponseOrResolutionState(@Param("state") SlaState state);



}
