package com.incidentplatform.sla.dto.response;

import com.incidentplatform.sla.entity.SlaState;

import java.time.LocalDateTime;

public record SlaStatusResponse(
        LocalDateTime responseDeadline,
        LocalDateTime resolutionDeadline,
        SlaState responseState,
        SlaState resolutionState
) {
}
