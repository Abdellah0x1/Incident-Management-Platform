package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.emergency.EmergencyGrant.Action;
import com.incidentplatform.incident.emergency.EmergencyPermit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.incidentplatform.incident.access.IncidentCommands;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.response.AttachmentResponse;
import com.incidentplatform.incident.entity.Attachment;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.mapper.AttachmentMapper;
import com.incidentplatform.incident.repository.AttachmentRepository;
import com.incidentplatform.incident.access.IncidentReads;
import com.incidentplatform.incident.storage.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@RequiredArgsConstructor
public class AttachmentService {

    private final AttachmentRepository attachmentRepository;
    private final IncidentReads reads;
    private final AttachmentMapper attachmentMapper;
    private final FileStorageService fileStorageService;
    private final IncidentCommands commands;

    @Transactional
    public AttachmentResponse uploadAttachment(Long incidentId, MultipartFile file) {
        return upload(commands.require(incidentId, IncidentAction.UPLOAD_ATTACHMENT), file);
    }

    public AttachmentResponse emergencyUpload(EmergencyPermit permit, MultipartFile file) {
        var locked = permit.require(Action.UPLOAD_ATTACHMENT);
        return upload(new IncidentCommands.Authorized(locked.incident(), locked.actor()), file);
    }

    private AttachmentResponse upload(IncidentCommands.Authorized command, MultipartFile file) {
        Incident incident = command.incident();
        User currentUser = command.actor();

        String objectKey = fileStorageService.store(file, incident.getId());
        compensateUpload(objectKey, incident.getId());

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

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<AttachmentResponse> getAttachments(Long incidentId, Pageable pageable) {
        reads.require(incidentId, IncidentAction.READ_ATTACHMENTS);
        return page(incidentId, pageable);
    }

    public PageResponse<AttachmentResponse> emergencyPage(EmergencyPermit permit) {
        var incident = permit.require(Action.READ_ATTACHMENTS).incident();
        var scope = permit.scope();
        return page(incident.getId(), org.springframework.data.domain.PageRequest.of(scope.page(), scope.size()));
    }

    private PageResponse<AttachmentResponse> page(Long incidentId, Pageable pageable) {
        return PageResponse.from(
                attachmentRepository.findByIncidentIdOrderByUploadedAtDesc(incidentId, pageable)
                        .map(attachmentMapper::toResponse)
        );
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DownloadedAttachment downloadAttachment(Long incidentId, Long attachmentId) {
        reads.require(incidentId, IncidentAction.DOWNLOAD_ATTACHMENT);
        return download(incidentId, attachmentId);
    }

    public DownloadedAttachment emergencyDownload(EmergencyPermit permit) {
        var incident = permit.require(Action.DOWNLOAD_ATTACHMENT).incident();
        return download(incident.getId(), permit.scope().attachmentId());
    }

    private DownloadedAttachment download(Long incidentId, Long attachmentId) {
        Attachment attachment = findAttachmentForIncidentOrThrow(incidentId, attachmentId);
        var stream = fileStorageService.load(attachment.getFileUrl());
        closeOnFailure(stream);
        Resource resource = new InputStreamResource(stream);
        return new DownloadedAttachment(
                attachment.getFileName(),
                attachment.getContentType(),
                attachment.getFileSize(),
                resource
        );
    }

    private void compensateUpload(String key, Long incidentId) {
        // MinIO assigns a fresh object key per upload. Never delete an existing attachment.
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        fileStorageService.delete(key);
                    } catch (RuntimeException failure) {
                        log.error("Failed to clean up rolled-back upload on incident {}", incidentId);
                    }
                } else if (status == STATUS_UNKNOWN) {
                    log.error("Check upload outcome on incident {}", incidentId);
                }
            }
        });
    }

    private void closeOnFailure(java.io.InputStream stream) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    try {
                        stream.close();
                    } catch (java.io.IOException failure) {
                        log.warn("Could not close aborted download");
                    }
                }
            }
        });
    }

    public void deleteAttachment(Long incidentId, Long attachmentId) {
        throw new AccessDeniedException("Attachment deletion is disabled");
    }


    private Attachment findAttachmentForIncidentOrThrow(Long incidentId, Long attachmentId) {
        return attachmentRepository.findByIdAndIncidentId(attachmentId, incidentId)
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
