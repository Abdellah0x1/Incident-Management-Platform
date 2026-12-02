package com.incidentplatform.sla.service;

import com.incidentplatform.incident.entity.Incident;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.entity.SlaState;
import com.incidentplatform.sla.entity.SlaStatus;
import com.incidentplatform.sla.event.SlaBreachedEvent;
import com.incidentplatform.sla.event.SlaWarningEvent;
import com.incidentplatform.sla.repository.SlaRuleRepository;
import com.incidentplatform.sla.repository.SlaStatusRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SlaCheckerTest {

    private Map<Long, SlaStatus> statusStore;
    private List<Object> publishedEvents;
    private SlaChecker slaChecker;

    @BeforeEach
    void setUp() {
        statusStore = new HashMap<>();
        publishedEvents = new ArrayList<>();

        SlaRule rule = new SlaRule();
        rule.setId(1L);
        rule.setSeverity(IncidentSeverity.CRITICAL);
        rule.setResponseMinutes(100);
        rule.setResolutionMinutes(200);
        rule.setWarningPercent(75);

        SlaRuleRepository ruleRepository = (SlaRuleRepository) Proxy.newProxyInstance(
                SlaRuleRepository.class.getClassLoader(),
                new Class<?>[]{SlaRuleRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findAll" -> List.of(rule);
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        SlaStatusRepository statusRepository = (SlaStatusRepository) Proxy.newProxyInstance(
                SlaStatusRepository.class.getClassLoader(),
                new Class<?>[]{SlaStatusRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByResponseStateIn" -> {
                        @SuppressWarnings("unchecked")
                        Collection<SlaState> states = (Collection<SlaState>) args[0];
                        yield statusStore.values().stream()
                                .filter(s -> states.contains(s.getResponseState()))
                                .toList();
                    }
                    case "findByResolutionStateIn" -> {
                        @SuppressWarnings("unchecked")
                        Collection<SlaState> states = (Collection<SlaState>) args[0];
                        yield statusStore.values().stream()
                                .filter(s -> states.contains(s.getResolutionState()))
                                .toList();
                    }
                    case "save" -> {
                        SlaStatus s = (SlaStatus) args[0];
                        statusStore.put(s.getId(), s);
                        yield s;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        ApplicationEventPublisher publisher = publishedEvents::add;
        slaChecker = new SlaChecker(ruleRepository, statusRepository, publisher);
    }

    @Test
    void checkSlaTriggersWarningAndDoesNotOverwriteMetResponse() {
        LocalDateTime now = LocalDateTime.now();

        Incident incident = new Incident();
        incident.setId(1L);
        incident.setSeverity(IncidentSeverity.CRITICAL);
        incident.setCreatedAt(now.minusMinutes(80));

        SlaStatus sla = new SlaStatus();
        sla.setId(1L);
        sla.setIncident(incident);
        // Response already MET, even though its deadline has passed
        sla.setResponseState(SlaState.MET);
        sla.setResponseDeadline(now.minusMinutes(10));
        // Resolution is at 80% elapsed (>= 75% warning threshold)
        sla.setResolutionState(SlaState.ACTIVE);
        sla.setResolutionDeadline(now.plusMinutes(20));
        statusStore.put(1L, sla);

        slaChecker.checkSla();

        assertEquals(SlaState.MET, sla.getResponseState());
        assertEquals(SlaState.WARNING, sla.getResolutionState());
        assertEquals(1, publishedEvents.size());
        assertInstanceOf(SlaWarningEvent.class, publishedEvents.get(0));

        // Second run must not re-fire warning
        publishedEvents.clear();
        slaChecker.checkSla();
        assertTrue(publishedEvents.isEmpty());
    }

    @Test
    void checkSlaBreachesBothResponseAndResolutionIndependently() {
        LocalDateTime now = LocalDateTime.now();

        Incident incident = new Incident();
        incident.setId(2L);
        incident.setSeverity(IncidentSeverity.CRITICAL);
        incident.setCreatedAt(now.minusMinutes(120));

        SlaStatus sla = new SlaStatus();
        sla.setId(2L);
        sla.setIncident(incident);
        sla.setResponseState(SlaState.ACTIVE);
        sla.setResponseDeadline(now.minusMinutes(20));
        sla.setResolutionState(SlaState.WARNING);
        sla.setResolutionDeadline(now.minusMinutes(5));
        statusStore.put(2L, sla);

        slaChecker.checkSla();

        assertEquals(SlaState.BREACHED, sla.getResponseState());
        assertEquals(SlaState.BREACHED, sla.getResolutionState());
        assertEquals(2, publishedEvents.size());
        assertTrue(publishedEvents.stream().allMatch(e -> e instanceof SlaBreachedEvent));
    }
}
