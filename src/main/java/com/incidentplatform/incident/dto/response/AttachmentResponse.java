package com.incidentplatform.incident.dto.response;

import java.time.LocalDateTime;

public record AttachmentResponse(
        Long id,
        String fileName,
        String contentType,
        Long fileSize,
        UserSummary uploadedBy,
        Long incidentId,
        LocalDateTime uploadedAt,
        String downloadUrl
) {
}
