package com.incidentplatform.sla.controller;

import com.incidentplatform.sla.dto.response.SlaStatusResponse;
import com.incidentplatform.sla.service.SlaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/incidents/{incidentId}/sla")
@RequiredArgsConstructor
public class IncidentSlaController {

    private final SlaService slaService;

    @GetMapping
    public ResponseEntity<SlaStatusResponse> getIncidentSla(@PathVariable Long incidentId) {
        return ResponseEntity.ok(slaService.getSlaStatusByIncidentId(incidentId));
    }
}
