package com.incidentplatform.incident.emergency;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.UUID;

public final class EmergencyGrant {
    private EmergencyGrant() {}

    public enum Target { SERVICE, INCIDENT }

    public enum Action {
        CREATE, EDIT, CHANGE_SEVERITY, ASSIGN, COMMENT, UPLOAD_ATTACHMENT,
        READ_AUDIT, READ_ATTACHMENTS, DOWNLOAD_ATTACHMENT, READ_COMMENTS,
        ACKNOWLEDGE, INVESTIGATE, RESOLVE, REOPEN, CLOSE;

        public IncidentStatus destination() {
            return switch (this) {
                case ACKNOWLEDGE -> IncidentStatus.ACKNOWLEDGED;
                case INVESTIGATE -> IncidentStatus.INVESTIGATING;
                case RESOLVE -> IncidentStatus.RESOLVED;
                case REOPEN -> IncidentStatus.OPEN;
                case CLOSE -> IncidentStatus.CLOSED;
                default -> null;
            };
        }
    }

    interface StrictBody {
        @JsonAnySetter
        default void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Unexpected emergency field");
        }
    }

    record Issue(@NotNull Target targetType, @Positive long targetId, @NotNull Action action,
                 @NotBlank @Size(max = 500) String reason, @Positive Long assigneeId,
                 IncidentSeverity severity, @Positive Long attachmentId,
                 @Min(0) Integer page, @Min(1) @Max(50) Integer size, Boolean unassign) implements StrictBody {
        Scope scope() {
            boolean paged = action == Action.READ_COMMENTS || action == Action.READ_ATTACHMENTS || action == Action.READ_AUDIT;
            boolean assignment = action == Action.ASSIGN;
            boolean creation = action == Action.CREATE;
            if (creation != (targetType == Target.SERVICE)
                    || (creation || action == Action.CHANGE_SEVERITY) != (severity != null)
                    || (action == Action.DOWNLOAD_ATTACHMENT) != (attachmentId != null)
                    || paged != (page != null) || paged != (size != null)
                    || (!assignment && !creation && assigneeId != null)
                    || (unassign != null && (!assignment || !unassign || assigneeId != null))
                    || (assignment && assigneeId == null && !Boolean.TRUE.equals(unassign))) {
                throw new ApiException("Invalid parameters for emergency action");
            }
            return new Scope(targetType, targetId, action, assigneeId, severity, attachmentId, page, size);
        }
    }

    record Submission(@NotNull UUID grantId, @Size(max = 200) String title, String description,
                      @Size(max = 1000) String content) implements StrictBody {
        void validate(Action action) {
            boolean text = title != null || description != null;
            if ((action == Action.CREATE || action == Action.EDIT) != text
                    || (title != null && title.isBlank())
                    || (action == Action.CREATE && (title == null || description == null || description.isBlank()))
                    || (action == Action.COMMENT) != (content != null)
                    || (content != null && content.isBlank())) {
                throw new ApiException("Invalid submission for emergency action");
            }
        }
    }

    public record Scope(Target targetType, long targetId, Action action, Long assigneeId, IncidentSeverity severity,
                 Long attachmentId, Integer page, Integer size) {}

    record Issued(UUID grantId, Scope scope, Instant expiresAt) {}
}
