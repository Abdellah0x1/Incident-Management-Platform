package com.incidentplatform.common.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
class ProductionSettings {

    // Check configuration before Flyway, the connection pool or the web server starts.
    @Bean
    static BeanFactoryPostProcessor validateProductionSettings(Environment environment) {
        return factory -> validate(environment);
    }

    static void validate(Environment env) {
        if (env.matchesProfiles("dev", "test")) {
            throw new IllegalStateException("Activate prod without dev or test");
        }

        var missing = new ArrayList<String>();
        for (String key : List.of("spring.datasource.url", "spring.datasource.username",
                "spring.datasource.password", "jwt.secret", "jwt.expiration",
                "minio.endpoint", "minio.access-key", "minio.secret-key", "minio.bucket")) {
            if (!StringUtils.hasText(env.getProperty(key))) {
                missing.add(key);
            }
        }
        List<String> origins = Binder.get(env).bind("cors.allowed-origins", Bindable.listOf(String.class))
                .orElse(List.of());
        if (origins.isEmpty() || origins.stream().anyMatch(origin -> !isHttpsOrigin(origin))) {
            missing.add("cors.allowed-origins (explicit HTTPS origins only)");
        }
        if (!env.getProperty("jwt.cookieSecure", Boolean.class, false)) {
            missing.add("jwt.cookieSecure (must be true)");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing or invalid production settings: " + String.join(", ", missing));
        }
    }

    private static boolean isHttpsOrigin(String origin) {
        try {
            URI uri = URI.create(origin);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawAuthority().equals(uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort()))
                    && uri.getPort() != 0 && uri.getPort() <= 65535
                    && uri.getRawPath().isEmpty() && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
