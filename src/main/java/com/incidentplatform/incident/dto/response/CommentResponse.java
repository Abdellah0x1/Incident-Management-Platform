package com.incidentplatform.incident.dto.response;

import java.time.LocalDateTime;

public record CommentResponse(
        Long id,
        String content,
        UserSummary author,
        Long incidentId,
        LocalDateTime createdAt
) {
}
