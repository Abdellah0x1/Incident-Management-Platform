package com.incidentplatform.incident.emergency;

import com.incidentplatform.common.config.CorsProperties;
import com.incidentplatform.incident.dto.request.CreateCommentRequest;
import com.incidentplatform.incident.dto.response.CommentResponse;
import com.incidentplatform.incident.dto.response.IncidentResponse;
import com.incidentplatform.incident.service.CommentService;
import com.incidentplatform.incident.service.IncidentService;
import static com.incidentplatform.incident.emergency.EmergencyGrant.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.cors.CorsUtils;

import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
class EmergencyController {
    private final EmergencyGrants grants;
    private final EmergencyExecutor executor;
    private final IncidentService incidents;
    private final CommentService comments;
    private final CorsProperties cors;

    @ModelAttribute
    void protect(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        var origin = request.getHeader("Origin");
        if (!"confirm".equals(request.getHeader("X-Emergency-Action"))
                || (CorsUtils.isCorsRequest(request) && !cors.getAllowedOrigins().contains(origin))) {
            throw new AccessDeniedException("Explicit emergency request required");
        }
    }

    @PostMapping("/emergency-grants")
    @ResponseStatus(HttpStatus.CREATED)
    EmergencyGrant.Issued issue(@Valid @RequestBody EmergencyGrant.Issue request) {
        return grants.issue(request);
    }

    @PostMapping("/emergency/services/{id}/create")
    @ResponseStatus(HttpStatus.CREATED)
    IncidentResponse create(@PathVariable long id, @Valid @RequestBody Submission body) {
        body.validate(Action.CREATE);
        return executor.execute(body.grantId(), Target.SERVICE, id, Action.CREATE,
                permit -> incidents.emergency(permit, body.title(), body.description()));
    }

    @PostMapping("/emergency/incidents/{id}/{operation:edit|change-severity|assign|acknowledge|investigate|resolve|reopen|close}")
    IncidentResponse command(@PathVariable long id, @PathVariable String operation,
                             @Valid @RequestBody Submission body) {
        var action = Action.valueOf(operation.replace('-', '_').toUpperCase(java.util.Locale.ROOT));
        body.validate(action);
        return executor.execute(body.grantId(), Target.INCIDENT, id, action,
                permit -> incidents.emergency(permit, body.title(), body.description()));
    }

    @PostMapping("/emergency/incidents/{id}/comment")
    @ResponseStatus(HttpStatus.CREATED)
    CommentResponse comment(@PathVariable long id, @Valid @RequestBody Submission body) {
        body.validate(Action.COMMENT);
        return executor.execute(body.grantId(), Target.INCIDENT, id, Action.COMMENT,
                permit -> comments.emergencyComment(permit, new CreateCommentRequest(body.content())));
    }

    @ExceptionHandler(EmergencyExecutor.Expired.class)
    @ResponseStatus(HttpStatus.GONE)
    Map<String, String> expired() {
        return Map.of("code", "GRANT_EXPIRED");
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    Map<String, String> unavailable() {
        return Map.of("code", "EMERGENCY_UNAVAILABLE");
    }
}
