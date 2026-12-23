package com.incidentplatform.incident.service;

import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.access.IncidentReads;
import com.incidentplatform.incident.dto.response.PublicTimelineEvent;
import com.incidentplatform.incident.repository.PublicTimelineRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PublicTimelineService {
    private final IncidentReads reads;
    private final PublicTimelineRepository events;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<PublicTimelineEvent> page(Long incidentId, Pageable page) {
        reads.require(incidentId, IncidentAction.READ_PUBLIC_TIMELINE);
        return PageResponse.from(events.page(incidentId, PageRequest.of(page.getPageNumber(), page.getPageSize())));
    }
}
