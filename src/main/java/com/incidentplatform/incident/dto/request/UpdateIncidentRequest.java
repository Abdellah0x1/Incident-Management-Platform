package com.incidentplatform.incident.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.incidentplatform.incident.entity.IncidentSeverity;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateIncidentRequest implements IncidentRequest {
    @Size(max = 200, message = "Title must not exceed 200 characters")
    private String title;
    private String description;
    private IncidentSeverity severity;

    // An omitted field leaves the service alone. Explicit null would request an unlink.
    @Positive
    @JsonSetter(nulls = Nulls.FAIL)
    private Long serviceId;
}
