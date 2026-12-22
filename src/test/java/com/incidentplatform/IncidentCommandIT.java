package com.incidentplatform;

import com.incidentplatform.incident.dto.response.IncidentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.List;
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

    @Test
    void choicesEnforceActorScopeAndRevalidateStaleCandidates() {
        var dual = login("dual");
        var admin = login("operator");
        sql.update("insert into user_teams(user_id,team_id,team_role,changed_by) values(102,203,'RESPONDER',103)");
        for (var path : new String[]{"/incidents/401/assignees", "/incidents/creation-services/301/assignees"}) {
            admin.get().uri(path).exchange().expectStatus().isForbidden();
            dual.get().uri(path + "?size=1").exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.totalElements").isEqualTo(2).jsonPath("$.content[0].username").isEqualTo("dual")
                    .jsonPath("$.content[0].email").doesNotExist();
            dual.get().uri(path + "?q=SUPP").exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].id").isEqualTo(105);
        }
        dual.get().uri("/incidents/402/assignees?serviceId=301").exchange().expectStatus().isForbidden();
        dual.get().uri("/incidents/creation-services/302/assignees").exchange().expectStatus().isForbidden();
        sql.update("update users set account_state='INACTIVE' where id=105");
        dual.get().uri("/incidents/401/assignees?q=supp").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(0);
        assign(dual, 105).expectStatus().isEqualTo(409).expectBody().jsonPath("$.code").isEqualTo("INACTIVE_ASSIGNEE");
    }

    @Test
    void eligibleCandidatesArePagedAfterFiltering() {
        sql.update("""
                insert into users(id,username,email,password,role,platform_role,created_at)
                select n, 'candidate'||n, n||'@example.test','!', 'VIEWER','USER',now() from generate_series(500,600) n
                """);
        sql.update("""
                insert into user_teams(user_id,team_id,team_role,changed_by)
                select n,201,'RESPONDER',103 from generate_series(500,600) n
                """);
        login("dual").get().uri("/incidents/401/assignees?q=CANDIDATE&page=5&size=20").exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.totalElements").isEqualTo(101)
                .jsonPath("$.content[0].id").isEqualTo(600);
    }

    @Test
    void teamSearchIsPublicAndComposesWithExistingFilters() {
        var outsider = login("orders");
        outsider.get().uri("/incidents").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(2);
        for (int team : new int[]{201,203}) {
            outsider.get().uri("/incidents?teamId=" + team + "&serviceId=301&q=Checkout&size=1")
                    .exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].id").isEqualTo(401);
        }
        outsider.get().uri("/incidents?teamId=0").exchange().expectStatus().isBadRequest();
        outsider.get().uri("/incidents?teamId=invalid").exchange().expectStatus().isBadRequest();
        for (var query : new String[]{"teamId=999", "teamId=203&serviceId=302", "teamId=203&status=CLOSED"}) {
            outsider.get().uri("/incidents?" + query).exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.totalElements").isEqualTo(0);
        }
        sql.update("update services set owner_team_id=null where id=301");
        outsider.get().uri("/incidents?teamId=203").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(0);
    }

    @Test
    void onlyOneConcurrentAcknowledgementCommits() throws Exception {
        var dual = login("dual");
        var support = login("support");
        long id = createWithSla(dual);
        var results = queueOnRow("select id from incidents where id=? for update", id,
                () -> status(transition(support, id, "ACKNOWLEDGED")),
                () -> status(transition(dual, id, "ACKNOWLEDGED")));
        assertEquals(List.of(200, 409), results);
        assertEquals(1, number("select count(*) from activity_logs where action='STATUS_CHANGED' and entity_id=" + id));
        assertEquals(1, number("select count(*) from incidents where status='ACKNOWLEDGED' and acknowledged_at is not null"));
    }

    @Test
    void membershipRevocationWinsAgainstWaitingWriteWithSameCookie() throws Exception {
        var support = login("support");
        var admin = login("operator");
        var results = queueOnRow("select id from users where id=? for update", 105,
                () -> status(admin.delete().uri("/teams/203/members/105").exchange()),
                () -> status(support.post().uri("/incidents/401/comments").contentType(APPLICATION_JSON)
                        .body(Map.of("content", "Stale permission")).exchange()));
        assertEquals(List.of(200, 403), results);
        assertEquals(0, number("select count(*) from comments where content='Stale permission'"));
        support.get().uri("/incidents/401/assignees").exchange().expectStatus().isForbidden();
        assign(login("dual"), 105).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("INELIGIBLE_ASSIGNEE");
    }

    @Test
    void ownershipReplacementWinsAgainstWaitingEditWithSameCookie() throws Exception {
        var admin = login("operator");
        var dual = login("dual");
        var results = queueOnRow("select id from services where id=? for update", 301,
                () -> status(admin.put().uri("/services/301/ownership").contentType(APPLICATION_JSON)
                        .body(Map.of("ownerTeamId", 202, "supportingTeamIds", List.of())).exchange()),
                () -> status(dual.put().uri("/incidents/401").contentType(APPLICATION_JSON)
                        .body(Map.of("title", "Stale edit")).exchange()));
        assertEquals(List.of(200, 403), results);
        assertEquals(1, number("select count(*) from incidents where id=401 and title='Checkout timeout'"));
        assertEquals(0, number("select count(*) from activity_logs where entity_type='Incident'"));
        transition(dual, 401, "ACKNOWLEDGED").expectStatus().isForbidden();
    }

    @Test
    void scopedViewerCanOperateButCannotChangeGlobalSlaRules() {
        sql.update("insert into user_teams(user_id,team_id,team_role,changed_by) values(104,203,'RESPONDER',103)");
        var scoped = login("legacy");
        long id = createWithSla(scoped);
        assign(scoped, 104).expectStatus().isOk();
        transition(scoped, id, "ACKNOWLEDGED").expectStatus().isOk();
        transition(scoped, id, "CLOSED").expectStatus().isForbidden();
        scoped.delete().uri("/sla-rules/1").exchange().expectStatus().isForbidden();
        login("dual").delete().uri("/sla-rules/1").exchange().expectStatus().isForbidden();
    }
}
