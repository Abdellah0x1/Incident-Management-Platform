package com.incidentplatform.incident.mapper;

import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.dto.response.IncidentResponse;
import com.incidentplatform.incident.dto.response.IncidentSummaryResponse;
import com.incidentplatform.incident.dto.response.InvestigationSummary;
import com.incidentplatform.incident.dto.response.UserSummary;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.sla.dto.response.SlaStatusResponse;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class IncidentMapper {

    public IncidentResponse toResponse(Incident incident, SlaStatusResponse sla,
                                       InvestigationSummary investigation, Set<IncidentAction> actions) {
        return new IncidentResponse(
                incident.getId(),
                incident.getTitle(),
                incident.getDescription(),
                incident.getSeverity(),
                incident.getStatus(),
                toUserSummary(incident.getAssignedTo()),
                toUserSummary(incident.getCreatedBy()),
                incident.getService() != null ? incident.getService().getId() : null,
                incident.getService() != null ? incident.getService().getTitle() : null,
                incident.getCreatedAt(),
                incident.getUpdatedAt(),
                incident.getAcknowledgedAt(),
                incident.getResolvedAt(),
                incident.getClosedAt(),
                investigation,
                sla,
                actions
        );
    }

    public IncidentSummaryResponse toSummary(Incident incident) {
        return new IncidentSummaryResponse(
                incident.getId(),
                incident.getTitle(),
                incident.getSeverity(),
                incident.getStatus(),
                toUserSummary(incident.getAssignedTo()),
                toUserSummary(incident.getCreatedBy()),
                incident.getCreatedAt()
        );
    }

    private UserSummary toUserSummary(User user) {
        if (user == null) {
            return null;
        }
        return new UserSummary(user.getId(), user.getUsername());
    }
}
