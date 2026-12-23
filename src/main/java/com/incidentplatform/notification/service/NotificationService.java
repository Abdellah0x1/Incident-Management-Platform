package com.incidentplatform.notification.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.notification.dto.NotificationResponse;
import com.incidentplatform.notification.entity.Notification;
import com.incidentplatform.notification.mapper.NotificationMapper;
import com.incidentplatform.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final NotificationMapper mapper;
    private final AuthUtils authUtils;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<NotificationResponse> getMyNotifications(boolean unreadOnly, Pageable pageable) {
        var actor = authUtils.getCurrentUser();
        var page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        return PageResponse.from(notificationRepository.visibleTo(actor.getId(), unreadOnly, page)
                .map(mapper::toResponse));
    }

    @Transactional(readOnly = true)
    public long getUnreadCount() {
        return notificationRepository.unreadCount(authUtils.getCurrentUser().getId());
    }

    @Transactional
    public NotificationResponse markAsRead(Long notificationId) {
        Long currentUserId = authUtils.getCurrentUser().getId();
        Notification notification = notificationRepository.visibleById(currentUserId, notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", "id", notificationId));
        notification.setRead(true);
        return mapper.toResponse(notification);
    }

    @Transactional
    public void markAllAsRead() {
        notificationRepository.markVisibleAsRead(authUtils.getCurrentUser().getId());
    }
}
