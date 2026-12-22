package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.access.IncidentCommands;
import static org.mockito.Mockito.*;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.request.CreateCommentRequest;
import com.incidentplatform.incident.dto.response.CommentResponse;
import com.incidentplatform.incident.entity.Comment;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.event.CommentAddedEvent;
import com.incidentplatform.incident.mapper.CommentMapper;
import com.incidentplatform.incident.repository.CommentRepository;
import com.incidentplatform.incident.repository.IncidentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class CommentServiceTest {

    private Map<Long, Comment> commentStore;
    private Map<Long, Incident> incidentStore;
    private List<Object> publishedEvents;
    private User currentUser;
    private final IncidentCommands commands = mock(IncidentCommands.class);
    private CommentService commentService;

    @BeforeEach
    void setUp() {
        commentStore = new HashMap<>();
        incidentStore = new HashMap<>();
        publishedEvents = new ArrayList<>();
        AtomicLong seq = new AtomicLong(1L);

        currentUser = new User();
        currentUser.setId(1L);
        currentUser.setUsername("alice");
        currentUser.setEmail("alice@example.com");
        currentUser.setRole(ROLE.VIEWER);

        Incident incident = new Incident();
        incident.setId(10L);
        incident.setTitle("DB outage");
        incident.setSeverity(IncidentSeverity.HIGH);
        incident.setStatus(IncidentStatus.OPEN);
        incident.setCreatedBy(currentUser);
        incidentStore.put(10L, incident);

        CommentRepository commentRepository = (CommentRepository) Proxy.newProxyInstance(
                CommentRepository.class.getClassLoader(),
                new Class<?>[]{CommentRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        Comment c = (Comment) args[0];
                        if (c.getId() == null) {
                            c.setId(seq.getAndIncrement());
                        }
                        if (c.getCreatedAt() == null) {
                            c.setCreatedAt(LocalDateTime.now());
                        }
                        commentStore.put(c.getId(), c);
                        yield c;
                    }
                    case "findById" -> Optional.ofNullable(commentStore.get(args[0]));
                    case "findByIncidentIdOrderByCreatedAtDesc" -> {
                        Long incId = (Long) args[0];
                        Pageable pageable = (Pageable) args[1];
                        List<Comment> list = commentStore.values().stream()
                                .filter(c -> c.getIncident().getId().equals(incId))
                                .toList();
                        yield new PageImpl<>(list, pageable, list.size());
                    }
                    case "delete" -> {
                        Comment c = (Comment) args[0];
                        commentStore.remove(c.getId());
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        IncidentRepository incidentRepository = (IncidentRepository) Proxy.newProxyInstance(
                IncidentRepository.class.getClassLoader(),
                new Class<?>[]{IncidentRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findById" -> Optional.ofNullable(incidentStore.get(args[0]));
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        when(commands.require(10L, IncidentAction.COMMENT))
                .thenReturn(new IncidentCommands.Authorized(incident, currentUser));
        when(commands.require(999L, IncidentAction.COMMENT))
                .thenThrow(new ResourceNotFoundException("Incident", "id", 999L));

        ApplicationEventPublisher publisher = publishedEvents::add;

        commentService = new CommentService(
                commentRepository,
                incidentRepository,
                new CommentMapper(),
                commands,
                publisher
        );
    }

    @Test
    void addAndGetCommentsPublishesEvent() {
        CommentResponse created = commentService.addComment(10L, new CreateCommentRequest("Investigating logs"));

        assertNotNull(created.id());
        assertEquals("Investigating logs", created.content());
        assertEquals("alice", created.author().username());
        assertEquals(1, publishedEvents.size());
        assertInstanceOf(CommentAddedEvent.class, publishedEvents.get(0));

        PageResponse<CommentResponse> page = commentService.getComments(10L, PageRequest.of(0, 10));
        assertEquals(1, page.totalElements());
    }

    @Test
    void addCommentThrowsWhenIncidentMissing() {
        assertThrows(ResourceNotFoundException.class,
                () -> commentService.addComment(999L, new CreateCommentRequest("Hello")));
    }

    @Test
    void deleteCommentDeniedForCreatorAndAdmin() {
        CommentResponse created = commentService.addComment(10L, new CreateCommentRequest("My comment"));

        assertThrows(AccessDeniedException.class,
                () -> commentService.deleteComment(10L, created.id()));
        currentUser.setRole(ROLE.ADMIN);
        currentUser.setPlatformRole(PlatformRole.ADMIN);
        assertThrows(AccessDeniedException.class,
                () -> commentService.deleteComment(10L, created.id()));
        assertEquals(1, commentStore.size());
        assertEquals(1, publishedEvents.size());
    }

    @Test
    void deniedCommentLeavesNoSideEffects() {
        doThrow(AccessDeniedException.class).when(commands).require(10L, IncidentAction.COMMENT);
        assertThrows(AccessDeniedException.class,
                () -> commentService.addComment(10L, new CreateCommentRequest("Denied")));
        assertTrue(publishedEvents.isEmpty());
        assertTrue(commentStore.isEmpty());
    }
}
