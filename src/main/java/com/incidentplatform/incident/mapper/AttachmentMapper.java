package com.incidentplatform.incident.mapper;

import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.response.AttachmentResponse;
import com.incidentplatform.incident.dto.response.UserSummary;
import com.incidentplatform.incident.entity.Attachment;
import org.springframework.stereotype.Component;

@Component
public class AttachmentMapper {

    public AttachmentResponse toResponse(Attachment attachment) {
        User uploader = attachment.getUploadedBy();
        UserSummary uploadedBy = uploader != null
                ? new UserSummary(uploader.getId(), uploader.getUsername(), uploader.getEmail())
                : null;

        Long incidentId = attachment.getIncident().getId();
        String downloadUrl = String.format("/api/incidents/%d/attachments/%d/download", incidentId, attachment.getId());

        return new AttachmentResponse(
                attachment.getId(),
                attachment.getFileName(),
                attachment.getContentType(),
                attachment.getFileSize(),
                uploadedBy,
                incidentId,
                attachment.getUploadedAt(),
                downloadUrl
        );
    }
}
