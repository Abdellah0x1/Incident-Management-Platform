package com.incidentplatform.incident.event;

import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.entity.Comment;
import com.incidentplatform.incident.entity.Incident;

public record CommentAddedEvent(
        Incident incident,
        Comment comment,
        User actor
) {
}
