package com.incidentplatform.incident.service;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.access.IncidentCommands;
import com.incidentplatform.incident.emergency.EmergencyPermit;
import com.incidentplatform.incident.emergency.EmergencyGrant.Action;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.request.CreateCommentRequest;
import com.incidentplatform.incident.dto.response.CommentResponse;
import com.incidentplatform.incident.entity.Comment;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.event.CommentAddedEvent;
import com.incidentplatform.incident.mapper.CommentMapper;
import com.incidentplatform.incident.repository.CommentRepository;
import com.incidentplatform.incident.access.IncidentReads;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentService {

    private final CommentRepository commentRepository;
    private final IncidentReads reads;
    private final CommentMapper commentMapper;
    private final IncidentCommands commands;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public CommentResponse addComment(Long incidentId, CreateCommentRequest request) {
        return add(commands.require(incidentId, IncidentAction.COMMENT), request);
    }

    public CommentResponse emergencyComment(EmergencyPermit permit, CreateCommentRequest request) {
        var locked = permit.require(Action.COMMENT);
        return add(new IncidentCommands.Authorized(locked.incident(), locked.actor()), request);
    }

    private CommentResponse add(IncidentCommands.Authorized command, CreateCommentRequest request) {
        Incident incident = command.incident();
        User currentUser = command.actor();

        Comment comment = new Comment();
        comment.setContent(request.content());
        comment.setAuthor(currentUser);
        comment.setIncident(incident);

        Comment saved = commentRepository.save(comment);
        eventPublisher.publishEvent(new CommentAddedEvent(incident, saved, currentUser));
        return commentMapper.toResponse(saved);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<CommentResponse> getComments(Long incidentId, Pageable pageable) {
        reads.require(incidentId, IncidentAction.READ_COMMENTS);
        return page(incidentId, pageable);
    }

    public PageResponse<CommentResponse> emergencyPage(EmergencyPermit permit) {
        var incident = permit.require(Action.READ_COMMENTS).incident();
        var scope = permit.scope();
        return page(incident.getId(), org.springframework.data.domain.PageRequest.of(scope.page(), scope.size()));
    }

    private PageResponse<CommentResponse> page(Long incidentId, Pageable pageable) {
        return PageResponse.from(
                commentRepository.findByIncidentIdOrderByCreatedAtDesc(incidentId, pageable)
                        .map(commentMapper::toResponse)
        );
    }

    public void deleteComment(Long incidentId, Long commentId) {
        throw new AccessDeniedException("Comment deletion is disabled");
    }
}
