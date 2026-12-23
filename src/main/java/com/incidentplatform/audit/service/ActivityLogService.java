package com.incidentplatform.audit.service;

import com.incidentplatform.audit.dto.ActivityLogDTO;
import com.incidentplatform.audit.mapper.ActivityLogMapper;
import com.incidentplatform.audit.repository.ActivityLogRepository;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.access.IncidentReads;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ActivityLogService {

    private final ActivityLogRepository activityLogRepository;
    private final ActivityLogMapper mapper;
    private final AuthUtils auth;
    private final IncidentReads reads;

    public PageResponse<ActivityLogDTO> getAllLogs(Pageable pageable) {
        var actor = auth.getCurrentUser();
        return PageResponse.from(activityLogRepository.visibleTo(actor.getId(), actor.isPlatformAdmin(), stable(pageable))
                .map(mapper::toDTO));
    }

    public PageResponse<ActivityLogDTO> getIncidentLogs(Long incidentId, Pageable pageable) {
        reads.require(incidentId, IncidentAction.READ_AUDIT);
        return PageResponse.from(activityLogRepository.findByEntityTypeAndEntityIdOrderByTimestampDescIdDesc(
                "Incident", incidentId, stable(pageable)).map(mapper::toDTO));
    }

    private Pageable stable(Pageable page) {
        return PageRequest.of(page.getPageNumber(), page.getPageSize());
    }
}
