package com.incidentplatform.sla.service;

import com.incidentplatform.common.Exception.ResourceNotFoundException;
import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.sla.dto.request.SlaRuleRequest;
import com.incidentplatform.sla.dto.response.SlaRuleResponse;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.mapper.SlaMapper;
import com.incidentplatform.sla.repository.SlaRuleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class SlaRuleServiceTest {

    private Map<Long, SlaRule> ruleStore;
    private SlaRuleService slaRuleService;

    @BeforeEach
    void setUp() {
        ruleStore = new HashMap<>();
        AtomicLong seq = new AtomicLong(1L);

        SlaRuleRepository ruleRepository = (SlaRuleRepository) Proxy.newProxyInstance(
                SlaRuleRepository.class.getClassLoader(),
                new Class<?>[]{SlaRuleRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findAll" -> ruleStore.values().stream().toList();
                    case "findById" -> Optional.ofNullable(ruleStore.get(args[0]));
                    case "findBySeverity" -> ruleStore.values().stream()
                            .filter(r -> r.getSeverity() == args[0])
                            .findFirst();
                    case "save" -> {
                        SlaRule rule = (SlaRule) args[0];
                        if (rule.getId() == null) {
                            rule.setId(seq.getAndIncrement());
                        }
                        ruleStore.put(rule.getId(), rule);
                        yield rule;
                    }
                    case "delete" -> {
                        SlaRule rule = (SlaRule) args[0];
                        ruleStore.remove(rule.getId());
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        slaRuleService = new SlaRuleService(ruleRepository, new SlaMapper());
    }

    @Test
    void upsertCreatesAndUpdatesRuleForSeverity() {
        SlaRuleResponse created = slaRuleService.upsertRule(
                new SlaRuleRequest(IncidentSeverity.CRITICAL, 15, 60, 75));
        assertNotNull(created.id());
        assertEquals(15, created.responseMinutes());

        SlaRuleResponse updated = slaRuleService.upsertRule(
                new SlaRuleRequest(IncidentSeverity.CRITICAL, 10, 45, 80));
        assertEquals(created.id(), updated.id());
        assertEquals(10, updated.responseMinutes());
        assertEquals(45, updated.resolutionMinutes());
        assertEquals(80, updated.warningPercent());

        List<SlaRuleResponse> all = slaRuleService.getAllRules();
        assertEquals(1, all.size());
    }

    @Test
    void getRuleBySeverityThrowsWhenMissing() {
        assertThrows(ResourceNotFoundException.class,
                () -> slaRuleService.getRuleBySeverity(IncidentSeverity.LOW));
    }

    @Test
    void deleteRuleRemovesExistingAndThrowsWhenMissing() {
        SlaRuleResponse created = slaRuleService.upsertRule(
                new SlaRuleRequest(IncidentSeverity.HIGH, 30, 240, 75));
        slaRuleService.deleteRule(created.id());
        assertTrue(ruleStore.isEmpty());

        assertThrows(ResourceNotFoundException.class, () -> slaRuleService.deleteRule(999L));
    }
}
