package com.incidentplatform.incident.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.access.IncidentCommands;
import static org.mockito.Mockito.*;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.ROLE;
import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.dto.response.AttachmentResponse;
import com.incidentplatform.incident.entity.Attachment;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.mapper.AttachmentMapper;
import com.incidentplatform.incident.repository.AttachmentRepository;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.incident.service.AttachmentService.DownloadedAttachment;
import com.incidentplatform.incident.storage.FileStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class AttachmentServiceTest {

    private Map<Long, Attachment> attachmentStore;
    private Map<String, byte[]> objectStore;
    private Map<Long, Incident> incidentStore;
    private User currentUser;
    private final IncidentCommands commands = mock(IncidentCommands.class);
    private AttachmentService attachmentService;

    @BeforeEach
    void setUp() {
        attachmentStore = new HashMap<>();
        objectStore = new HashMap<>();
        incidentStore = new HashMap<>();
        AtomicLong seq = new AtomicLong(1L);

        currentUser = new User();
        currentUser.setId(1L);
        currentUser.setUsername("alice");
        currentUser.setEmail("alice@example.com");
        currentUser.setRole(ROLE.VIEWER);

        Incident incident = new Incident();
        incident.setId(10L);
        incident.setTitle("API latency");
        incident.setSeverity(IncidentSeverity.CRITICAL);
        incident.setStatus(IncidentStatus.OPEN);
        incident.setCreatedBy(currentUser);
        incidentStore.put(10L, incident);

        AttachmentRepository attachmentRepository = (AttachmentRepository) Proxy.newProxyInstance(
                AttachmentRepository.class.getClassLoader(),
                new Class<?>[]{AttachmentRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        Attachment a = (Attachment) args[0];
                        if (a.getId() == null) {
                            a.setId(seq.getAndIncrement());
                        }
                        if (a.getUploadedAt() == null) {
                            a.setUploadedAt(LocalDateTime.now());
                        }
                        attachmentStore.put(a.getId(), a);
                        yield a;
                    }
                    case "findById" -> Optional.ofNullable(attachmentStore.get(args[0]));
                    case "findByIncidentIdOrderByUploadedAtDesc" -> {
                        Long incId = (Long) args[0];
                        Pageable pageable = (Pageable) args[1];
                        List<Attachment> list = attachmentStore.values().stream()
                                .filter(a -> a.getIncident().getId().equals(incId))
                                .toList();
                        yield new PageImpl<>(list, pageable, list.size());
                    }
                    case "delete" -> {
                        Attachment a = (Attachment) args[0];
                        attachmentStore.remove(a.getId());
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

        FileStorageService fileStorageService = new FileStorageService() {
            @Override
            public String store(MultipartFile file, Long incidentId) {
                try {
                    String key = "incidents/" + incidentId + "/" + file.getOriginalFilename();
                    objectStore.put(key, file.getBytes());
                    return key;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public InputStream load(String objectKey) {
                return new ByteArrayInputStream(objectStore.get(objectKey));
            }

            @Override
            public void delete(String objectKey) {
                objectStore.remove(objectKey);
            }
        };

        when(commands.require(10L, IncidentAction.UPLOAD_ATTACHMENT))
                .thenReturn(new IncidentCommands.Authorized(incident, currentUser));
        when(commands.require(999L, IncidentAction.UPLOAD_ATTACHMENT))
                .thenThrow(new ResourceNotFoundException("Incident", "id", 999L));

        attachmentService = new AttachmentService(
                attachmentRepository,
                incidentRepository,
                new AttachmentMapper(),
                fileStorageService,
                commands
        );
    }

    @Test
    void uploadListAndDownloadAttachment() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "error.log",
                "text/plain",
                "stacktrace line 1".getBytes(StandardCharsets.UTF_8)
        );

        AttachmentResponse uploaded = attachmentService.uploadAttachment(10L, file);
        assertNotNull(uploaded.id());
        assertEquals("error.log", uploaded.fileName());
        assertEquals("text/plain", uploaded.contentType());
        assertEquals("/api/incidents/10/attachments/" + uploaded.id() + "/download", uploaded.downloadUrl());

        PageResponse<AttachmentResponse> page = attachmentService.getAttachments(10L, PageRequest.of(0, 10));
        assertEquals(1, page.totalElements());

        DownloadedAttachment downloaded = attachmentService.downloadAttachment(10L, uploaded.id());
        assertEquals("error.log", downloaded.fileName());
        byte[] content = downloaded.resource().getInputStream().readAllBytes();
        assertEquals("stacktrace line 1", new String(content, StandardCharsets.UTF_8));
    }

    @Test
    void uploadThrowsWhenIncidentMissing() {
        MockMultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes());
        assertThrows(ResourceNotFoundException.class, () -> attachmentService.uploadAttachment(999L, file));
    }

    @Test
    void deleteAttachmentDeniedForCreatorAndAdmin() {
        MockMultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes());
        AttachmentResponse uploaded = attachmentService.uploadAttachment(10L, file);

        assertThrows(AccessDeniedException.class,
                () -> attachmentService.deleteAttachment(10L, uploaded.id()));
        currentUser.setRole(ROLE.ADMIN);
        currentUser.setPlatformRole(PlatformRole.ADMIN);
        assertThrows(AccessDeniedException.class,
                () -> attachmentService.deleteAttachment(10L, uploaded.id()));
        assertEquals(1, attachmentStore.size());
        assertEquals(1, objectStore.size());
    }

    @Test
    void deniedAttachmentLeavesNoSideEffects() {
        doThrow(AccessDeniedException.class).when(commands).require(10L, IncidentAction.UPLOAD_ATTACHMENT);
        var file = new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes());
        assertThrows(AccessDeniedException.class, () -> attachmentService.uploadAttachment(10L, file));
        assertTrue(objectStore.isEmpty());
        assertTrue(attachmentStore.isEmpty());
    }
}
