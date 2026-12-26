package com.incidentplatform.incident.emergency;

import com.incidentplatform.common.config.CorsProperties;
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
