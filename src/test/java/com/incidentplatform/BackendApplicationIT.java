package com.incidentplatform;

import com.incidentplatform.incident.dto.response.IncidentResponse;
import com.incidentplatform.incident.storage.FileStorageService;
import com.incidentplatform.sla.dto.response.SlaRuleResponse;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.ByteArrayInputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.MULTIPART_FORM_DATA;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext
@Sql(scripts = {"/fixtures/current.sql", "/fixtures/sla-rules.sql", "/fixtures/incident-ownership.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class BackendApplicationIT {

    private static final String PASSWORD = "fixture-login-only";
    private static final String COOKIE = "jwtCookie";

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.4-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
        properties.add("spring.flyway.url", postgres::getJdbcUrl);
        properties.add("spring.flyway.user", postgres::getUsername);
        properties.add("spring.flyway.password", postgres::getPassword);
    }

    @MockitoBean
    FileStorageService storage;

    @Autowired
    JdbcTemplate sql;

    private RestTestClient client;

    @BeforeAll
    static void enableFixtureLogin(@Autowired JdbcTemplate sql, @Autowired PasswordEncoder encoder) {
        assertEquals(6, sql.update("UPDATE users SET password = ? WHERE id BETWEEN 101 AND 106",
                encoder.encode(PASSWORD)));
    }

    @BeforeEach
    void connect(@LocalServerPort int port) {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @Test
    void contextLoads(@Autowired Flyway flyway) {
        flyway.validate();
        assertEquals(0, flyway.info().pending().length);
        assertEquals(1, sql.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success", Integer.class));
    }

    @Test
    void anonymousReadsAndBadPasswordsAreRejected() {
        client.get().uri("/api/incidents/401/timeline").exchange().expectStatus().isUnauthorized();
        client.get().uri("/api/incidents/401").exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.message").isEqualTo("Authentication required");
        client.get().uri("/api/users/me").cookie(COOKIE, "malformed").exchange()
                .expectStatus().isUnauthorized();
        client.post().uri("/api/auth/login").contentType(APPLICATION_JSON)
                .body(Map.of("email", "employee@example.test", "password", "wrong-password"))
                .exchange().expectStatus().isUnauthorized().expectCookie().doesNotExist(COOKIE);
    }

    @Test
    void browserCookieJarRestoresLoginOnReloadAndClearsOnLogout(@LocalServerPort int port) throws Exception {
        URI api = URI.create("http://127.0.0.1:" + port + "/api/");
        var jar = new CookieManager();
        try (var browser = HttpClient.newBuilder().cookieHandler(jar).build()) {
            var login = HttpRequest.newBuilder(api.resolve("auth/login"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "{\"email\":\"employee@example.test\",\"password\":\"" + PASSWORD + "\"}")).build();
            var me = HttpRequest.newBuilder(api.resolve("users/me")).GET().build();
            var logout = HttpRequest.newBuilder(api.resolve("auth/logout"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build();
            var discard = HttpResponse.BodyHandlers.discarding();
            assertEquals(200, browser.send(login, discard).statusCode());
            assertEquals(200, browser.send(me, discard).statusCode());
            assertEquals(200, browser.send(me, discard).statusCode());
            assertEquals(200, browser.send(logout, discard).statusCode());
            assertEquals(401, browser.send(me, discard).statusCode());
        }
    }

    @Test
    void unexpectedFailureDoesNotExposeInternals() {
        when(storage.load("fixtures/trace")).thenThrow(new IllegalStateException("internal storage detail"));
        login("dual").get().uri("/api/incidents/401/attachments/601/download").exchange()
                .expectStatus().isEqualTo(500).expectBody()
                .jsonPath("$.message").isEqualTo("An unexpected error occurred")
                .jsonPath("$.trace").doesNotExist();
    }

    @Test
    void loginCookieIdentifiesAUserWithNoTeamAndAllowsLegacyIncidentReads() {
        var legacy = login("legacy");
        legacy.get().uri("/api/users/me").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.email").isEqualTo("legacy@example.test");
        legacy.get().uri("/api/incidents/402").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.title").isEqualTo("Legacy report")
                .jsonPath("$.serviceId").isEmpty();
    }

    @Test
    void viewerCannotTransitionOrReadTheAuditLog() {
        var viewer = login("employee");
        transition(viewer, 401, "ACKNOWLEDGED").expectStatus().isForbidden();
        assertEquals("OPEN", sql.queryForObject("SELECT status FROM incidents WHERE id = 401", String.class));
        viewer.get().uri("/api/audit/incidents/401").exchange().expectStatus().isForbidden();
        login("operator").get().uri("/api/audit/incidents/401").exchange().expectStatus().isForbidden();
        login("dual").get().uri("/api/audit/incidents/401").exchange().expectStatus().isOk();
    }

    @Test
    void managerFollowsTheCurrentLifecycleAndInvalidTransitionsDoNotCommit() {
        var manager = login("dual");
        long id = createIncident(manager, "Lifecycle test");
        transition(manager, id, "RESOLVED").expectStatus().isEqualTo(409);
        manager.get().uri("/api/incidents/{id}", id).exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("OPEN");

        for (String status : new String[]{"ACKNOWLEDGED", "INVESTIGATING", "RESOLVED", "OPEN",
                "ACKNOWLEDGED", "INVESTIGATING", "RESOLVED", "CLOSED"}) {
            transition(manager, id, status).expectStatus().isOk()
                    .expectBody().jsonPath("$.status").isEqualTo(status);
        }
        transition(manager, id, "OPEN").expectStatus().isEqualTo(409);
        assertEquals(8, sql.queryForObject(
                "SELECT count(*) FROM activity_logs WHERE entity_id = ? AND action = 'STATUS_CHANGED'",
                Integer.class, id));
        manager.get().uri("/api/incidents/{id}/sla", id).exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.resolutionState").isEqualTo("MET");
    }

    @Test
    @Tag("legacy-gap")
    void missingRuleCurrentlyRollsBackIncidentCreation() {
        var admin = login("operator");
        var manager = login("dual");
        var rule = admin.get().uri("/api/sla-rules/LOW").exchange().expectStatus().isOk()
                .returnResult(SlaRuleResponse.class).getResponseBody();
        assertNotNull(rule);
        admin.delete().uri("/api/sla-rules/{id}", rule.id()).exchange().expectStatus().isNoContent();
        try {
            manager.post().uri("/api/incidents").contentType(APPLICATION_JSON)
                    .body(Map.of("title", "Missing policy", "description", "Rollback test",
                            "severity", "LOW", "serviceId", 301))
                    .exchange().expectStatus().isNotFound()
                    .expectBody().jsonPath("$.message").isEqualTo("Sla rule not found with severity: LOW");
            assertEquals(0, sql.queryForObject(
                    "SELECT count(*) FROM incidents WHERE title = 'Missing policy'", Integer.class));
            assertEquals(0, sql.queryForObject(
                    "SELECT count(*) FROM activity_logs WHERE new_value = 'Missing policy'", Integer.class));
        } finally {
            admin.put().uri("/api/sla-rules").contentType(APPLICATION_JSON)
                    .body(Map.of("severity", rule.severity(), "responseMinutes", rule.responseMinutes(),
                            "resolutionMinutes", rule.resolutionMinutes(), "warningPercent", rule.warningPercent()))
                    .exchange().expectStatus().isOk();
        }
    }

    @Test
    void unrelatedEmployeeCannotCreateOperationalIncidents() {
        login("employee").post().uri("/api/incidents").contentType(APPLICATION_JSON)
                .body(Map.of("title", "Viewer report", "description", "Test", "severity", "HIGH", "serviceId", 301))
                .exchange().expectStatus().isForbidden();
        assertEquals(0, sql.queryForObject("select count(*) from incidents where title='Viewer report'", Integer.class));
    }

    @Test
    void unrelatedEmployeeCannotComment() {
        login("employee").post().uri("/api/incidents/401/comments").contentType(APPLICATION_JSON)
                .body(Map.of("content", "Employee comment")).exchange().expectStatus().isForbidden();
        assertEquals(0, sql.queryForObject("select count(*) from comments where content='Employee comment'", Integer.class));
    }

    @Test
    void uploadRequiresPermissionBeforeStorage() {
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("file", new ByteArrayResource("test evidence".getBytes(UTF_8)) {
            @Override
            public String getFilename() {
                return "evidence.txt";
            }
        });
        login("employee").post().uri("/api/incidents/401/attachments")
                .contentType(MULTIPART_FORM_DATA).body(form).exchange().expectStatus().isForbidden();
        verifyNoInteractions(storage);
        when(storage.store(any(), eq(401L))).thenReturn("fixtures/upload");
        login("support").post().uri("/api/incidents/401/attachments")
                .contentType(MULTIPART_FORM_DATA).body(form).exchange().expectStatus().isCreated()
                .expectBody().jsonPath("$.fileName").isEqualTo("evidence.txt");
    }

    @Test
    void ordersManagerCannotChangeAPaymentsIncident() {
        var payments = login("dual");
        long id = createIncident(payments, "Payment issue");
        transition(login("orders"), id, "ACKNOWLEDGED").expectStatus().isForbidden();
    }

    @Test
    void unrelatedViewerCannotReadPrivateEvidence() {
        var viewer = login("employee");
        viewer.get().uri("/api/incidents/401/comments").exchange().expectStatus().isForbidden();
        viewer.get().uri("/api/incidents/401/attachments").exchange().expectStatus().isForbidden();
        viewer.get().uri("/api/incidents/401/attachments/601/download").exchange().expectStatus().isForbidden()
                .expectHeader().doesNotExist("Content-Disposition");
        verifyNoInteractions(storage);
    }

    @Test
    void supportingResponderCanReadEvidence() {
        var viewer = login("support");
        viewer.get().uri("/api/incidents/401/comments").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.content[0].content").isEqualTo("Private investigation note");
        byte[] trace = "private trace!".getBytes(UTF_8);
        when(storage.load("fixtures/trace")).thenReturn(new ByteArrayInputStream(trace));
        viewer.get().uri("/api/incidents/401/attachments/601/download").exchange().expectStatus().isOk()
                .expectBody(byte[].class).isEqualTo(trace);
    }

    private RestTestClient login(String username) {
        var result = client.post().uri("/api/auth/login").contentType(APPLICATION_JSON)
                .body(Map.of("email", username + "@example.test", "password", PASSWORD))
                .exchange().expectStatus().isOk().returnResult();
        var cookie = result.getResponseCookies().getFirst(COOKIE);
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly());
        assertEquals("/api", cookie.getPath());
        return client.mutate().defaultCookie(COOKIE, cookie.getValue()).build();
    }

    private long createIncident(RestTestClient actor, String title) {
        var response = actor.post().uri("/api/incidents").contentType(APPLICATION_JSON)
                .body(Map.of("title", title, "description", "Synthetic report", "severity", "HIGH", "serviceId", 301))
                .exchange().expectStatus().isCreated().returnResult(IncidentResponse.class).getResponseBody();
        assertNotNull(response);
        assertEquals("OPEN", response.status().name());
        return response.id();
    }

    private RestTestClient.ResponseSpec transition(RestTestClient actor, long id, String status) {
        return actor.patch().uri("/api/incidents/{id}/status", id)
                .contentType(APPLICATION_JSON).body(Map.of("status", status)).exchange();
    }
}
