package com.incidentplatform;

import com.incidentplatform.incident.dto.response.IncidentResponse;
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

    private long createWithSla(RestTestClient actor) {
        var created = create(actor, 105).expectStatus().isCreated().returnResult(IncidentResponse.class).getResponseBody();
        assertNotNull(created);
        return created.id();
    }

    private RestTestClient.ResponseSpec transition(RestTestClient client, long id, String status) {
        return client.patch().uri("/incidents/{id}/status", id).contentType(APPLICATION_JSON)
                .body(Map.of("status", status)).exchange();
    }

    @Test
    void editsKeepThePrimaryServiceAndRejectMixedTransfersAtomically() {
        var dual = login("dual");
        sql.update("update user_teams set team_role='TEAM_LEAD' where user_id=102 and team_id=202");
        dual.put().uri("/incidents/401").contentType(APPLICATION_JSON)
                .body(Map.of("title", "Test", "serviceId", 302)).exchange().expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("PRIMARY_SERVICE_IMMUTABLE");
        for (var body : new String[]{"{\"serviceId\":null}", "{\"serviceId\":0}", "{\"status\":\"CLOSED\"}",
                "{\"assignedToId\":102}", "{\"teamId\":202}", "{\"role\":\"TEAM_LEAD\"}"}) {
            dual.put().uri("/incidents/401").contentType(APPLICATION_JSON).body(body)
                    .exchange().expectStatus().isBadRequest();
        }
        assertEquals(1, number("select count(*) from incidents where id=401 and title='Checkout timeout' and service_id=301"));
        assertEquals(0, number("select count(*) from activity_logs"));
        dual.put().uri("/incidents/401").contentType(APPLICATION_JSON).body(Map.of("title", "Revised"))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.serviceId").isEqualTo(301);
        dual.put().uri("/incidents/401").contentType(APPLICATION_JSON)
                .body(Map.of("serviceId", 301, "severity", "CRITICAL")).exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.severity").isEqualTo("CRITICAL");
    }

    @Test
    void onlyScopedLeadsCanCloseEvenWithLegacyViewerAuthority() {
        var support = login("support");
        transition(support, 401, "CLOSED").expectStatus().isForbidden();
        transition(support, 401, "RESOLVED").expectStatus().isEqualTo(409);
        transition(support, 401, "UNKNOWN").expectStatus().isBadRequest();
        var admin = login("operator");
        transition(admin, 401, "CLOSED").expectStatus().isForbidden();
        admin.put().uri("/incidents/401").contentType(APPLICATION_JSON).body(Map.of("title", "Spoof"))
                .exchange().expectStatus().isForbidden();
        admin.delete().uri("/incidents/401").exchange().expectStatus().isForbidden();
        var lead = login("dual");
        lead.delete().uri("/incidents/401").exchange().expectStatus().isForbidden();
        lead.put().uri("/incidents/402").contentType(APPLICATION_JSON).body(Map.of("serviceId", 301))
                .exchange().expectStatus().isForbidden();
        assertEquals(0, number("select count(*) from activity_logs"));
        sql.update("insert into user_teams(user_id,team_id,team_role,changed_by) values(104,203,'TEAM_LEAD',103)");
        long id = createWithSla(lead);
        var viewer = login("legacy");
        transition(viewer, id, "CLOSED").expectStatus().isOk().expectBody().jsonPath("$.status").isEqualTo("CLOSED");
        transition(viewer, id, "CLOSED").expectStatus().isEqualTo(409);
    }

    @Test
    void noDeleteBypassForAuthorUploaderLeadOrAdmin() {
        for (String name : new String[]{"dual", "operator", "support"}) {
            var client = login(name);
            client.delete().uri("/incidents/401/comments/501").exchange().expectStatus().isForbidden();
            client.delete().uri("/incidents/401/attachments/601").exchange().expectStatus().isForbidden();
        }
        org.mockito.Mockito.verifyNoInteractions(storage);
        assertEquals(1, number("select count(*) from attachments where id=601"));
        assertEquals(1, number("select count(*) from comments where id=501"));
        assertEquals(0, number("select count(*) from activity_logs"));
        login("support").post().uri("/incidents/401/comments").contentType(APPLICATION_JSON)
                .body(Map.of("content", "Investigating")).exchange().expectStatus().isCreated();
    }
}
