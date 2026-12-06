package com.incidentplatform.dashboard.service;

import com.incidentplatform.dashboard.dto.response.DashboardStatsResponse;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.incident.repository.IncidentRepository;
import com.incidentplatform.service.entity.ServiceStatus;
import com.incidentplatform.service.repository.ServiceRepository;
import com.incidentplatform.sla.entity.SlaState;
import com.incidentplatform.sla.repository.SlaStatusRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DashboardServiceTest {

    @Test
    void getStatsReturnsZeroedMapsWhenEmpty() {
        DashboardService service = createService(List.of(), List.of(), List.of(), null, 0L, 0L);

        DashboardStatsResponse stats = service.getStats();

        assertEquals(0L, stats.totalIncidents());
        assertEquals(0L, stats.activeIncidents());
        assertEquals(0L, stats.closedOrResolvedIncidents());
        assertEquals(IncidentStatus.values().length, stats.incidentsByStatus().size());
        assertEquals(IncidentSeverity.values().length, stats.incidentsBySeverity().size());
        assertEquals(ServiceStatus.values().length, stats.servicesByStatus().size());
        assertNull(stats.averageResolutionMinutes());
    }

    @Test
    void getStatsAggregatesCountsSlaAndMttr() {
        DashboardService service = createService(
                List.of(
                        new Object[]{IncidentStatus.OPEN, 3L},
                        new Object[]{IncidentStatus.INVESTIGATING, 2L},
                        new Object[]{IncidentStatus.RESOLVED, 4L}
                ),
                List.of(
                        new Object[]{IncidentSeverity.CRITICAL, 2L},
                        new Object[]{IncidentSeverity.HIGH, 7L}
                ),
                List.of(
                        new Object[]{ServiceStatus.OPERATIONAL, 5L},
                        new Object[]{ServiceStatus.DEGRADED, 1L}
                ),
                42.3456,
                1L,
                2L
        );

        DashboardStatsResponse stats = service.getStats();

        assertEquals(9L, stats.totalIncidents());
        assertEquals(5L, stats.activeIncidents());
        assertEquals(4L, stats.closedOrResolvedIncidents());
        assertEquals(3L, stats.incidentsByStatus().get(IncidentStatus.OPEN));
        assertEquals(0L, stats.incidentsByStatus().get(IncidentStatus.CLOSED));
        assertEquals(2L, stats.incidentsBySeverity().get(IncidentSeverity.CRITICAL));
        assertEquals(5L, stats.servicesByStatus().get(ServiceStatus.OPERATIONAL));
        assertEquals(1L, stats.slaWarningCount());
        assertEquals(2L, stats.slaBreachedCount());
        assertEquals(42.35, stats.averageResolutionMinutes());
    }

    private DashboardService createService(
            List<Object[]> statusRows,
            List<Object[]> severityRows,
            List<Object[]> serviceRows,
            Double avgMinutes,
            long warningCount,
            long breachedCount) {

        IncidentRepository incidentRepository = (IncidentRepository) Proxy.newProxyInstance(
                IncidentRepository.class.getClassLoader(),
                new Class<?>[]{IncidentRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "countByStatusGrouped" -> statusRows;
                    case "countBySeverityGrouped" -> severityRows;
                    case "findAverageResolutionMinutes" -> avgMinutes;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        SlaStatusRepository slaStatusRepository = (SlaStatusRepository) Proxy.newProxyInstance(
                SlaStatusRepository.class.getClassLoader(),
                new Class<?>[]{SlaStatusRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "countByResponseOrResolutionState" ->
                            args[0] == SlaState.WARNING ? warningCount : breachedCount;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        ServiceRepository serviceRepository = (ServiceRepository) Proxy.newProxyInstance(
                ServiceRepository.class.getClassLoader(),
                new Class<?>[]{ServiceRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "countByStatusGrouped" -> serviceRows;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        return new DashboardService(incidentRepository, slaStatusRepository, serviceRepository);
    }
}
