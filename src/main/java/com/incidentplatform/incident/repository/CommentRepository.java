package com.incidentplatform.incident.repository;

import com.incidentplatform.incident.entity.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CommentRepository extends JpaRepository<Comment, Long> {

    long countByIncidentId(Long incidentId);

    Page<Comment> findByIncidentIdOrderByCreatedAtDesc(Long incidentId, Pageable pageable);
}
