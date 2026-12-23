package com.incidentplatform.incident.access;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.incident.repository.IncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
public class IncidentReads {
    private final AuthUtils auth;
    private final IncidentRepository incidents;
    private final IncidentAccessPolicy policy;

    public void require(Long incidentId, IncidentAction action) {
        var actor = auth.getCurrentUser();
        var incident = incidents.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident", "id", incidentId));
        policy.requireAction(actor, incident, action);
    }
}
