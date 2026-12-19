package com.incidentplatform;

import com.incidentplatform.incident.storage.FileStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

@Testcontainers
@SpringBootTest(properties = {"spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.stat=OFF", "logging.level.org.hibernate.orm.stat=OFF"},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext
@Sql(statements = "TRUNCATE users, teams, services, sla_rules RESTART IDENTITY CASCADE")
@Sql({"/fixtures/current.sql", "/fixtures/sla-rules.sql"})
class TeamMembershipIT {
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

    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Test
    void oneSessionHasDifferentRolesAndLosesOnlyTheRevokedGrant() {
        var lead = login("dual");
        lead.get().uri("/users/me").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.id").isEqualTo(102).jsonPath("$.platformRole").isEqualTo("USER")
                .jsonPath("$.memberships[0].teamId").isEqualTo(201)
                .jsonPath("$.memberships[0].teamRole").isEqualTo("TEAM_LEAD")
                .jsonPath("$.memberships[1].teamRole").isEqualTo("OBSERVER");
        login("legacy").get().uri("/users/me").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.memberships").isEmpty();
        set(lead, 201, 101, "RESPONDER").expectStatus().isCreated().expectBody()
                .jsonPath("$.changedBy").isEqualTo(102).jsonPath("$.changedAt").exists();
        set(lead, 202, 101, "RESPONDER").expectStatus().isForbidden();
        lead.get().uri("/teams/202/members").exchange().expectStatus().isForbidden();
        lead.get().uri("/teams/201/members?q=EMP&size=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].teamRole").isEqualTo("RESPONDER");
        login("operator").delete().uri("/teams/201/members/102").exchange().expectStatus().isOk();
        lead.get().uri("/users/me").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.memberships.length()").isEqualTo(1);
        set(lead, 201, 101, "OBSERVER").expectStatus().isForbidden();
        lead.delete().uri("/teams/201/members/101").exchange().expectStatus().isForbidden();
        assertEquals(2, events());
    }

    @Test
    void leadsCannotManagePeersOrThemselvesAndLegacyRolesConferNoTeamAuthority() {
        var admin = login("operator");
        var lead = login("dual");
        set(admin, 201, 106, "TEAM_LEAD").expectStatus().isCreated();
        set(admin, 201, 103, "TEAM_LEAD").expectStatus().isForbidden();
        set(lead, 201, 102, "OBSERVER").expectStatus().isForbidden();
        set(lead, 201, 106, "OBSERVER").expectStatus().isForbidden();
        set(lead, 201, 101, "TEAM_LEAD").expectStatus().isForbidden();
        lead.delete().uri("/teams/201/members/106").exchange().expectStatus().isForbidden();
        lead.post().uri("/teams/202/members/104").exchange().expectStatus().isForbidden();
        lead.delete().uri("/teams/201").exchange().expectStatus().isForbidden();
        admin.delete().uri("/teams/201").exchange().expectStatus().isEqualTo(409);
        set(login("support"), 203, 101, "OBSERVER").expectStatus().isForbidden();
        set(login("employee"), 202, 101, "TEAM_LEAD").expectStatus().isForbidden();
        set(lead, 202, 999, "OBSERVER").expectStatus().isForbidden();
        set(admin, 201, 999, "OBSERVER").expectStatus().isNotFound();
        assertEquals(1, events());
        set(admin, 201, 106, "RESPONDER").expectStatus().isOk();
    }

    @Test
    void malformedGrantsCannotSetActorScopeOrAuthority() {
        var admin = login("operator");
        for (var field : List.of("platformRole", "actorId", "teamId", "userId")) {
            admin.put().uri("/teams/201/members/101").contentType(APPLICATION_JSON)
                    .body(Map.of("teamRole", "OBSERVER", field, "ADMIN")).exchange().expectStatus().isBadRequest();
        }
        set(admin, 201, 101, "ADMIN").expectStatus().isBadRequest();
        admin.post().uri("/teams/201/members/101").contentType(APPLICATION_JSON)
                .body(Map.of("teamRole", "TEAM_LEAD")).exchange().expectStatus().isBadRequest();
        assertEquals(0, events());
    }

    @Test
    void legacyAddAndRetriesPreserveRolesAndHistory() {
        var lead = login("dual");
        sql.update("""
                insert into activity_logs(actor_id, entity_type, entity_id, action, timestamp)
                values (102, 'Incident', 401, 'CREATED', now())
                """);
        String path = "/teams/201/members/101";
        lead.post().uri(path).exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.members[1].teamRole").isEqualTo("OBSERVER");
        set(lead, 201, 101, "RESPONDER").expectStatus().isOk();
        String stamp = sql.queryForObject("select changed_at::text from user_teams where team_id=201 and user_id=101", String.class);
        lead.post().uri(path).exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.members[1].teamRole").isEqualTo("RESPONDER");
        set(login("operator"), 201, 101, "RESPONDER").expectStatus().isOk().expectBody()
                .jsonPath("$.changedBy").isEqualTo(102);
        assertEquals(stamp, sql.queryForObject("select changed_at::text from user_teams where team_id=201 and user_id=101", String.class));
        lead.delete().uri(path).exchange().expectStatus().isOk().expectBody().jsonPath("$.members.length()").isEqualTo(1);
        lead.delete().uri(path).exchange().expectStatus().isNotFound();
        assertEquals(3, events());
        assertEquals(1, number("""
                select count(*) from activity_logs where entity_type='TeamMembership' and actor_id=102
                and entity_id=201 and timestamp is not null and action='MEMBER_ROLE_CHANGED'
                and old_value::jsonb->>'userId'='101' and old_value::jsonb->>'teamRole'='OBSERVER'
                and new_value::jsonb->>'teamRole'='RESPONDER'
                """));
        lead.get().uri("/audit").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].action").isEqualTo("CREATED");
        login("operator").get().uri("/audit").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(4).jsonPath("$.content[0].action").isEqualTo("MEMBER_REMOVED");
    }

    @Test
    void inactiveUsersCanBeRemovedButCannotReceiveGrants() {
        var admin = login("operator");
        var lead = login("dual");
        admin.post().uri("/users/102/deactivate").exchange().expectStatus().isOk();
        set(lead, 201, 101, "RESPONDER").expectStatus().isUnauthorized();
        set(admin, 201, 102, "OBSERVER").expectStatus().isEqualTo(409);
        admin.delete().uri("/teams/201/members/102").exchange().expectStatus().isOk();
        set(admin, 201, 102, "OBSERVER").expectStatus().isEqualTo(409);
    }

    @Test
    void auditFailureRollsBackTheMembership() {
        var lead = login("dual");
        sql.execute("alter table activity_logs add constraint reject_member check (entity_type <> 'TeamMembership')");
        try {
            set(lead, 201, 101, "OBSERVER").expectStatus().is5xxServerError();
            assertEquals(0, number("select count(*) from user_teams where team_id=201 and user_id=101"));
        } finally {
            sql.execute("alter table activity_logs drop constraint reject_member");
        }
    }

    @Test
    void rosterAndDirectoryPaginationAreStableAndTeamCountsUseBoundedQueries() {
        var admin = login("operator");
        sql.execute("""
                insert into users (id, username, email, password, role, created_at)
                select n, 'person' || n, 'p' || n || '@example.test', '!', 'VIEWER', now()
                from generate_series(1000,1120) n
                """);
        admin.get().uri("/users?q=PERSON1120").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].id").isEqualTo(1120);
        admin.get().uri("/teams/202/members?page=1&size=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(3).jsonPath("$.content[0].username").isEqualTo("employee");
        sql.execute("insert into teams(id,name,created_at) select n, 'Empty' || n, now() from generate_series(501,520) n");
        var stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.clear();
        admin.get().uri("/teams?size=2").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[0].memberCount").isEqualTo(0).jsonPath("$.totalElements").isEqualTo(23);
        long small = stats.getPrepareStatementCount();
        assertTrue(small > 0);
        stats.clear();
        admin.get().uri("/teams?size=22").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[21].memberCount").isEqualTo(3);
        assertEquals(small, stats.getPrepareStatementCount());
    }

    @Test
    void concurrentAddsHaveOneWinnerAndOneAuditEvent() throws Exception {
        var lead = login("dual");
        var admin = login("operator");
        assertEquals(List.of(201, 200), queueOnTeam(201,
                () -> status(set(lead, 201, 101, "RESPONDER")),
                () -> status(set(admin, 201, 101, "RESPONDER"))));
        assertEquals(1, events());
        assertEquals(1, number("select count(*) from user_teams where user_id=101 and team_id=201 and changed_by=102"));
    }

    @Test
    void queuedGrantRechecksAuthorityAfterRevocation() throws Exception {
        var admin = login("operator");
        var lead = login("dual");
        assertEquals(List.of(200, 403), queueOnTeam(201,
                () -> status(admin.delete().uri("/teams/201/members/102").exchange()),
                () -> status(set(lead, 201, 101, "RESPONDER"))));
        assertEquals(1, events());
        assertEquals(0, number("select count(*) from user_teams where team_id=201"));
    }

    @Test
    void concurrentDeleteCannotCascadePastAnAdd() throws Exception {
        var admin = login("operator");
        sql.execute("insert into teams(id,name,created_at) values(204,'Empty',now())");
        assertEquals(List.of(201, 409), queueOnTeam(204,
                () -> status(set(admin, 204, 101, "OBSERVER")),
                () -> status(admin.delete().uri("/teams/204").exchange())));
        assertEquals(1, number("select count(*) from user_teams where team_id=204"));
    }

    @Test
    void onlyPlatformAdminsCanReviewOrExportAndPagingUsesTheSameOrder() {
        var lead = login("dual");
        String path = "/admin/membership-review";
        lead.get().uri(path).exchange().expectStatus().isForbidden();
        lead.get().uri(path + "/export").exchange().expectStatus().isForbidden();

        sql.update("update users set role='INCIDENT_MANAGER' where id=104");
        sql.update("update user_teams set changed_by=null where user_id=101");
        var admin = login("operator");
        admin.post().uri("/users/102/deactivate").exchange().expectStatus().isOk();
        admin.get().uri(path + "?size=2&page=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(6)
                .jsonPath("$.content[0].reason").isEqualTo("MANAGER_WITHOUT_TEAM")
                .jsonPath("$.content[0].userId").isEqualTo(104)
                .jsonPath("$.content[1].reason").isEqualTo("MIGRATED_OBSERVER")
                .jsonPath("$.content[1].teamId").isEqualTo(202);
        admin.get().uri(path + "/export").exchange().expectStatus().isOk().expectBody(String.class)
                .isEqualTo("""
                        userId,accountState,legacyRole,platformRole,teamId,teamRole,reason
                        102,INACTIVE,INCIDENT_MANAGER,USER,201,TEAM_LEAD,INACTIVE_MEMBERSHIP
                        102,INACTIVE,INCIDENT_MANAGER,USER,202,OBSERVER,INACTIVE_MEMBERSHIP
                        104,ACTIVE,INCIDENT_MANAGER,USER,,,MANAGER_WITHOUT_TEAM
                        101,ACTIVE,VIEWER,USER,202,OBSERVER,MIGRATED_OBSERVER
                        ,,,,201,,NO_ACTIVE_LEAD
                        ,,,,203,,NO_ACTIVE_LEAD
                        """.replace("\n", "\r\n"));
        assertEquals(0, events());
    }

    private RestTestClient.ResponseSpec set(RestTestClient actor, int team, int user, String role) {
        return actor.put().uri("/teams/{team}/members/{user}", team, user)
                .contentType(APPLICATION_JSON).body(Map.of("teamRole", role)).exchange();
    }

    private int events() {
        return number("select count(*) from activity_logs where entity_type='TeamMembership'");
    }

    // Hold the target row until PostgreSQL confirms both HTTP requests are waiting, in order.
    private List<Integer> queueOnTeam(int teamId, Callable<Integer> first, Callable<Integer> second) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2);
             var connection = sql.getDataSource().getConnection();
             var lock = connection.createStatement()) {
            connection.setAutoCommit(false);
            lock.execute("select id from teams where id=" + teamId + " for update");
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
