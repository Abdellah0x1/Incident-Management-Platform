package com.incidentplatform.identity.dto.response;

import com.incidentplatform.identity.entity.AccountState;
import com.incidentplatform.identity.entity.PlatformRole;
import com.incidentplatform.identity.entity.ROLE;

import java.time.LocalDateTime;

public record UserResponse(
        Long id,
        String username,
        String email,
        ROLE role,
        PlatformRole platformRole,
        AccountState accountState,
        LocalDateTime createdAt
) {
}
