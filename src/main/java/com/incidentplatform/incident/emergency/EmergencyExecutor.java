package com.incidentplatform.incident.emergency;

import com.incidentplatform.common.Exception.ConflictException;
import com.incidentplatform.incident.access.IncidentCommands;
import com.incidentplatform.incident.dto.response.IncidentResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Function;

import static com.incidentplatform.incident.emergency.EmergencyGrant.*;
import static com.incidentplatform.incident.emergency.EmergencyLedger.*;

@Service
@Slf4j
class EmergencyExecutor {
    private final TransactionTemplate transaction;
    private final EmergencyLedger ledger;
    private final EmergencyJournal journal;
    private final EmergencyGrants grants;
    private final Clock clock;
    private final IncidentCommands commands;

    EmergencyExecutor(PlatformTransactionManager manager, EmergencyLedger ledger, EmergencyJournal journal,
                      EmergencyGrants grants, Clock clock, IncidentCommands commands) {
        this.commands = commands;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.ledger = ledger;
        this.journal = journal;
        this.grants = grants;
        this.clock = clock;
    }

    static class Expired extends RuntimeException {}

    // Return denials to the caller so the audit insert commits before the HTTP error.
    private RuntimeException reserve(UUID id, Target type, long target, Action action) {
        Row row = ledger.lock(id);
        var actor = grants.admin();
        var now = clock.instant();
        boolean matches = row != null && row.matches(actor.getId(), actor.getSessionGeneration(), type, target, action);
        if (!matches || row.state() != State.ISSUED) {
            journal.append(row == null ? null : id, actor.getId(), type.name(), target, action.name(),
                    now, "DENIED", null, null);
            if (!matches) return new AccessDeniedException("Invalid grant");
            if (row.state() == State.EXPIRED) return new Expired();
            return new ConflictException("GRANT_SPENT", "Request a new emergency grant");
        }
        if (row.expired(now)) {
            ledger.move(row, State.EXPIRED, now, null);
            return new Expired();
        }
        ledger.move(row, State.CLAIMED, now, null);
        return null;
    }

    <T> T execute(UUID id, Target type, long target, Action action, Function<EmergencyPermit, T> operation) {
        var denial = transaction.execute(tx -> reserve(id, type, target, action));
        if (denial != null) throw denial;
        try {
            return transaction.execute(tx -> {
                var claim = ledger.lock(id);
                if (claim == null || claim.state() != State.CLAIMED) {
                    throw new AccessDeniedException("Inactive claim");
                }
                if (claim.expired(clock.instant())) throw new Expired();
                var scope = claim.scope();
                var locked = commands.lockEmergency(type == Target.INCIDENT ? target : null,
                        claim.serviceId(), scope.assigneeId(), claim.actor(), claim.generation());
                if (action.destination() != null && (locked.incident().getStatus() != claim.source()
                        || !claim.source().canTransitionTo(action.destination()))) {
                    throw new ConflictException("STATUS_CHANGED", "Request a new grant for the current status");
                }
                if (claim.expired(clock.instant())) throw new Expired();
                var result = operation.apply(new EmergencyPermit(scope, locked));
                Long created = action == Action.CREATE && result instanceof IncidentResponse incident
                        ? incident.id() : null;
                ledger.move(claim, State.SUCCEEDED, clock.instant(), created);
                return result;
            });
        } catch (RuntimeException failure) {
            // The protected transaction has already ended. Never retry the operation.
            transaction.executeWithoutResult(tx -> {
                var claim = ledger.lock(id);
                if (claim != null && claim.state() == State.CLAIMED) {
                    ledger.move(claim, failure instanceof Expired ? State.EXPIRED : State.FAILED,
                            clock.instant(), null);
                }
            });
            throw failure;
        }
    }

    @Scheduled(fixedDelay = 60000)
    void reconcile() {
        transaction.executeWithoutResult(tx -> {
            var now = clock.instant();
            for (var row : ledger.pending(now, now.minus(Duration.ofMinutes(10)))) {
                boolean abandoned = row.state() == State.CLAIMED;
                if (abandoned) log.warn("Found an abandoned emergency attempt for actor {}", row.actor());
                ledger.move(row, abandoned ? State.FAILED : State.EXPIRED, now, null);
            }
        });
    }
}
