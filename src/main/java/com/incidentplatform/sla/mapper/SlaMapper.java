package com.incidentplatform.sla.mapper;

import com.incidentplatform.sla.dto.response.SlaRuleResponse;
import com.incidentplatform.sla.dto.response.SlaStatusResponse;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.entity.SlaStatus;
import org.springframework.stereotype.Component;

@Component
public class SlaMapper {

    public SlaRuleResponse toRuleResponse(SlaRule rule) {
        return new SlaRuleResponse(
                rule.getId(),
                rule.getSeverity(),
                rule.getResponseMinutes(),
                rule.getResolutionMinutes(),
                rule.getWarningPercent()
        );
    }

    public SlaStatusResponse toStatusResponse(SlaStatus status) {
        return new SlaStatusResponse(
                status.getResponseDeadline(),
                status.getResolutionDeadline(),
                status.getResponseState(),
                status.getResolutionState()
        );
    }
}
