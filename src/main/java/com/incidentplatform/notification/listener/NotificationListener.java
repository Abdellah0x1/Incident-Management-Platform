package com.incidentplatform.notification.listener;

import com.incidentplatform.identity.entity.User;
import com.incidentplatform.incident.access.IncidentAccessPolicy;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.event.CommentAddedEvent;
import com.incidentplatform.incident.event.IncidentAssignedEvent;
import com.incidentplatform.incident.event.IncidentCreatedEvent;
import com.incidentplatform.incident.event.IncidentStatusChangedEvent;
import com.incidentplatform.notification.entity.Notification;
import com.incidentplatform.notification.entity.NotificationType;
import com.incidentplatform.notification.repository.NotificationRepository;
import com.incidentplatform.sla.event.SlaBreachedEvent;
import com.incidentplatform.sla.event.SlaWarningEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class NotificationListener {

    private final NotificationRepository notificationRepository;
    private final IncidentAccessPolicy access;

    @EventListener
    public void onIncidentCreated(IncidentCreatedEvent event) {
        deliver(event.incident().getAssignedTo(), event.actor(), event.incident(), NotificationType.INCIDENT_CREATED);
    }

    @EventListener
    public void onIncidentAssigned(IncidentAssignedEvent event) {
        deliver(event.newAssignee(), event.actor(), event.incident(), NotificationType.INCIDENT_ASSIGNED);
    }

    @EventListener
    public void onIncidentStatusChanged(IncidentStatusChangedEvent event) {
        notifyParticipants(event.incident(), event.actor(), NotificationType.STATUS_CHANGED);
    }

    @EventListener
    public void onCommentAdded(CommentAddedEvent event) {
        notifyParticipants(event.incident(), event.actor(), NotificationType.COMMENT_ADDED);
    }

    @EventListener
    public void onSlaWarning(SlaWarningEvent event) {
        notifyParticipants(event.slaStatus().getIncident(), null, NotificationType.SLA_WARNING);
    }

    @EventListener
    public void onSlaBreached(SlaBreachedEvent event) {
        notifyParticipants(event.slaStatus().getIncident(), null, NotificationType.SLA_BREACHED);
    }

    private void notifyParticipants(Incident incident, User actor, NotificationType type) {
        var creator = incident.getCreatedBy();
        var assignee = incident.getAssignedTo();
        deliver(creator, actor, incident, type);
        if (assignee != null && (creator == null || !creator.getId().equals(assignee.getId()))) {
            deliver(assignee, actor, incident, type);
        }
    }

    private void deliver(User recipient, User actor, Incident incident, NotificationType type) {
        if (recipient == null || (actor != null && actor.getId().equals(recipient.getId()))) return;
        if (!access.allows(recipient, type.requiredAction(), incident.getId())) return;

        var notification = new Notification();
        notification.setUser(recipient);
        notification.setIncident(incident);
        notification.setType(type);
        notification.setTitle(type.title());
        notification.setMessage(type.message(incident.getId()));
        notificationRepository.save(notification);
    }
}
