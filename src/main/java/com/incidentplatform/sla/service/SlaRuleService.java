package com.incidentplatform.sla.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.sla.dto.request.SlaRuleRequest;
import com.incidentplatform.sla.dto.response.SlaRuleResponse;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.mapper.SlaMapper;
import com.incidentplatform.sla.repository.SlaRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SlaRuleService {

    private final SlaRuleRepository slaRuleRepository;
    private final SlaMapper slaMapper;

    @Transactional(readOnly = true)
    public List<SlaRuleResponse> getAllRules() {
        return slaRuleRepository.findAll().stream()
                .map(slaMapper::toRuleResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public SlaRuleResponse getRuleBySeverity(IncidentSeverity severity) {
        SlaRule rule = slaRuleRepository.findBySeverity(severity)
                .orElseThrow(() -> new ResourceNotFoundException("Sla rule", "severity", severity.name()));
        return slaMapper.toRuleResponse(rule);
    }

    @Transactional
    public SlaRuleResponse upsertRule(SlaRuleRequest slaRuleRequest) {
        SlaRule rule = slaRuleRepository.findBySeverity(slaRuleRequest.severity())
                .orElseGet(() -> {
                    SlaRule newRule = new SlaRule();
                    newRule.setSeverity(slaRuleRequest.severity());
                    return newRule;
                });

        rule.setResponseMinutes(slaRuleRequest.responseMinutes());
        rule.setResolutionMinutes(slaRuleRequest.resolutionMinutes());
        rule.setWarningPercent(slaRuleRequest.warningPercent());

        return slaMapper.toRuleResponse(slaRuleRepository.save(rule));
    }

    @Transactional
    public void deleteRule(Long id) {
        SlaRule rule = slaRuleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Sla rule", "id", id));
        slaRuleRepository.delete(rule);
    }
}
