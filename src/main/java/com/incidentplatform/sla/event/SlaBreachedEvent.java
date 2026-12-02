package com.incidentplatform.sla.event;

import com.incidentplatform.sla.entity.SlaStatus;

public record SlaBreachedEvent(SlaStatus slaStatus, String slaType) {
    
}
