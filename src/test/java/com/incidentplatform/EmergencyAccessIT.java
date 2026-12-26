package com.incidentplatform;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.http.MediaType.APPLICATION_JSON;

class EmergencyAccessIT extends PostgresHttpTest {
    @BeforeEach
    void payments() {
        sql.update("update services set owner_team_id=201 where id=301");
        sql.update("insert into service_support_teams values(301,203)");
    }

    private void ordinaryAccessDenied(RestTestClient admin) {
        admin.patch().uri("/incidents/401/status").contentType(APPLICATION_JSON)
                .body(Map.of("status", "CLOSED")).exchange().expectStatus().isForbidden();
        admin.get().uri("/incidents/401/comments").exchange().expectStatus().isForbidden();
        admin.get().uri("/incidents/401/attachments/601/download").exchange().expectStatus().isForbidden();
        admin.get().uri("/audit/incidents/401").exchange().expectStatus().isForbidden();
        admin.get().uri("/incidents/401").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.investigation").doesNotExist()
                .jsonPath("$.allowedActions.length()").isEqualTo(4);
        admin.get().uri("/incidents/401/timeline").exchange().expectStatus().isOk();
        assertEquals(0, number("select count(*) from user_teams where user_id=103"));
    }

    @Test
    void platformAdministrationNeverGrantsRoutineIncidentAccess() {
        ordinaryAccessDenied(login("operator"));
        verifyNoInteractions(storage);
        assertEquals(0, number("select count(*) from activity_logs"));

        sql.update("update users set platform_role='ADMIN' where id=105");
        var support = login("support");
        support.get().uri("/incidents/401/comments").exchange().expectStatus().isOk();
        support.patch().uri("/incidents/401/status").contentType(APPLICATION_JSON)
                .body(Map.of("status", "CLOSED")).exchange().expectStatus().isForbidden();
    }

    private static final String REASON = "Lead unavailable on bridge BR-48";
    private static final String ISSUE = "/admin/emergency-grants";

    private RestTestClient explicit(RestTestClient client) {
        return client.mutate().defaultHeader("X-Emergency-Action", "confirm").build();
    }

    private RestTestClient.ResponseSpec issue(RestTestClient actor, String action, Map<String, Object> params) {
        var body = new java.util.HashMap<String, Object>();
        body.put("targetType", "INCIDENT");
        body.put("targetId", 401);
        body.put("action", action);
        body.put("reason", REASON);
        body.putAll(params);
        return explicit(actor).post().uri(ISSUE).contentType(APPLICATION_JSON).body(body).exchange();
    }

    @Test
    void issuanceRequiresExplicitAdminAndExactIntent() {
        var admin = login("operator");
        var body = Map.of("targetType", "INCIDENT", "targetId", 401, "action", "CLOSE", "reason", REASON);
        admin.post().uri(ISSUE).contentType(APPLICATION_JSON).body(body).exchange().expectStatus().isForbidden();
        explicit(admin).post().uri(ISSUE).header("Origin", "https://example.invalid")
                .contentType(APPLICATION_JSON).body(body).exchange().expectStatus().isForbidden();
        issue(login("dual"), "CLOSE", Map.of()).expectStatus().isForbidden();
        issue(admin, "CLOSE", Map.of("reason", "   ")).expectStatus().isBadRequest();
        issue(admin, "CLOSE", Map.of("actorId", 102)).expectStatus().isBadRequest();
        issue(admin, "CLOSE", Map.of("targetType", "SERVICE")).expectStatus().isBadRequest();
        issue(admin, "DELETE", Map.of()).expectStatus().isBadRequest();
        issue(admin, "ASSIGN", Map.of()).expectStatus().isBadRequest();
        issue(admin, "READ_COMMENTS", Map.of("page", 0, "size", 51)).expectStatus().isBadRequest();
        issue(admin, "CLOSE", Map.of("targetId", 402)).expectStatus().isForbidden();
        explicit(admin).post().uri(ISSUE).header("Origin", "http://localhost:5173")
                .contentType(APPLICATION_JSON).body(body).exchange().expectStatus().isCreated()
                .expectBody().jsonPath("$.grantId").exists().jsonPath("$.scope.action").isEqualTo("CLOSE")
                .jsonPath("$.reason").doesNotExist();
        ordinaryAccessDenied(admin);
    }

    @Test
    void journalFailureRollsBackIssuance() {
        var admin = login("operator");
        int before = number("select count(*) from emergency_grants");
        sql.execute("alter table emergency_audit_events add constraint outage check(event <> 'ISSUED') not valid");
        try {
            issue(admin, "CLOSE", Map.of()).expectStatus().isEqualTo(503);
            assertEquals(before, number("select count(*) from emergency_grants"));
        } finally {
            sql.execute("alter table emergency_audit_events drop constraint outage");
        }
    }
}
