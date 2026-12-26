package com.incidentplatform.incident.emergency;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static com.incidentplatform.incident.emergency.EmergencyGrant.*;
import static com.incidentplatform.incident.emergency.EmergencyLedger.*;
import static com.incidentplatform.incident.entity.IncidentStatus.OPEN;
import static org.junit.jupiter.api.Assertions.*;

class EmergencyLedgerTest {
    private final Instant expiry = Instant.parse("2026-12-12T09:05:00Z");
    private final Scope scope = new Scope(Target.INCIDENT, 401, Action.CLOSE, null, null, null, null, null);
    private final Row row = new Row(UUID.randomUUID(), 103, 4, scope, 301, OPEN, expiry, State.ISSUED);

    @Test
    void expiryIsExclusiveEvenWithoutTheSweeper() {
        assertFalse(row.expired(expiry.minusNanos(1)));
        assertTrue(row.expired(expiry));
        assertTrue(row.expired(expiry.plusSeconds(1)));
    }

    @Test
    void matchesOnlyTheOriginalActorGenerationResourceAndOperation() {
        assertTrue(row.matches(103, 4, Target.INCIDENT, 401, Action.CLOSE));
        assertFalse(row.matches(102, 4, Target.INCIDENT, 401, Action.CLOSE));
        assertFalse(row.matches(103, 5, Target.INCIDENT, 401, Action.CLOSE));
        assertFalse(row.matches(103, 4, Target.SERVICE, 401, Action.CLOSE));
        assertFalse(row.matches(103, 4, Target.INCIDENT, 402, Action.CLOSE));
        assertFalse(row.matches(103, 4, Target.INCIDENT, 401, Action.RESOLVE));
    }
}
