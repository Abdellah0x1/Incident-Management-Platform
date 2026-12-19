package com.incidentplatform;

import com.incidentplatform.identity.config.AdminSeeder;
import com.incidentplatform.sla.config.SlaRuleSeeder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

class RuntimeBootstrapIT {

    @Test
    void productionStartsWithoutSeedDataAndBootstrapsOnlyOnce() {
        String key = Base64.getUrlEncoder().encodeToString(UUID.randomUUID().toString().getBytes(UTF_8));
        String password = UUID.randomUUID().toString();
        try (var db = new PostgreSQLContainer("postgres:18.4-alpine")) {
            db.start();
            try (var app = start(db, key, false, "", "")) {
                assertTrue(app.getBeansOfType(AdminSeeder.class).isEmpty());
                assertTrue(app.getBeansOfType(SlaRuleSeeder.class).isEmpty());
                var sql = app.getBean(JdbcTemplate.class);
                assertEquals(0, sql.queryForObject("select count(*) from users", Integer.class));
                assertEquals(0, sql.queryForObject("select count(*) from sla_rules", Integer.class));
            }

            String token;
            try (var app = start(db, key, true, "first", password)) {
                var client = client(app);
                client.get().uri("/actuator/health").exchange().expectStatus().isOk();
                client.options().uri("/api/auth/login")
                        .header("Origin", "https://app.example.test")
                        .header("Access-Control-Request-Method", "POST")
                        .exchange().expectStatus().isOk()
                        .expectHeader().valueEquals("Access-Control-Allow-Origin", "https://app.example.test");
                client.options().uri("/api/auth/login")
                        .header("Origin", "https://untrusted.example.test")
                        .header("Access-Control-Request-Method", "POST")
                        .exchange().expectStatus().isForbidden();

                var login = client.post().uri("/api/auth/login").contentType(APPLICATION_JSON)
                        .body(Map.of("email", "first@example.test", "password", password))
                        .exchange().expectStatus().isOk().returnResult();
                var cookie = login.getResponseCookies().getFirst("jwtCookie");
                assertNotNull(cookie);
                assertTrue(cookie.isSecure());
                assertTrue(cookie.isHttpOnly());
                assertEquals("Lax", cookie.getSameSite());
                assertEquals("/api", cookie.getPath());
                assertEquals(Duration.ofMinutes(10), cookie.getMaxAge());
                token = cookie.getValue();
            }

            // A different identity on restart must never grant a second admin or reset the first.
            try (var app = start(db, key, true, "second", UUID.randomUUID().toString())) {
                var sql = app.getBean(JdbcTemplate.class);
                assertEquals(1, sql.queryForObject("select count(*) from users", Integer.class));
                assertEquals(0, sql.queryForObject("select count(*) from sla_rules", Integer.class));
                var client = client(app);
                client.get().uri("/api/users/me").cookie("jwtCookie", token).exchange().expectStatus().isOk()
                        .expectBody().jsonPath("$.username").isEqualTo("first").jsonPath("$.platformRole").isEqualTo("ADMIN")
                        .jsonPath("$.role").isEqualTo("VIEWER");
                client.post().uri("/api/auth/login").contentType(APPLICATION_JSON)
                        .body(Map.of("email", "first@example.test", "password", password))
                        .exchange().expectStatus().isOk();
                var logout = client.post().uri("/api/auth/logout").exchange().expectStatus().isOk().returnResult();
                var cleared = logout.getResponseCookies().getFirst("jwtCookie");
                assertNotNull(cleared);
                assertEquals(Duration.ZERO, cleared.getMaxAge());
                assertTrue(cleared.isSecure());
                assertEquals("Lax", cleared.getSameSite());
                assertEquals("/api", cleared.getPath());
            }
        }
    }

    private RestTestClient client(ConfigurableApplicationContext app) {
        int port = ((WebServerApplicationContext) app).getWebServer().getPort();
        return RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    private ConfigurableApplicationContext start(PostgreSQLContainer db, String key, boolean bootstrap,
                                                String username, String password) {
        return new SpringApplicationBuilder(BackendApplication.class).run(
                "--spring.profiles.active=prod", "--server.port=0", "--server.address=127.0.0.1",
                "--spring.docker.compose.enabled=false", "--logging.level.root=WARN",
                "--spring.datasource.url=" + db.getJdbcUrl(), "--spring.datasource.username=" + db.getUsername(),
                "--spring.datasource.password=" + db.getPassword(), "--spring.flyway.url=" + db.getJdbcUrl(),
                "--spring.flyway.user=" + db.getUsername(), "--spring.flyway.password=" + db.getPassword(),
                "--minio.endpoint=http://127.0.0.1:1", "--minio.access-key=test-only", "--minio.secret-key=test-only",
                "--cors.allowed-origins=https://app.example.test,https://other.example.test",
                "--jwt.secret=" + key, "--jwt.expiration=600000",
                "--app.bootstrap.enabled=" + bootstrap, "--app.bootstrap.username=" + username,
                "--app.bootstrap.email=" + username + "@example.test", "--app.bootstrap.password=" + password);
    }
}
