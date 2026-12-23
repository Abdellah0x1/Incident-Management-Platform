package com.incidentplatform;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;

class IncidentReadIT extends PostgresHttpTest {
    @BeforeEach
    void mapServices() {
        sql.update("update services set owner_team_id=201 where id=301");
        sql.update("update services set owner_team_id=202 where id=302");
        sql.update("insert into service_support_teams values(301,203)");
        sql.update("""
                insert into incidents(id,title,description,status,severity,created_by,created_at,service_id)
                values(403,'Order issue','Public order impact','OPEN','HIGH',106,now(),302)
                """);
    }

    @Test
    void checksParentBeforeChildAndDoesNotReadStorageOnDenial() {
        var orders = login("orders");
        orders.get().uri("/incidents/403/attachments/601/download").exchange().expectStatus().isNotFound();
        for (var client : List.of(orders, login("operator"))) {
            for (var path : List.of("comments", "attachments", "attachments/601/download", "attachments/999/download")) {
                client.get().uri("/incidents/401/" + path).exchange().expectStatus().isForbidden();
            }
        }
        var support = login("support");
        support.get().uri("/incidents/401/attachments").exchange().expectStatus().isOk()
                .expectHeader().valueMatches("Cache-Control", ".*no-store.*");
        login("operator").delete().uri("/teams/203/members/105").exchange().expectStatus().isOk();
        support.get().uri("/incidents/401/attachments/601/download").exchange().expectStatus().isForbidden();
        support.get().uri("/incidents/401/comments").exchange().expectStatus().isForbidden();
        verifyNoInteractions(storage);
    }
}
