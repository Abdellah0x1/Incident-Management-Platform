package com.incidentplatform.incident.controller;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.incident.dto.request.AssignIncidentRequest;
import com.incidentplatform.incident.dto.request.CreateIncidentRequest;
import com.incidentplatform.incident.dto.request.TransitionStatusRequest;
import com.incidentplatform.incident.dto.request.UpdateIncidentRequest;
import com.incidentplatform.incident.dto.response.AssigneeChoice;
import com.incidentplatform.incident.dto.response.IncidentResponse;
import com.incidentplatform.incident.dto.response.IncidentSummaryResponse;
import com.incidentplatform.incident.dto.response.PublicTimelineEvent;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.service.IncidentAssigneeService;
import com.incidentplatform.incident.service.IncidentService;
import com.incidentplatform.incident.service.PublicTimelineService;
import com.incidentplatform.service.dto.response.ServiceChoice;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/incidents")
@RequiredArgsConstructor
public class IncidentController {

    private final IncidentService incidentService;
    private final IncidentAssigneeService assignees;
    private final PublicTimelineService timeline;

    @PostMapping
    public ResponseEntity<IncidentResponse> createIncident(@Valid @RequestBody CreateIncidentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(incidentService.createIncident(request));
    }

    @GetMapping
    public ResponseEntity<PageResponse<IncidentSummaryResponse>> getAllIncidents(
            @RequestParam(required = false) IncidentStatus status,
            @RequestParam(required = false) IncidentSeverity severity,
            @RequestParam(required = false) Long assignedToId,
            @RequestParam(required = false) Long serviceId,
            @RequestParam(required = false) Long teamId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(required = false, name = "q") String keyword,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(
                incidentService.searchIncidents(status, severity, assignedToId, serviceId, teamId, from, to, keyword, pageable)
        );
    }

    @GetMapping("/creation-services")
    public PageResponse<ServiceChoice> creationServices(
            @RequestParam(defaultValue = "") String q,
            @PageableDefault(size = 20) Pageable page) {
        return incidentService.creationServices(q, page);
    }

    @GetMapping("/creation-services/{serviceId}/assignees")
    public PageResponse<AssigneeChoice> creationAssignees(
            @PathVariable Long serviceId, @RequestParam(defaultValue = "") String q,
            @PageableDefault(size = 20) Pageable page) {
        return assignees.forCreation(serviceId, q, page);
    }

    @GetMapping("/{id}/assignees")
    public PageResponse<AssigneeChoice> incidentAssignees(
            @PathVariable Long id, @RequestParam(defaultValue = "") String q,
            @PageableDefault(size = 20) Pageable page) {
        return assignees.forIncident(id, q, page);
    }

    @GetMapping("/{id}/timeline")
    public PageResponse<PublicTimelineEvent> timeline(
            @PathVariable Long id, @PageableDefault(size = 20) Pageable page) {
        return timeline.page(id, page);
    }

    @GetMapping("/{id}")
    public ResponseEntity<IncidentResponse> getIncident(@PathVariable Long id) {
        return ResponseEntity.ok(incidentService.getIncident(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<IncidentResponse> updateIncident(
            @PathVariable Long id,
            @Valid @RequestBody UpdateIncidentRequest request) {
        return ResponseEntity.ok(incidentService.updateIncident(id, request));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<IncidentResponse> transitionStatus(
            @PathVariable Long id,
            @Valid @RequestBody TransitionStatusRequest request) {
        return ResponseEntity.ok(incidentService.transitionStatus(id, request.status()));
    }

    @PatchMapping("/{id}/assign")
    public ResponseEntity<IncidentResponse> assignIncident(
            @PathVariable Long id,
            @Valid @RequestBody AssignIncidentRequest request) {
        return ResponseEntity.ok(incidentService.assignIncident(id, request.assignedToId()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteIncident(@PathVariable Long id) {
        incidentService.deleteIncident(id);
        return ResponseEntity.noContent().build();
    }
}
