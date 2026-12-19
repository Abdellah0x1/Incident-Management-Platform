package com.incidentplatform.sla.controller;

import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.sla.dto.request.SlaRuleRequest;
import com.incidentplatform.sla.dto.response.SlaRuleResponse;
import com.incidentplatform.sla.service.SlaRuleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/sla-rules")
@RequiredArgsConstructor
public class SlaRuleController {

    private final SlaRuleService slaRuleService;

    @GetMapping
    public ResponseEntity<List<SlaRuleResponse>> getAllRules() {
        return ResponseEntity.ok(slaRuleService.getAllRules());
    }

    @GetMapping("/{severity}")
    public ResponseEntity<SlaRuleResponse> getRuleBySeverity(@PathVariable IncidentSeverity severity) {
        return ResponseEntity.ok(slaRuleService.getRuleBySeverity(severity));
    }

    @PutMapping
    @PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
    public ResponseEntity<SlaRuleResponse> upsertRule(@Valid @RequestBody SlaRuleRequest request) {
        return ResponseEntity.ok(slaRuleService.upsertRule(request));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
    public ResponseEntity<Void> deleteRule(@PathVariable Long id) {
        slaRuleService.deleteRule(id);
        return ResponseEntity.noContent().build();
    }
}
