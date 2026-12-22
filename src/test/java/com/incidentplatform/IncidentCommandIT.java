package com.incidentplatform;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

class IncidentCommandIT extends PostgresHttpTest {
    @BeforeEach
    void mapServices() {
        sql.update("update services set owner_team_id=201 where id=301");
        sql.update("update services set owner_team_id=202 where id=302");
        sql.update("insert into service_support_teams values(301,203)");
    }

    private RestTestClient.ResponseSpec create(RestTestClient client, int target) {
        return client.post().uri("/incidents").contentType(APPLICATION_JSON)
                .body(Map.of("serviceId", 301, "title", "Timeout", "description", "Slow", "severity", "HIGH",
                        "assignedToId", target)).exchange();
    }

    private RestTestClient.ResponseSpec assign(RestTestClient client, int target) {
        return client.patch().uri("/incidents/401/assign").contentType(APPLICATION_JSON)
                .body(Map.of("assignedToId", target)).exchange();
    }

    @Test
    void initialAndLaterAssignmentRequireAnEligibleTarget() {
        var support = login("support");
        sql.update("insert into user_teams(user_id,team_id,team_role,changed_by) values(101,201,'OBSERVER',103)");
        for (int target : new int[]{101, 103, 106}) {
            create(support, target).expectStatus().isEqualTo(409).expectBody()
                    .jsonPath("$.code").isEqualTo("INELIGIBLE_ASSIGNEE");
            assign(support, target).expectStatus().isEqualTo(409).expectBody()
                    .jsonPath("$.code").isEqualTo("INELIGIBLE_ASSIGNEE");
        }
        assign(support, 999).expectStatus().isNotFound();
        assertEquals(2, number("select count(*) from incidents where assigned_to is null"));
        assertEquals(0, number("select count(*) from activity_logs"));
        assertEquals(0, number("select count(*) from notifications"));
        assertEquals(0, number("select count(*) from sla_statuses"));
        create(support, 102).expectStatus().isCreated();
        assign(login("dual"), 105).expectStatus().isOk();
        assertEquals(1, number("select count(*) from incidents where assigned_to=102"));
        assertEquals(1, number("select count(*) from incidents where id=401 and assigned_to=105"));
    }

    @Test
    void scopeIsCheckedBeforeTargetDetailsAndServiceIsRequired() {
        var admin = login("operator");
        create(admin, 999).expectStatus().isForbidden();
        assign(admin, 999).expectStatus().isForbidden();
        var dual = login("dual");
        dual.post().uri("/incidents").contentType(APPLICATION_JSON)
                .body(Map.of("title", "Test", "description", "Slow", "severity", "HIGH"))
                .exchange().expectStatus().isBadRequest();
        sql.update("update services set owner_team_id=null where id=301");
        create(dual, 105).expectStatus().isForbidden();
        assign(login("support"), 102).expectStatus().isForbidden();
    }
}
