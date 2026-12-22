package com.incidentplatform.incident.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCommentRequest(
        @NotBlank(message = "Comment content is required")
        @Size(min = 1, max = 1000, message = "Comment content should be between 1 and 1000 characters")
        String content
) implements IncidentRequest {
}
