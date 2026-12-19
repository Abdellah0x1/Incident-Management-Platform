package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.response.AttachmentResponse;
import com.incidentplatform.incident.entity.Attachment;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.mapper.AttachmentMapper;
import com.incidentplatform.incident.repository.AttachmentRepository;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.incident.storage.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class AttachmentService {

    private final AttachmentRepository attachmentRepository;
    private final IncidentRepository incidentRepository;
    private final AttachmentMapper attachmentMapper;
    private final FileStorageService fileStorageService;
    private final AuthUtils authUtils;

    @Transactional
    public AttachmentResponse uploadAttachment(Long incidentId, MultipartFile file) {
        Incident incident = findIncidentOrThrow(incidentId);
        User currentUser = authUtils.getCurrentUser();

        String objectKey = fileStorageService.store(file, incidentId);

        Attachment attachment = new Attachment();
        attachment.setFileName(file.getOriginalFilename() != null ? file.getOriginalFilename() : "file");
        attachment.setFileUrl(objectKey);
        attachment.setFileSize(file.getSize());
        attachment.setContentType(file.getContentType() != null ? file.getContentType() : "application/octet-stream");
        attachment.setUploadedBy(currentUser);
        attachment.setIncident(incident);

        Attachment saved = attachmentRepository.save(attachment);
        return attachmentMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<AttachmentResponse> getAttachments(Long incidentId, Pageable pageable) {
        findIncidentOrThrow(incidentId);
        return PageResponse.from(
                attachmentRepository.findByIncidentIdOrderByUploadedAtDesc(incidentId, pageable)
                        .map(attachmentMapper::toResponse)
        );
    }

    @Transactional(readOnly = true)
    public DownloadedAttachment downloadAttachment(Long incidentId, Long attachmentId) {
        Attachment attachment = findAttachmentForIncidentOrThrow(incidentId, attachmentId);
        Resource resource = new InputStreamResource(fileStorageService.load(attachment.getFileUrl()));
        return new DownloadedAttachment(
                attachment.getFileName(),
                attachment.getContentType(),
                attachment.getFileSize(),
                resource
        );
    }

    @Transactional
    public void deleteAttachment(Long incidentId, Long attachmentId) {
        Attachment attachment = findAttachmentForIncidentOrThrow(incidentId, attachmentId);

        User currentUser = authUtils.getCurrentUser();
        boolean isUploader = attachment.getUploadedBy() != null
                && attachment.getUploadedBy().getId().equals(currentUser.getId());
        boolean isAdmin = currentUser.legacyAuthority() == ROLE.ADMIN;
        if (!isUploader && !isAdmin) {
            throw new AccessDeniedException("You are not allowed to delete this attachment");
        }

        fileStorageService.delete(attachment.getFileUrl());
        attachmentRepository.delete(attachment);
    }

    private Incident findIncidentOrThrow(Long incidentId) {
        return incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", incidentId));
    }

    private Attachment findAttachmentForIncidentOrThrow(Long incidentId, Long attachmentId) {
        return attachmentRepository.findById(attachmentId)
                .filter(a -> a.getIncident() != null && a.getIncident().getId().equals(incidentId))
                .orElseThrow(() -> new ResourceNotFoundException("Attachment", "id", attachmentId));
    }

    public record DownloadedAttachment(
            String fileName,
            String contentType,
            Long fileSize,
            Resource resource
    ) {
    }
}
