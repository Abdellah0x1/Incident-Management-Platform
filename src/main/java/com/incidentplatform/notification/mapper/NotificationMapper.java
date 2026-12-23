package com.incidentplatform.notification.mapper;

import com.incidentplatform.notification.dto.NotificationResponse;
import com.incidentplatform.notification.entity.Notification;
import org.springframework.stereotype.Component;

@Component
public class NotificationMapper {

    public NotificationResponse toResponse(Notification notification) {
        // Stored text predates access controls and may contain investigation material.
        var incidentId = notification.getIncident().getId();
        return new NotificationResponse(
                notification.getId(),
                notification.getType().title(),
                notification.getType().message(incidentId),
                notification.getType(),
                notification.isRead(),
                incidentId,
                notification.getCreatedAt()
        );
    }
}
