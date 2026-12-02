package com.incidentplatform.sla.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.sla.dto.response.SlaStatusResponse;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.entity.SlaState;
import com.incidentplatform.sla.entity.SlaStatus;
import com.incidentplatform.sla.mapper.SlaMapper;
import com.incidentplatform.sla.repository.SlaRuleRepository;
import com.incidentplatform.sla.repository.SlaStatusRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class SlaService {

    private final SlaStatusRepository slaStatusRepository;
    private final SlaRuleRepository slaRuleRepository;
    private final SlaMapper mapper;

    @Transactional
    public void initializeSla(Incident incident) {
        SlaRule rule = slaRuleRepository.findBySeverity(incident.getSeverity())
                .orElseThrow(() -> new ResourceNotFoundException("Sla rule", "severity", incident.getSeverity().name()));

        LocalDateTime baseTime = incident.getCreatedAt() != null ? incident.getCreatedAt() : LocalDateTime.now();
        LocalDateTime responseDeadline = baseTime.plusMinutes(rule.getResponseMinutes());
        LocalDateTime resolutionDeadline = baseTime.plusMinutes(rule.getResolutionMinutes());

        SlaStatus slaStatus = new SlaStatus();
        slaStatus.setIncident(incident);
        slaStatus.setResponseDeadline(responseDeadline);
        slaStatus.setResolutionDeadline(resolutionDeadline);
        slaStatus.setResponseState(SlaState.ACTIVE);
        slaStatus.setResolutionState(SlaState.ACTIVE);
        slaStatusRepository.save(slaStatus);
    }

    @Transactional
    public SlaStatusResponse markResponseMet(Incident incident) {
        SlaStatus slaStatus = findSlaStatusOrThrow(incident.getId());
        if (slaStatus.getResponseState() == SlaState.ACTIVE || slaStatus.getResponseState() == SlaState.WARNING) {
            slaStatus.setResponseState(SlaState.MET);
        }
        return mapper.toStatusResponse(slaStatusRepository.save(slaStatus));
    }

    @Transactional
    public SlaStatusResponse markResolutionMet(Incident incident) {
        SlaStatus slaStatus = findSlaStatusOrThrow(incident.getId());
        if (slaStatus.getResponseState() == SlaState.ACTIVE || slaStatus.getResponseState() == SlaState.WARNING) {
            slaStatus.setResponseState(SlaState.MET);
        }
        if (slaStatus.getResolutionState() == SlaState.ACTIVE || slaStatus.getResolutionState() == SlaState.WARNING) {
            slaStatus.setResolutionState(SlaState.MET);
        }
        return mapper.toStatusResponse(slaStatusRepository.save(slaStatus));
    }

    @Transactional
    public void reopenResolution(Incident incident) {
        slaStatusRepository.findByIncidentId(incident.getId()).ifPresent(slaStatus -> {
            if (slaStatus.getResolutionState() == SlaState.MET) {
                slaStatus.setResolutionState(SlaState.ACTIVE);
                slaStatusRepository.save(slaStatus);
            }
        });
    }

    @Transactional(readOnly = true)
    public SlaStatusResponse getSlaStatusForIncident(Incident incident) {
        return mapper.toStatusResponse(findSlaStatusOrThrow(incident.getId()));
    }

    @Transactional(readOnly = true)
    public SlaStatusResponse getSlaStatusByIncidentId(Long incidentId) {
        return mapper.toStatusResponse(findSlaStatusOrThrow(incidentId));
    }

    @Transactional
    public void deleteSla(Long incidentId) {
        slaStatusRepository.findByIncidentId(incidentId)
                .ifPresent(slaStatusRepository::delete);
    }

    private SlaStatus findSlaStatusOrThrow(Long incidentId) {
        return slaStatusRepository.findByIncidentId(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Sla status", "incidentId", incidentId));
    }
}
