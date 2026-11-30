package com.incidentplatform.incident.mapper;

import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.response.CommentResponse;
import com.incidentplatform.incident.dto.response.UserSummary;
import com.incidentplatform.incident.entity.Comment;
import org.springframework.stereotype.Component;

@Component
public class CommentMapper {

    public CommentResponse toResponse(Comment comment) {
        User author = comment.getAuthor();
        UserSummary authorSummary = author != null
                ? new UserSummary(author.getId(), author.getUsername(), author.getEmail())
                : null;

        return new CommentResponse(
                comment.getId(),
                comment.getContent(),
                authorSummary,
                comment.getIncident().getId(),
                comment.getCreatedAt()
        );
    }
}
