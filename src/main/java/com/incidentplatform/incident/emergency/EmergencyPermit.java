package com.incidentplatform.incident.emergency;

import com.incidentplatform.incident.access.IncidentCommands.Locked;
import org.springframework.security.access.AccessDeniedException;

import static com.incidentplatform.incident.emergency.EmergencyGrant.*;

/** Constructed only after claim, current account and domain checks under lock. Never a request DTO. */
public final class EmergencyPermit {
    private final Scope scope;
    private final Locked locked;

    EmergencyPermit(Scope scope, Locked locked) {
        this.scope = scope;
        this.locked = locked;
    }

    public Scope scope() {
        return scope;
    }

    public Locked require(Action action) {
        if (scope.action() != action) throw new AccessDeniedException("Wrong emergency action");
        return locked;
    }
}
