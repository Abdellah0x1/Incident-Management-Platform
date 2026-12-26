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
}
