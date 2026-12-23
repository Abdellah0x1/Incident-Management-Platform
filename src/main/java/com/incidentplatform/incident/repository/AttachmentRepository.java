package com.incidentplatform.incident.repository;

import com.incidentplatform.incident.entity.Attachment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    Optional<Attachment> findByIdAndIncidentId(Long id, Long incidentId);

    long countByIncidentId(Long incidentId);

    Page<Attachment> findByIncidentIdOrderByUploadedAtDesc(Long incidentId, Pageable pageable);
}
