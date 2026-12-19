package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.request.CreateCommentRequest;
import com.incidentplatform.incident.dto.response.CommentResponse;
import com.incidentplatform.incident.entity.Comment;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.event.CommentAddedEvent;
import com.incidentplatform.incident.mapper.CommentMapper;
import com.incidentplatform.incident.repository.CommentRepository;
import com.incidentplatform.incident.repository.IncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentService {

    private final CommentRepository commentRepository;
    private final IncidentRepository incidentRepository;
    private final CommentMapper commentMapper;
    private final AuthUtils authUtils;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public CommentResponse addComment(Long incidentId, CreateCommentRequest request) {
        Incident incident = findIncidentOrThrow(incidentId);
        User currentUser = authUtils.getCurrentUser();

        Comment comment = new Comment();
        comment.setContent(request.content());
        comment.setAuthor(currentUser);
        comment.setIncident(incident);

        Comment saved = commentRepository.save(comment);
        eventPublisher.publishEvent(new CommentAddedEvent(incident, saved, currentUser));
        return commentMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<CommentResponse> getComments(Long incidentId, Pageable pageable) {
        findIncidentOrThrow(incidentId);
        return PageResponse.from(
                commentRepository.findByIncidentIdOrderByCreatedAtDesc(incidentId, pageable)
                        .map(commentMapper::toResponse)
        );
    }

    @Transactional
    public void deleteComment(Long incidentId, Long commentId) {
        Comment comment = commentRepository.findById(commentId)
                .filter(c -> c.getIncident() != null && c.getIncident().getId().equals(incidentId))
                .orElseThrow(() -> new ResourceNotFoundException("Comment", "id", commentId));

        User currentUser = authUtils.getCurrentUser();
        boolean isAuthor = comment.getAuthor() != null && comment.getAuthor().getId().equals(currentUser.getId());
        boolean isAdmin = currentUser.legacyAuthority() == ROLE.ADMIN;
        if (!isAuthor && !isAdmin) {
            throw new AccessDeniedException("You are not allowed to delete this comment");
        }

        commentRepository.delete(comment);
    }

    private Incident findIncidentOrThrow(Long incidentId) {
        return incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", incidentId));
    }
}
