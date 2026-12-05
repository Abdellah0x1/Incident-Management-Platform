package com.incidentplatform.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Value("${jwt.cookieName:jwtCookie}")
    private String jwtCookieName;

    @Bean
    public OpenAPI incidentPlatformOpenAPI() {
        String schemeName = "cookieAuth";
        return new OpenAPI()
                .info(new Info()
                        .title("Incident Management Platform API")
                        .description("REST API for incident lifecycle, SLA tracking, teams, services, notifications, and audit logs.")
                        .version("1.0.0"))
                .addSecurityItem(new SecurityRequirement().addList(schemeName))
                .components(new Components()
                        .addSecuritySchemes(schemeName, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name(jwtCookieName)));
    }
}
