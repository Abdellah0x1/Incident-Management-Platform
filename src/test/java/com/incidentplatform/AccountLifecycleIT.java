package com.incidentplatform;

import com.incidentplatform.incident.storage.FileStorageService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext
@Sql(statements = "TRUNCATE users, teams, services, sla_rules RESTART IDENTITY CASCADE")
@Sql({"/fixtures/current.sql", "/fixtures/sla-rules.sql", "/fixtures/incident-ownership.sql"})
class AccountLifecycleIT {
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String COOKIE = "jwtCookie";

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.4-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.url", postgres::getJdbcUrl);
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
    }

    @MockitoBean FileStorageService storage;
    @Autowired JdbcTemplate sql;
    private RestTestClient client;

    @BeforeEach
    void setup(@LocalServerPort int port, @Autowired PasswordEncoder encoder) {
        sql.update("update users set password = ?", encoder.encode(PASSWORD));
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port + "/api").build();
    }

    @Test
    void revokesEveryDeviceAcrossReactivationAndRepeatedCommands() {
        var admin = login("operator");
        var firstLogin = signIn("dual").expectStatus().isOk();
        var secondLogin = signIn("dual").expectStatus().isOk();
        assertFalse(sessionCookie(firstLogin).equals(sessionCookie(secondLogin)));
        var first = authenticated(firstLogin);
        var second = authenticated(secondLogin);
        for (var device : List.of(first, second)) {
            device.get().uri("/users/me").exchange().expectStatus().isOk()
                    .expectBody().jsonPath("$.sessionGeneration").doesNotExist();
        }
        for (boolean changed : List.of(true, false)) {
            deactivate(admin, 102).expectStatus().isOk().expectBody()
                    .jsonPath("$.changed").isEqualTo(changed).jsonPath("$.user.accountState").isEqualTo("INACTIVE");
        }
        for (var device : List.of(first, second)) {
            device.get().uri("/users/me").exchange().expectStatus().isUnauthorized();
        }
        signIn("dual").expectStatus().isUnauthorized().expectCookie().doesNotExist(COOKIE)
                .expectBody(String.class).isEqualTo("Invalid Email Or Password");
        for (boolean changed : List.of(true, false)) {
            admin.post().uri("/users/102/reactivate").exchange().expectStatus().isOk()
                    .expectCookie().doesNotExist(COOKIE).expectBody().jsonPath("$.changed").isEqualTo(changed);
        }
        for (var device : List.of(first, second)) {
            device.get().uri("/users/me").exchange().expectStatus().isUnauthorized();
        }
        assertEquals(1, number("select session_generation from users where id = 102"));
        assertEquals(2, number("select count(*) from activity_logs where entity_type='User' and entity_id=102 and actor_id=103"));
        var fresh = login("dual");
        fresh.get().uri("/users/me").exchange().expectStatus().isOk();
        deactivate(admin, 102).expectStatus().isOk();
        fresh.get().uri("/users/me").exchange().expectStatus().isUnauthorized();
        assertEquals(2, number("select session_generation from users where id = 102"));
    }

    @Test
    void signupIssuesANewSessionAndLegacyOrInvalidSignedClaimsFail(@Value("${jwt.secret}") String secret) {
        var signup = client.post().uri("/auth/signup").contentType(APPLICATION_JSON)
                .body(Map.of("username", "new-user", "email", "new@example.test", "password", PASSWORD))
                .exchange().expectStatus().isCreated();
        authenticated(signup).get().uri("/users/me").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.accountState").isEqualTo("ACTIVE");
        var key = Keys.hmacShaKeyFor(Base64.getUrlDecoder().decode(secret));
        Date future = Date.from(Instant.now().plusSeconds(120));
        for (var builder : List.of(
                Jwts.builder().subject("dual@example.test").expiration(future),
                Jwts.builder().subject("102").expiration(future),
                Jwts.builder().subject("malformed").claim("gen", 0).expiration(future),
                Jwts.builder().subject("102").claim("gen", 0).expiration(new Date(0)),
                Jwts.builder().subject("102").claim("gen", 0),
                Jwts.builder().subject("102").claim("gen", "bad").expiration(future),
                Jwts.builder().subject("999").claim("gen", 0).expiration(future))) {
            client.get().uri("/users/me").cookie(COOKIE, builder.signWith(key).compact())
                    .exchange().expectStatus().isUnauthorized();
        }
    }

    @Test
    void privilegedCommandsRetireDeletionAndProtectTheLastAdmin() {
        deactivate(client, 102).expectStatus().isUnauthorized();
        for (var denied : List.of(login("employee"), login("orders"))) {
            deactivate(denied, 102).expectStatus().isForbidden();
            denied.post().uri("/users/102/reactivate").exchange().expectStatus().isForbidden();
            denied.delete().uri("/users/102").exchange().expectStatus().isForbidden();
            denied.get().uri("/users/102/outstanding-assignments").exchange().expectStatus().isForbidden();
            denied.get().uri("/users?state=ALL").exchange().expectStatus().isForbidden();
        }
        var admin = login("operator");
        admin.delete().uri("/users/102").exchange().expectStatus().isEqualTo(410)
                .expectBody().jsonPath("$.code").isEqualTo("USER_DELETE_RETIRED");
        deactivate(admin, 999).expectStatus().isNotFound();
        deactivate(admin, 103).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("LAST_ACTIVE_ADMIN");
        demote(admin, 103).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("LAST_ACTIVE_ADMIN");
        sql.update("update users set platform_role='ADMIN' where id=106");
        deactivate(admin, 103).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("SELF_DEACTIVATION");
        assertEquals(6, number("select count(*) from users where account_state='ACTIVE'"));
        assertEquals(0, number("select count(*) from activity_logs"));
    }

    @Test
    void platformGrantChangesAdminAccessWithoutGrantingIncidentAuthority() {
        var admin = login("operator");
        var viewer = login("employee");
        viewer.get().uri("/users?state=ALL").exchange().expectStatus().isForbidden();
        admin.patch().uri("/users/101/role").contentType(APPLICATION_JSON)
                .body(Map.of("role", "INCIDENT_MANAGER")).exchange().expectStatus().isEqualTo(410);
        admin.patch().uri("/users/101/platform-role").contentType(APPLICATION_JSON)
                .body(Map.of("platformRole", "ADMIN", "role", "ADMIN")).exchange().expectStatus().isBadRequest();
        admin.patch().uri("/users/101/platform-role").contentType(APPLICATION_JSON)
                .body(Map.of("platformRole", "ADMIN")).exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.role").isEqualTo("VIEWER").jsonPath("$.platformRole").isEqualTo("ADMIN");
        viewer.get().uri("/users?state=ALL").exchange().expectStatus().isOk();
        viewer.get().uri("/audit/incidents/401").exchange().expectStatus().isForbidden();
        assign(viewer, 105).expectStatus().isForbidden();
        demote(admin, 101).expectStatus().isOk();
        viewer.get().uri("/users?state=ALL").exchange().expectStatus().isForbidden();
        viewer.get().uri("/users/me").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.platformRole").isEqualTo("USER");
        assertEquals(2, number("select count(*) from activity_logs where action='PLATFORM_ROLE_CHANGED' and actor_id=103"));
    }

    @Test
    void staleLegacyAdminCannotAdministerOrKeepPrivilegedAccess() {
        sql.update("update users set role='ADMIN' where id=101");
        var viewer = login("employee");
        deactivate(viewer, 102).expectStatus().isForbidden();
        assign(viewer, 105).expectStatus().isForbidden();
        demote(login("operator"), 103).expectStatus().isEqualTo(409);
        sql.update("update users set platform_role='ADMIN' where id=106");
        demote(login("orders"), 103).expectStatus().isOk().expectBody()
                .jsonPath("$.role").isEqualTo("VIEWER");
        assertEquals(1, number("select count(*) from users where id=103 and role='VIEWER'"));
    }

    @Test
    void historySurvivesWhileOnlyAdminsSeeAccountEvents() {
        sql.update("""
                insert into activity_logs(actor_id, entity_type, entity_id, action, timestamp)
                values (102, 'Incident', 401, 'CREATED', now())
                """);
        var admin = login("operator");
        var manager = login("orders");
        deactivate(admin, 102).expectStatus().isOk();
        demote(admin, 102).expectStatus().isEqualTo(409);
        manager.get().uri("/users").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(5);
        admin.get().uri("/users?state=ALL").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(6);
        admin.get().uri("/users?state=INACTIVE").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.content[0].id").isEqualTo(102);
        manager.get().uri("/incidents/401").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.createdBy.username").isEqualTo("dual");
        manager.get().uri("/incidents/401/comments").exchange().expectStatus().isForbidden();
        var support = login("support");
        support.get().uri("/incidents/401/comments").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.content[0].author.username").isEqualTo("dual");
        support.get().uri("/incidents/401/attachments").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.content[0].uploadedBy.username").isEqualTo("dual");
        manager.get().uri("/audit").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(0);
        support.get().uri("/audit?size=1").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(1)
                .jsonPath("$.content[0].actorUsername").isEqualTo("dual");
        admin.get().uri("/audit").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(1)
                .jsonPath("$.content[0].action").isEqualTo("USER_DEACTIVATED")
                .jsonPath("$.content[0].actorId").isEqualTo(103)
                .jsonPath("$.content[0].oldValue").isEqualTo("ACTIVE")
                .jsonPath("$.content[0].newValue").isEqualTo("INACTIVE");
        assertEquals(2, number("select count(*) from user_teams where user_id=102"));
    }

    @Test
    void failedAuditRollsBackDeactivation() {
        var admin = login("operator");
        sql.execute("alter table activity_logs add constraint test_audit_failure check (entity_type <> 'User')");
        try {
            deactivate(admin, 102).expectStatus().isEqualTo(500);
            assertEquals(1, number("select count(*) from users where id=102 and account_state='ACTIVE' and session_generation=0"));
        } finally {
            sql.execute("alter table activity_logs drop constraint test_audit_failure");
        }
    }

    @Test
    void rejectsInactiveAssignmentsWithoutCreatingPartialWork() {
        var manager = login("support");
        deactivate(login("operator"), 102).expectStatus().isOk();
        manager.post().uri("/incidents").contentType(APPLICATION_JSON)
                .body(Map.of("title", "Blocked assignment", "description", "Should roll back",
                        "severity", "HIGH", "serviceId", 301, "assignedToId", 102))
                .exchange().expectStatus().isEqualTo(409).expectBody().jsonPath("$.code").isEqualTo("INACTIVE_ASSIGNEE");
        assign(manager, 102).expectStatus().isEqualTo(409).expectBody()
                .jsonPath("$.code").isEqualTo("INACTIVE_ASSIGNEE");
        assertEquals(2, number("select count(*) from incidents where assigned_to is null"));
        assertEquals(0, number("select count(*) from sla_statuses"));
        assertEquals(0, number("select count(*) from notifications"));
        assertEquals(0, number("select count(*) from activity_logs where entity_type='Incident'"));
        assign(manager, 105).expectStatus().isOk();
        manager.patch().uri("/incidents/401/assign").contentType(APPLICATION_JSON)
                .body(Map.of()).exchange().expectStatus().isBadRequest();
        assertEquals(1, number("select count(*) from incidents where id=401 and assigned_to=105"));
        manager.patch().uri("/incidents/401/assign").contentType(APPLICATION_JSON)
                .body("{\"assignedToId\":null}").exchange().expectStatus().isOk().expectBody().jsonPath("$.assignedTo").isEmpty();
    }

    @Test
    void outstandingWorkIsPagedAndTracksReopeningAndReassignment() {
        var admin = login("operator");
        sql.update("update incidents set assigned_to=102");
        sql.update("""
                insert into incidents(title, severity, status, created_at, assigned_to, created_by)
                select 'Work', 'HIGH', state, now(), 102, 103
                from unnest(array['ACKNOWLEDGED','INVESTIGATING','RESOLVED','CLOSED']) as state
                """);
        deactivate(admin, 102).expectStatus().isOk().expectBody().jsonPath("$.outstandingCount").isEqualTo(4);
        String list = "/users/102/outstanding-assignments";
        admin.get().uri(list + "?size=2&page=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalPages").isEqualTo(2).jsonPath("$.content[0].id").isEqualTo(401)
                .jsonPath("$.content[1].id").isEqualTo(402).jsonPath("$.content[1].serviceId").isEmpty()
                .jsonPath("$.content[0].description").doesNotExist().jsonPath("$.content[0].comments").doesNotExist();
        sql.update("update incidents set status='OPEN' where status='RESOLVED'");
        admin.get().uri(list).exchange().expectStatus().isOk().expectBody().jsonPath("$.totalElements").isEqualTo(5);
        assign(login("support"), 105).expectStatus().isOk();
        admin.get().uri(list).exchange().expectStatus().isOk().expectBody().jsonPath("$.totalElements").isEqualTo(4);
        assertEquals(1, number("select count(*) from incidents where status='CLOSED' and assigned_to=102"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentAdminChangesKeepOneAdministrator(boolean demotion) throws Exception {
        sql.update("update users set platform_role='ADMIN' where id=106");
        var first = login("operator");
        var second = login("orders");
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return status(deactivate(first, 106));
            });
            var b = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return status(demotion ? demote(second, 103) : deactivate(second, 103));
            });
            List<Integer> codes = List.of(a.get(25, TimeUnit.SECONDS), b.get(25, TimeUnit.SECONDS));
            assertEquals(1, codes.stream().filter(code -> code == 200).count(), codes::toString);
            assertTrue(codes.stream().allMatch(code -> List.of(200, 401, 403, 409).contains(code)), codes::toString);
        }
        assertEquals(1, number("select count(*) from users where platform_role='ADMIN' and account_state='ACTIVE'"));
        assertEquals(1, number("select count(*) from activity_logs where entity_type='User'"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void assignmentAndDeactivationSerializeOnTheTargetRow(boolean assignFirst) throws Exception {
        var admin = login("operator");
        var manager = login("support");
        Callable<Integer> disable = () -> {
            deactivate(admin, 102).expectStatus().isOk().expectBody()
                    .jsonPath("$.outstandingCount").isEqualTo(assignFirst ? 1 : 0);
            return 200;
        };
        Callable<Integer> assign = () -> status(assign(manager, 102));
        var statuses = assignFirst ? queueOnDual(assign, disable) : queueOnDual(disable, assign);
        assertEquals(List.of(200, assignFirst ? 200 : 409), statuses);
        assertEquals(assignFirst ? 1 : 0, number("select count(*) from incidents where assigned_to=102"));
    }

    @Test
    void concurrentProfileEditCannotRestoreAccess() throws Exception {
        var admin = login("operator");
        var user = login("dual");
        var statuses = queueOnDual(() -> status(deactivate(admin, 102)),
                () -> status(user.put().uri("/users/me").contentType(APPLICATION_JSON)
                        .body(Map.of("username", "renamed")).exchange()));
        assertEquals(List.of(200, 200), statuses);
        assertEquals(1, number("select count(*) from users where id=102 and account_state='INACTIVE' and session_generation=1"));
        user.get().uri("/users/me").exchange().expectStatus().isUnauthorized();
    }

    // Hold the target row until PostgreSQL confirms both HTTP requests are waiting, in order.
    private List<Integer> queueOnDual(Callable<Integer> first, Callable<Integer> second) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2);
             var connection = sql.getDataSource().getConnection();
             var lock = connection.createStatement()) {
            connection.setAutoCommit(false);
            lock.execute("select id from users where id=102 for update");
            var a = pool.submit(first);
            waitForBlockedTransactions(1);
            var b = pool.submit(second);
            waitForBlockedTransactions(2);
            connection.commit();
            return List.of(a.get(25, TimeUnit.SECONDS), b.get(25, TimeUnit.SECONDS));
        }
    }

    private void waitForBlockedTransactions(int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (number("select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock'") < count) {
            if (System.nanoTime() > deadline) {
                fail("Expected " + count + " requests waiting on the target row");
            }
            Thread.sleep(25);
        }
    }

    private int number(String query) {
        return sql.queryForObject(query, Integer.class);
    }

    private int status(RestTestClient.ResponseSpec response) {
        return response.returnResult().getStatus().value();
    }

    private RestTestClient.ResponseSpec assign(RestTestClient actor, int assignee) {
        return actor.patch().uri("/incidents/401/assign").contentType(APPLICATION_JSON)
                .body(Map.of("assignedToId", assignee)).exchange();
    }

    private RestTestClient.ResponseSpec deactivate(RestTestClient admin, int target) {
        return admin.post().uri("/users/{id}/deactivate", target).exchange();
    }

    private RestTestClient.ResponseSpec demote(RestTestClient admin, int target) {
        return admin.patch().uri("/users/{id}/platform-role", target).contentType(APPLICATION_JSON)
                .body(Map.of("platformRole", "USER")).exchange();
    }

    private RestTestClient.ResponseSpec signIn(String username) {
        return client.post().uri("/auth/login").contentType(APPLICATION_JSON)
                .body(Map.of("email", username + "@example.test", "password", PASSWORD)).exchange();
    }

    private RestTestClient login(String username) {
        return authenticated(signIn(username).expectStatus().isOk());
    }

    private String sessionCookie(RestTestClient.ResponseSpec response) {
        var cookie = response.returnResult().getResponseCookies().getFirst(COOKIE);
        assertNotNull(cookie);
        return cookie.getValue();
    }

    private RestTestClient authenticated(RestTestClient.ResponseSpec response) {
        return client.mutate().defaultCookie(COOKIE, sessionCookie(response)).build();
    }
}
