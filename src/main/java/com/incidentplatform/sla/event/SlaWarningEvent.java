package com.incidentplatform.sla.event;

import com.incidentplatform.sla.entity.SlaStatus;

public record SlaWarningEvent(SlaStatus slaStatus, String slaType) {

}
