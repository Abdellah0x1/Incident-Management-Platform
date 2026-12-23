package com.incidentplatform.notification.entity;

import com.incidentplatform.incident.access.IncidentAction;

import static com.incidentplatform.incident.access.IncidentAction.*;

public enum NotificationType {
    INCIDENT_CREATED("New incident assigned", ASSIGN),
    INCIDENT_ASSIGNED("Incident assigned to you", ASSIGN),
    STATUS_CHANGED("Incident status updated", READ_SUMMARY),
    COMMENT_ADDED("New comment", READ_COMMENTS),
    SLA_WARNING("SLA warning", READ_SUMMARY),
    SLA_BREACHED("SLA breached", READ_SUMMARY),
    SYSTEM_ALERT("System alert", null);

    private final String title;
    private final IncidentAction requiredAction;

    NotificationType(String title, IncidentAction requiredAction) {
        this.title = title;
        this.requiredAction = requiredAction;
    }

    public IncidentAction requiredAction() {
        return requiredAction;
    }

    public String title() {
        return title;
    }

    public String message(Long incidentId) {
        return title + " · Incident #" + incidentId;
    }
}
