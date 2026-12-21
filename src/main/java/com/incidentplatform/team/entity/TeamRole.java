package com.incidentplatform.team.entity;

public enum TeamRole {
    OBSERVER, RESPONDER, TEAM_LEAD;

    public boolean canRespond() {
        return this == RESPONDER || this == TEAM_LEAD;
    }
}
