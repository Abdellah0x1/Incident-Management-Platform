package com.incidentplatform.sla.service;

import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.entity.SlaState;
import com.incidentplatform.sla.entity.SlaStatus;
import com.incidentplatform.sla.event.SlaBreachedEvent;
import com.incidentplatform.sla.event.SlaWarningEvent;
import com.incidentplatform.sla.repository.SlaRuleRepository;
import com.incidentplatform.sla.repository.SlaStatusRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
@Slf4j
public class SlaChecker {

    private static final int DEFAULT_WARNING_PERCENT = 75;
    private static final List<SlaState> TRACKED_STATES = List.of(SlaState.ACTIVE, SlaState.WARNING);

    private final SlaRuleRepository slaRuleRepository;
    private final SlaStatusRepository slaStatusRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Scheduled(fixedRate = 60_000)
    @Transactional
    public void checkSla() {
        List<SlaStatus> activeSlas = Stream.concat(
                        slaStatusRepository.findByResponseStateIn(TRACKED_STATES).stream(),
                        slaStatusRepository.findByResolutionStateIn(TRACKED_STATES).stream()
                )
                .distinct()
                .toList();

        if (activeSlas.isEmpty()) {
            return;
        }

        Map<IncidentSeverity, SlaRule> rulesBySeverity = slaRuleRepository.findAll().stream()
                .collect(Collectors.toMap(SlaRule::getSeverity, Function.identity(), (a, b) -> a));

        LocalDateTime now = LocalDateTime.now();

        for (SlaStatus sla : activeSlas) {
            SlaRule rule = rulesBySeverity.get(sla.getIncident().getSeverity());
            int warningPercent = rule != null ? rule.getWarningPercent() : DEFAULT_WARNING_PERCENT;
            LocalDateTime startTime = sla.getIncident().getCreatedAt() != null
                    ? sla.getIncident().getCreatedAt()
                    : sla.getCreatedAt();

            List<Object> eventsToPublish = new ArrayList<>();

            SlaState nextResponse = evaluateState(
                    sla.getResponseState(), startTime, sla.getResponseDeadline(), now, warningPercent);
            if (nextResponse != sla.getResponseState()) {
                sla.setResponseState(nextResponse);
                eventsToPublish.add(createEvent(sla, "RESPONSE", nextResponse));
            }

            SlaState nextResolution = evaluateState(
                    sla.getResolutionState(), startTime, sla.getResolutionDeadline(), now, warningPercent);
            if (nextResolution != sla.getResolutionState()) {
                sla.setResolutionState(nextResolution);
                eventsToPublish.add(createEvent(sla, "RESOLUTION", nextResolution));
            }

            if (!eventsToPublish.isEmpty()) {
                slaStatusRepository.save(sla);
                eventsToPublish.forEach(applicationEventPublisher::publishEvent);
            }
        }
    }

    private SlaState evaluateState(
            SlaState currentState,
            LocalDateTime startTime,
            LocalDateTime deadline,
            LocalDateTime now,
            int warningPercent) {
        if (currentState != SlaState.ACTIVE && currentState != SlaState.WARNING) {
            return currentState;
        }
        if (now.isAfter(deadline)) {
            return SlaState.BREACHED;
        }
        if (currentState == SlaState.ACTIVE && isWarningReached(startTime, deadline, now, warningPercent)) {
            return SlaState.WARNING;
        }
        return currentState;
    }

    private boolean isWarningReached(
            LocalDateTime startTime,
            LocalDateTime deadline,
            LocalDateTime now,
            int warningPercent) {
        if (startTime == null) {
            return false;
        }
        long totalSeconds = Duration.between(startTime, deadline).getSeconds();
        long elapsedSeconds = Duration.between(startTime, now).getSeconds();
        return totalSeconds > 0 && (elapsedSeconds * 100.0 / totalSeconds) >= warningPercent;
    }

    private Object createEvent(SlaStatus sla, String slaType, SlaState newState) {
        if (newState == SlaState.BREACHED) {
            log.warn("SLA {} BREACHED for incident #{}", slaType, sla.getIncident().getId());
            return new SlaBreachedEvent(sla, slaType);
        }
        log.info("SLA {} WARNING for incident #{}", slaType, sla.getIncident().getId());
        return new SlaWarningEvent(sla, slaType);
    }
}
