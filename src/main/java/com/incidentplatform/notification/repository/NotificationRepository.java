package com.incidentplatform.notification.repository;

import com.incidentplatform.incident.access.IncidentScope;
import com.incidentplatform.notification.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    // Incident-backed public messages still belong only to their intended recipient.
    String VISIBLE = """
            n.user.id = :userId and n.incident is not null and (
                n.type in (STATUS_CHANGED, SLA_WARNING, SLA_BREACHED)
                or (n.type in (INCIDENT_CREATED, INCIDENT_ASSIGNED, COMMENT_ADDED) and n.incident.id in
            """ + IncidentScope.INVESTIGATION_IDS + "))";

    String LIST = "from Notification n where " + VISIBLE + " and (:unreadOnly = false or n.isRead = false)";

    @Query(value = "select n " + LIST + " order by n.createdAt desc, n.id desc",
            countQuery = "select count(n) " + LIST)
    Page<Notification> visibleTo(Long userId, boolean unreadOnly, Pageable page);

    @Query("select count(n) from Notification n where " + VISIBLE + " and n.isRead = false")
    long unreadCount(Long userId);

    @Query("select n from Notification n where " + VISIBLE + " and n.id = :id")
    Optional<Notification> visibleById(Long userId, Long id);

    @Modifying
    @Query("update Notification n set n.isRead = true where " + VISIBLE + " and n.isRead = false")
    int markVisibleAsRead(Long userId);
}
