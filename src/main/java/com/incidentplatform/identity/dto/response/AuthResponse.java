package com.incidentplatform.identity.dto.response;


import com.incidentplatform.identity.entity.PlatformRole;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class AuthResponse {
    private Long id;
    private String username;
    private String email;
    private String role;
    private PlatformRole platformRole;
}
