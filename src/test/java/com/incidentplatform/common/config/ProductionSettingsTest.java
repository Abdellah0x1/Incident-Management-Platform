package com.incidentplatform.common.config;

import com.incidentplatform.common.utils.JwtUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class ProductionSettingsTest {

    @Test
    void missingSettingsPreventContextStartup() {
        new ApplicationContextRunner()
                .withPropertyValues("spring.profiles.active=prod", "spring.datasource.url=", "jwt.secret=")
                .withUserConfiguration(ProductionSettings.class)
                .run(context -> {
                    var failure = context.getStartupFailure();
                    assertNotNull(failure);
                    assertTrue(failure.getMessage().contains("spring.datasource.url"));
                    assertTrue(failure.getMessage().contains("jwt.secret"));
                });
    }

    @Test
    void reportsMissingPropertiesTogetherWithoutPrintingValues() {
        var env = new MockEnvironment().withProperty("spring.datasource.password", "sensitive-value");
        var failure = assertThrows(IllegalStateException.class, () -> ProductionSettings.validate(env));
        for (String name : new String[]{"spring.datasource.url", "jwt.secret", "jwt.expiration", "minio.endpoint",
                "minio.access-key", "minio.secret-key", "cors.allowed-origins", "jwt.cookieSecure"}) {
            assertTrue(failure.getMessage().contains(name));
        }
        assertFalse(failure.getMessage().contains("sensitive-value"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "http://public.example", "https://app.example/path",
            "https://trusted.example,https://*.example", "https://user@app.example", "https://app.example?query"})
    void rejectsUnsafeOrigins(String origin) {
        var env = new MockEnvironment().withProperty("cors.allowed-origins", origin);
        var failure = assertThrows(IllegalStateException.class, () -> ProductionSettings.validate(env));
        assertTrue(failure.getMessage().contains("cors.allowed-origins"));
    }

    @Test
    void rejectsDevelopmentSettingsInProduction() {
        var env = new MockEnvironment();
        env.setActiveProfiles("prod", "dev");
        assertThrows(IllegalStateException.class, () -> ProductionSettings.validate(env));
    }

    @Test
    void rejectsWeakOrMalformedSigningKeysWithoutEchoingThem() {
        for (String secret : new String[]{"short-key", "invalid!"}) {
            var failure = assertThrows(IllegalArgumentException.class,
                    () -> new JwtUtils(secret, "jwtCookie", 60000, true));
            assertTrue(failure.getMessage().contains("JWT_SECRET"));
            assertFalse(failure.getMessage().contains(secret));
        }
    }
}
