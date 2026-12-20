package com.incidentplatform.service;

import java.util.Set;

/** Reads persisted service links. Callers still have to evaluate the actor's current team roles. */
public interface ServiceTeamLookup {
    /** Unknown and unmapped services have no operational teams. */
    Set<Long> operationalTeamIds(Long serviceId);

    boolean referencesTeam(Long teamId);
}
