package com.incidentplatform.incident.repository;

import com.incidentplatform.incident.entity.Attachment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    Page<Attachment> findByIncidentIdOrderByUploadedAtDesc(Long incidentId, Pageable pageable);
}
