package com.incidentplatform.identity.dto.response;

public record AccountStateResponse(UserResponse user, boolean changed, long outstandingCount,
                                   String outstandingAssignments) {
}
