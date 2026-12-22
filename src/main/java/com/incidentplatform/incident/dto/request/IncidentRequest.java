package com.incidentplatform.incident.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;

/** Keep the set of writable fields explicit on incident commands. */
interface IncidentRequest {
    @JsonAnySetter
    default void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported incident field");
    }
}
