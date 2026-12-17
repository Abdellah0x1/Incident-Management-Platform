package com.incidentplatform.sla.config;

import com.incidentplatform.incident.entity.IncidentSeverity;
import com.incidentplatform.sla.entity.SlaRule;
import com.incidentplatform.sla.repository.SlaRuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Profile("dev")
@RequiredArgsConstructor
@Slf4j
public class SlaRuleSeeder implements ApplicationRunner {

    private final SlaRuleRepository slaRuleRepository;

    @Override
    public void run(ApplicationArguments args) {
        if (slaRuleRepository.count() > 0) {
            return;
        }

        List<SlaRule> defaults = List.of(
                createRule(IncidentSeverity.CRITICAL, 15, 60, 75),
                createRule(IncidentSeverity.HIGH, 30, 240, 75),
                createRule(IncidentSeverity.MEDIUM, 120, 1440, 75),
                createRule(IncidentSeverity.LOW, 480, 4320, 75)
        );

        slaRuleRepository.saveAll(defaults);
        log.info("Seeded {} default SLA rules", defaults.size());
    }

    private SlaRule createRule(IncidentSeverity severity, long responseMinutes, long resolutionMinutes, int warningPercent) {
        SlaRule rule = new SlaRule();
        rule.setSeverity(severity);
        rule.setResponseMinutes(responseMinutes);
        rule.setResolutionMinutes(resolutionMinutes);
        rule.setWarningPercent(warningPercent);
        return rule;
    }
}
