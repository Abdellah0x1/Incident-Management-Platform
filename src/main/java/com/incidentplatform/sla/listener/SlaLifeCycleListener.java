package com.incidentplatform.sla.listener;

import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.event.IncidentCreatedEvent;
import com.incidentplatform.incident.event.IncidentDeletedEvent;
import com.incidentplatform.incident.event.IncidentStatusChangedEvent;
import com.incidentplatform.sla.service.SlaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class SlaLifeCycleListener {

    private final SlaService slaService;

    @EventListener
    public void initSla(IncidentCreatedEvent event) {
        log.debug("Initializing SLA for incident #{}", event.incident().getId());
        slaService.initializeSla(event.incident());
    }

    @EventListener
    public void handleIncidentStatusChanged(IncidentStatusChangedEvent event) {
        IncidentStatus newStatus = event.newStatus();
        log.debug("Handling SLA status change for incident #{} -> {}", event.incident().getId(), newStatus);

        if (newStatus == IncidentStatus.ACKNOWLEDGED || newStatus == IncidentStatus.INVESTIGATING) {
            slaService.markResponseMet(event.incident());
        } else if (newStatus == IncidentStatus.RESOLVED || newStatus == IncidentStatus.CLOSED) {
            slaService.markResolutionMet(event.incident());
        } else if (newStatus == IncidentStatus.OPEN) {
            slaService.reopenResolution(event.incident());
        }
    }

    @EventListener
    public void handleIncidentDeletedEvent(IncidentDeletedEvent event) {
        slaService.deleteSla(event.incidentId());
    }
}
