package com.incidentplatform;

import com.incidentplatform.service.ServiceTeamLookup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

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
}
