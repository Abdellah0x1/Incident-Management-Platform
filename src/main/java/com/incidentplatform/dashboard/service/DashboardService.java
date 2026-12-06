package com.incidentplatform.dashboard.service;

import com.incidentplatform.dashboard.dto.response.DashboardStatsResponse;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.service.entity.ServiceStatus;
import com.incidentplatform.service.repository.ServiceRepository;
import com.incidentplatform.sla.entity.SlaState;
import com.incidentplatform.sla.repository.SlaStatusRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final IncidentRepository incidentRepository;
    private final SlaStatusRepository slaStatusRepository;
    private final ServiceRepository serviceRepository;

    @Transactional(readOnly = true)
    public DashboardStatsResponse getStats() {
        Map<IncidentStatus, Long> byStatus = toEnumCountMap(
                IncidentStatus.class, incidentRepository.countByStatusGrouped());
        Map<IncidentSeverity, Long> bySeverity = toEnumCountMap(
                IncidentSeverity.class, incidentRepository.countBySeverityGrouped());
        Map<ServiceStatus, Long> servicesByStatus = toEnumCountMap(
                ServiceStatus.class, serviceRepository.countByStatusGrouped());

        long totalIncidents = byStatus.values().stream().mapToLong(Long::longValue).sum();
        long activeIncidents = byStatus.get(IncidentStatus.OPEN)
                + byStatus.get(IncidentStatus.ACKNOWLEDGED)
                + byStatus.get(IncidentStatus.INVESTIGATING);
        long closedOrResolved = byStatus.get(IncidentStatus.RESOLVED)
                + byStatus.get(IncidentStatus.CLOSED);

        long slaWarningCount = slaStatusRepository.countByResponseOrResolutionState(SlaState.WARNING);
        long slaBreachedCount = slaStatusRepository.countByResponseOrResolutionState(SlaState.BREACHED);

        Double avgResolution = incidentRepository.findAverageResolutionMinutes();
        Double roundedAvg = avgResolution != null ? Math.round(avgResolution * 100.0) / 100.0 : null;

        return new DashboardStatsResponse(
                totalIncidents,
                activeIncidents,
                closedOrResolved,
                byStatus,
                bySeverity,
                servicesByStatus,
                slaWarningCount,
                slaBreachedCount,
                roundedAvg
        );
    }

    private <E extends Enum<E>> Map<E, Long> toEnumCountMap(Class<E> enumClass, List<Object[]> rows) {
        Map<E, Long> counts = new EnumMap<>(enumClass);
        for (E constant : enumClass.getEnumConstants()) {
            counts.put(constant, 0L);
        }
        for (Object[] row : rows) {
            @SuppressWarnings("unchecked")
            E key = (E) row[0];
            Long count = ((Number) row[1]).longValue();
            counts.put(key, count);
        }
        return counts;
    }
}
