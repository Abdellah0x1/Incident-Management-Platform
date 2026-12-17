package com.incidentplatform.sla.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.incident.entity.IncidentStatus;
import com.incidentplatform.sla.dto.response.SlaStatusResponse;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.entity.SlaState;
import com.incidentplatform.sla.entity.SlaStatus;
import com.incidentplatform.sla.mapper.SlaMapper;
import com.incidentplatform.sla.repository.SlaRuleRepository;
import com.incidentplatform.sla.repository.SlaStatusRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class SlaServiceTest {

    private Map<Long, SlaStatus> statusStore;
    private Map<IncidentSeverity, SlaRule> ruleStore;
    private SlaService slaService;
    private Incident incident;

    @BeforeEach
    void setUp() {
        statusStore = new HashMap<>();
        ruleStore = new HashMap<>();
        AtomicLong seq = new AtomicLong(1L);

        SlaRule criticalRule = new SlaRule();
        criticalRule.setId(1L);
        criticalRule.setSeverity(IncidentSeverity.CRITICAL);
        criticalRule.setResponseMinutes(15);
        criticalRule.setResolutionMinutes(60);
        criticalRule.setWarningPercent(75);
        ruleStore.put(IncidentSeverity.CRITICAL, criticalRule);

        incident = new Incident();
        incident.setId(10L);
        incident.setTitle("Database down");
        incident.setSeverity(IncidentSeverity.CRITICAL);
        incident.setStatus(IncidentStatus.OPEN);
        incident.setCreatedAt(LocalDateTime.of(2026, 12, 1, 10, 0));

        SlaStatusRepository statusRepository = (SlaStatusRepository) Proxy.newProxyInstance(
                SlaStatusRepository.class.getClassLoader(),
                new Class<?>[]{SlaStatusRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        SlaStatus s = (SlaStatus) args[0];
                        if (s.getId() == null) {
                            s.setId(seq.getAndIncrement());
                        }
                        statusStore.put(s.getIncident().getId(), s);
                        yield s;
                    }
                    case "findByIncidentId" -> Optional.ofNullable(statusStore.get(args[0]));
                    case "delete" -> {
                        SlaStatus s = (SlaStatus) args[0];
                        statusStore.remove(s.getIncident().getId());
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        SlaRuleRepository ruleRepository = (SlaRuleRepository) Proxy.newProxyInstance(
                SlaRuleRepository.class.getClassLoader(),
                new Class<?>[]{SlaRuleRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findBySeverity" -> Optional.ofNullable(ruleStore.get(args[0]));
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        slaService = new SlaService(statusRepository, ruleRepository, new SlaMapper());
    }

    @Test
    void initializeSlaComputesDeadlinesFromIncidentCreatedAt() {
        slaService.initializeSla(incident);

        SlaStatusResponse status = slaService.getSlaStatusByIncidentId(10L);
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 15), status.responseDeadline());
        assertEquals(LocalDateTime.of(2026, 12, 1, 11, 0), status.resolutionDeadline());
        assertEquals(SlaState.ACTIVE, status.responseState());
        assertEquals(SlaState.ACTIVE, status.resolutionState());
    }

    @Test
    @Tag("legacy-gap")
    void missingRuleCurrentlyInterruptsInitialization() {
        ruleStore.remove(incident.getSeverity());

        assertThrows(ResourceNotFoundException.class, () -> slaService.initializeSla(incident));
        assertTrue(statusStore.isEmpty());
    }

    // Characterize the window between a deadline and the next scheduled check.
    // These assertions must change when the service starts evaluating action times.
    @ParameterizedTest
    @EnumSource(value = SlaState.class, names = {"ACTIVE", "WARNING"})
    @Tag("legacy-gap")
    void lateActionsCurrentlyCountAsMetBeforeTheNextScan(SlaState initial) {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:15:20Z"), ZoneOffset.UTC);
        LocalDateTime acknowledged = LocalDateTime.now(clock);
        LocalDateTime resolved = acknowledged.plusMinutes(45);
        slaService.initializeSla(incident);
        SlaStatus status = statusStore.get(incident.getId());
        status.setResponseState(initial);
        status.setResolutionState(initial);

        assertEquals(status.getResponseDeadline().plusSeconds(20), acknowledged);
        incident.setAcknowledgedAt(acknowledged);
        assertEquals(SlaState.MET, slaService.markResponseMet(incident).responseState());

        assertEquals(status.getResolutionDeadline().plusSeconds(20), resolved);
        incident.setResolvedAt(resolved);
        assertEquals(SlaState.MET, slaService.markResolutionMet(incident).resolutionState());
    }

    @Test
    void markResponseAndResolutionMetUpdatesStatesWithoutOverwritingBreached() {
        slaService.initializeSla(incident);

        SlaStatusResponse afterResponse = slaService.markResponseMet(incident);
        assertEquals(SlaState.MET, afterResponse.responseState());
        assertEquals(SlaState.ACTIVE, afterResponse.resolutionState());

        // Simulate resolution breach before resolving
        statusStore.get(10L).setResolutionState(SlaState.BREACHED);
        SlaStatusResponse afterResolve = slaService.markResolutionMet(incident);
        assertEquals(SlaState.MET, afterResolve.responseState());
        assertEquals(SlaState.BREACHED, afterResolve.resolutionState());
    }

    @Test
    void deleteSlaIsNoOpWhenMissingAndDeletesExisting() {
        assertDoesNotThrow(() -> slaService.deleteSla(999L));

        slaService.initializeSla(incident);
        slaService.deleteSla(10L);
        assertThrows(ResourceNotFoundException.class, () -> slaService.getSlaStatusByIncidentId(10L));
    }
}
