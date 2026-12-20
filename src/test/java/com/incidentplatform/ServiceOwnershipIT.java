package com.incidentplatform;

import com.incidentplatform.service.ServiceTeamLookup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

class ServiceOwnershipIT extends PostgresHttpTest {
    @Autowired ServiceTeamLookup lookup;

    @Test
    void legacyServicesHaveNoOperationalTeamsAndAppearInTheAdminReport() {
        var admin = login("operator");
        var manager = login("dual");
        manager.get().uri("/services/301").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.ownerTeamId").doesNotExist().jsonPath("$.supportingTeamIds").isEmpty()
                .jsonPath("$.status").isEqualTo("DEGRADED");
        manager.get().uri("/services/unmapped").exchange().expectStatus().isForbidden();
        admin.get().uri("/services/unmapped?size=1&page=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(2).jsonPath("$.content[0].id").isEqualTo(301);
        assertTrue(lookup.operationalTeamIds(999L).isEmpty());
        assertTrue(lookup.operationalTeamIds(301L).isEmpty());
        // An incomplete legacy import must never grant access via a supporter alone.
        sql.update("insert into service_support_teams values (301,202)");
        assertTrue(lookup.operationalTeamIds(301L).isEmpty());
    }

    @Test
    void ownerAndSupportersShareOperationalScopeAndStayDistinctOnReads() {
        sql.update("update services set owner_team_id=201 where id=301");
        sql.update("insert into service_support_teams values (301,203),(301,202)");
        assertEquals(Set.of(201L, 202L, 203L), lookup.operationalTeamIds(301L));
        assertTrue(lookup.operationalTeamIds(302L).isEmpty());
        var employee = login("employee");
        employee.get().uri("/services/301").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.ownerTeamId").isEqualTo(201)
                .jsonPath("$.supportingTeamIds[0]").isEqualTo(202)
                .jsonPath("$.supportingTeamIds[1]").isEqualTo(203);
        employee.get().uri("/services").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[1].ownerTeamId").isEqualTo(201)
                .jsonPath("$.content[1].supportingTeamIds.length()").isEqualTo(2);
    }

    @Test
    void deletionProtectsBothKindsOfTeamReferenceEvenWithNoMembers() {
        sql.update("insert into teams(id,name,created_at) values (204,'Owner',now()),(205,'Support',now())");
        sql.update("update services set owner_team_id=204 where id=301");
        sql.update("insert into service_support_teams values (301,205)");
        var admin = login("operator");
        for (int team : Set.of(204, 205)) {
            admin.delete().uri("/teams/{id}", team).exchange().expectStatus().isEqualTo(409)
                    .expectBody().jsonPath("$.code").isEqualTo("TEAM_REFERENCED_BY_SERVICE");
        }
    }

    @Test
    void serviceListBatchesSupportersAcrossThePage() {
        sql.update("""
                insert into services(id,title,description,status,created_at,owner_team_id)
                select n, 'Extra ' || n, 'Test', 'DOWN', now(), 201 from generate_series(501,525) n
                """);
        sql.update("insert into service_support_teams select n,202 from generate_series(501,525) n");
        var employee = login("employee");
        var stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.clear();
        employee.get().uri("/services?size=2").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[0].supportingTeamIds[0]").isEqualTo(202);
        long small = stats.getPrepareStatementCount();
        assertTrue(small > 0);
        stats.clear();
        employee.get().uri("/services?size=20").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[19].supportingTeamIds[0]").isEqualTo(202);
        assertEquals(small, stats.getPrepareStatementCount());
    }

    @Test
    void creationRequiresAdminAndOwnerAndDefaultsToOperationalWithNoSupporters() {
        var admin = login("operator");
        var body = Map.of("title", "Billing", "description", "Payments", "ownerTeamId", 201);
        login("dual").post().uri("/services").contentType(APPLICATION_JSON)
                .body(body).exchange().expectStatus().isForbidden();
        admin.post().uri("/services").contentType(APPLICATION_JSON)
                .body(Map.of("title", "Billing", "description", "Payments")).exchange().expectStatus().isBadRequest();
        admin.post().uri("/services").contentType(APPLICATION_JSON).body(body).exchange().expectStatus().isCreated()
                .expectBody().jsonPath("$.ownerTeamId").isEqualTo(201)
                .jsonPath("$.supportingTeamIds").isEmpty().jsonPath("$.status").isEqualTo("OPERATIONAL");
        admin.post().uri("/services").contentType(APPLICATION_JSON).body(body).exchange().expectStatus().isBadRequest();
        assertEquals(1, number("select count(*) from services where title='Billing' and owner_team_id=201"));
        assertEquals(1, events());
    }

    @Test
    void platformAdminCanAssignSwapAndRemoveSupportersWithoutChangingHealthOrIncidentLinks() {
        sql.update("update users set platform_role='ADMIN' where id=104");
        var admin = login("legacy");
        map(admin, 301, 201, List.of(203, 202)).expectStatus().isOk().expectBody()
                .jsonPath("$.ownerTeamId").isEqualTo(201).jsonPath("$.status").isEqualTo("DEGRADED")
                .jsonPath("$.supportingTeamIds[0]").isEqualTo(202);
        assertEquals(Set.of(201L, 202L, 203L), lookup.operationalTeamIds(301L));
        map(admin, 301, 201, List.of(202, 203)).expectStatus().isOk();
        assertEquals(1, events());
        admin.get().uri("/services/unmapped").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].id").isEqualTo(302);

        map(admin, 301, 203, List.of(201)).expectStatus().isOk();
        assertEquals(Set.of(201L, 203L), lookup.operationalTeamIds(301L));
        map(admin, 301, 203, List.of()).expectStatus().isOk();
        assertEquals(Set.of(203L), lookup.operationalTeamIds(301L));
        assertEquals(301, number("select service_id from incidents where id=401"));
        admin.get().uri("/services/301").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.ownerTeamId").isEqualTo(203).jsonPath("$.supportingTeamIds").isEmpty()
                .jsonPath("$.status").isEqualTo("DEGRADED");
        assertEquals(3, events());
        assertEquals(1, number("""
                select count(*) from activity_logs where entity_type='ServiceOwnership' and entity_id=301
                and action='SERVICE_OWNERSHIP_CHANGED' and actor_id=104 and timestamp is not null
                and old_value::jsonb->>'ownerTeamId'='201' and new_value::jsonb->>'ownerTeamId'='203'
                and new_value::jsonb->'supportingTeamIds'='[201]'::jsonb
                """));
        login("dual").get().uri("/audit").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(0);
        admin.get().uri("/audit").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(3);
    }

    @Test
    void ordinaryEditsCannotSmuggleTeamLinksOrOverwriteAMapping() {
        var admin = login("operator");
        var manager = login("dual");
        map(admin, 301, 201, List.of(202)).expectStatus().isOk();
        map(manager, 301, 203, List.of()).expectStatus().isForbidden();
        manager.put().uri("/services/301").contentType(APPLICATION_JSON)
                .body(Map.of("title", "Changed", "ownerTeamId", 203)).exchange().expectStatus().isBadRequest();
        manager.patch().uri("/services/301/status").contentType(APPLICATION_JSON)
                .body(Map.of("status", "DOWN", "supportingTeamIds", List.of())).exchange().expectStatus().isBadRequest();
        manager.put().uri("/services/301").contentType(APPLICATION_JSON)
                .body(Map.of("description", "New description")).exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.title").isEqualTo("Payment API").jsonPath("$.status").isEqualTo("DEGRADED");
        manager.patch().uri("/services/301/status").contentType(APPLICATION_JSON)
                .body(Map.of("status", "DOWN")).exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.status").isEqualTo("DOWN");
        assertEquals(Set.of(201L, 202L), lookup.operationalTeamIds(301L));
        assertEquals(1, events());
    }

    @Test
    void invalidMappingsNeverPartiallyReplaceExistingLinks() {
        var admin = login("operator");
        map(admin, 301, 201, List.of(202)).expectStatus().isOk();
        map(admin, 301, 999, List.of()).expectStatus().isBadRequest();
        map(admin, 301, 203, List.of(999)).expectStatus().isBadRequest();
        map(admin, 301, 203, List.of(202, 202)).expectStatus().isBadRequest();
        map(admin, 301, 203, List.of(203)).expectStatus().isBadRequest();
        map(admin, 999, 203, List.of()).expectStatus().isNotFound();
        admin.put().uri("/services/301/ownership").contentType(APPLICATION_JSON)
                .body(Map.of("ownerTeamId", 203)).exchange().expectStatus().isBadRequest();
        admin.put().uri("/services/301/ownership").contentType(APPLICATION_JSON)
                .body(Map.of("ownerTeamId", 203, "supportingTeamIds", List.of(), "actorId", 101))
                .exchange().expectStatus().isBadRequest();
        assertEquals(Set.of(201L, 202L), lookup.operationalTeamIds(301L));
        assertEquals(1, events());
    }

    @Test
    void auditFailureRollsBackServiceCreationAndOwnership() {
        var admin = login("operator");
        sql.execute("alter table activity_logs add constraint reject_owner check (entity_type <> 'ServiceOwnership')");
        try {
            admin.post().uri("/services").contentType(APPLICATION_JSON).body(Map.of(
                    "title", "Billing", "description", "Test", "ownerTeamId", 201, "supportingTeamIds", List.of(202)))
                    .exchange().expectStatus().is5xxServerError();
            assertEquals(2, number("select count(*) from services"));
            assertEquals(0, number("select count(*) from service_support_teams"));
        } finally {
            sql.execute("alter table activity_logs drop constraint reject_owner");
        }
    }

    @Test
    void concurrentMappingProtectsAnEmptySupportingTeamFromDeletion() throws Exception {
        sql.update("insert into teams(id,name,created_at) values(204,'Empty',now())");
        var admin = login("operator");
        assertEquals(List.of(200, 409), queueOnTeam(204,
                () -> status(map(admin, 301, 201, List.of(204))),
                () -> status(admin.delete().uri("/teams/204").exchange())));
        assertEquals(Set.of(201L, 204L), lookup.operationalTeamIds(301L));
    }

    @Test
    void deletedOwnerCannotBeAssignedByAQueuedRequest() throws Exception {
        sql.update("insert into teams(id,name,created_at) values(204,'Empty',now())");
        var admin = login("operator");
        assertEquals(List.of(204, 400), queueOnTeam(204,
                () -> status(admin.delete().uri("/teams/204").exchange()),
                () -> status(map(admin, 301, 204, List.of(202)))));
        assertTrue(lookup.operationalTeamIds(301L).isEmpty());
        assertEquals(0, events());
    }

    @Test
    void creationPersistsBothKindsOfLinkAndAnExplicitStatus() {
        var admin = login("operator");
        admin.post().uri("/services").contentType(APPLICATION_JSON).body(Map.of(
                "title", "Billing", "description", "Charges", "status", "DOWN",
                "ownerTeamId", 203, "supportingTeamIds", List.of(202, 201)))
                .exchange().expectStatus().isCreated().expectBody()
                .jsonPath("$.status").isEqualTo("DOWN").jsonPath("$.ownerTeamId").isEqualTo(203)
                .jsonPath("$.supportingTeamIds[0]").isEqualTo(201);
        var serviceId = sql.queryForObject("select id from services where title='Billing'", Long.class);
        assertEquals(Set.of(201L, 202L, 203L), lookup.operationalTeamIds(serviceId));
        assertEquals(1, events());
    }

    private RestTestClient.ResponseSpec map(RestTestClient admin, int service, int owner, List<Integer> supporters) {
        return admin.put().uri("/services/{id}/ownership", service).contentType(APPLICATION_JSON)
                .body(Map.of("ownerTeamId", owner, "supportingTeamIds", supporters)).exchange();
    }

    private int events() {
        return number("select count(*) from activity_logs where entity_type='ServiceOwnership'");
    }
}
