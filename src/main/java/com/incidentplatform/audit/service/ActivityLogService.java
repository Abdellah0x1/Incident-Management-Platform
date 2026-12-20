package com.incidentplatform.audit.service;

import com.incidentplatform.audit.dto.ActivityLogDTO;
import com.incidentplatform.audit.mapper.ActivityLogMapper;
import com.incidentplatform.audit.repository.ActivityLogRepository;
import com.incidentplatform.common.dto.PageResponse;
import com.incidentplatform.common.utils.AuthUtils;
import com.incidentplatform.identity.entity.ROLE;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;

@Service
@RequiredArgsConstructor
public class ActivityLogService {

    private final ActivityLogRepository activityLogRepository;
    private final ActivityLogMapper mapper;
    private final AuthUtils auth;

    @Transactional(readOnly = true)
    public PageResponse<ActivityLogDTO> getAllLogs(Pageable pageable) {
        var actor = auth.getCurrentUser();
        var types = new ArrayList<String>();
        if (actor.isPlatformAdmin()) {
            types.add("User");
            types.add("TeamMembership");
            types.add("ServiceOwnership");
        }
        if (actor.legacyAuthority() == ROLE.ADMIN || actor.legacyAuthority() == ROLE.INCIDENT_MANAGER) {
            types.add("Incident");
        }
        return PageResponse.from(activityLogRepository.findByEntityTypeInOrderByTimestampDesc(types, pageable)
                .map(mapper::toDTO));
    }

    @Transactional(readOnly = true)
    public PageResponse<ActivityLogDTO> getIncidentLogs(Long incidentId, Pageable pageable) {
        return PageResponse.from(
                activityLogRepository.findByEntityTypeAndEntityIdOrderByTimestampDesc("Incident", incidentId, pageable)
                        .map(mapper::toDTO)
        );
    }
}
