package com.incidentplatform.incident.access;

/** JPQL counterpart of the operational membership check for paged reads. Bind the current user's ID. */
public final class IncidentScope {
    private IncidentScope() {}

    public static final String INVESTIGATION_IDS = """
            (select i.id from Incident i join i.service s
             where s.ownerTeamId is not null and exists (
                 select 1 from TeamMembership m
                 where m.user.id = :userId and m.teamRole in (RESPONDER, TEAM_LEAD)
                   and (m.team.id = s.ownerTeamId or m.team.id member of s.supportingTeamIds)
             ))
            """;
}
