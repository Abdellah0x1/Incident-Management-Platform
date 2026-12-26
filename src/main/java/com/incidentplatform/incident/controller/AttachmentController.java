package com.incidentplatform.incident.controller;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.incident.dto.response.AttachmentResponse;
import com.incidentplatform.incident.service.AttachmentService;
import com.incidentplatform.incident.service.AttachmentService.DownloadedAttachment;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/incidents/{incidentId}/attachments")
@RequiredArgsConstructor
public class AttachmentController {

    private final AttachmentService attachmentService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttachmentResponse> uploadAttachment(
            @PathVariable Long incidentId,
            @RequestParam("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(attachmentService.uploadAttachment(incidentId, file));
    }

    @GetMapping
    public ResponseEntity<PageResponse<AttachmentResponse>> getAttachments(
            @PathVariable Long incidentId,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(attachmentService.getAttachments(incidentId, pageable));
    }

    @GetMapping("/{attachmentId}/download")
    public ResponseEntity<Resource> downloadAttachment(
            @PathVariable Long incidentId,
            @PathVariable Long attachmentId) {
        return downloadResponse(attachmentService.downloadAttachment(incidentId, attachmentId));
    }

    public static ResponseEntity<Resource> downloadResponse(DownloadedAttachment downloaded) {

        MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
        if (downloaded.contentType() != null && !downloaded.contentType().isBlank()) {
            mediaType = MediaType.parseMediaType(downloaded.contentType());
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(downloaded.fileName()).build()
        );
        if (downloaded.fileSize() != null) {
            headers.setContentLength(downloaded.fileSize());
        }

        return ResponseEntity.ok()
                .headers(headers)
                .contentType(mediaType)
                .body(downloaded.resource());
    }

    @DeleteMapping("/{attachmentId}")
    public ResponseEntity<Void> deleteAttachment(
            @PathVariable Long incidentId,
            @PathVariable Long attachmentId) {
        attachmentService.deleteAttachment(incidentId, attachmentId);
        return ResponseEntity.noContent().build();
    }
}
