package com.incidentplatform;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

class TeamMembershipIT extends PostgresHttpTest {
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
        sql.update("update services set owner_team_id=201 where id=301");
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
                .jsonPath("$.totalElements").isEqualTo(3).jsonPath("$.content[0].action").isEqualTo("MEMBER_REMOVED");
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
}
