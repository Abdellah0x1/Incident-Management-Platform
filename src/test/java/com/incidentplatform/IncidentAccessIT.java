package com.incidentplatform;

import com.incidentplatform.incident.access.IncidentAction;
import com.incidentplatform.incident.dto.response.IncidentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.Set;

import static com.incidentplatform.incident.access.IncidentAction.*;
import static org.junit.jupiter.api.Assertions.*;

class IncidentAccessIT extends PostgresHttpTest {
    private static final Set<IncidentAction> PUBLIC = Set.of(
            READ_SUMMARY, READ_DESCRIPTION, READ_SERVICES, READ_PUBLIC_TIMELINE);

    @BeforeEach
    void linkTeams() {
        sql.update("update services set owner_team_id=201 where id=301");
        sql.update("update services set owner_team_id=202 where id=302");
        sql.update("insert into service_support_teams values (301,203)");
        sql.update("""
                insert into incidents(id, title, description, severity, status, created_at, created_by, service_id)
                values (403, 'Order failure', 'Order timeout', 'HIGH', 'OPEN', now(), 102, 302)
                """);
    }

    @Test
    void capabilitiesFollowTheStoredPrimaryServiceEvenWhenTheCallerSuppliesOtherIds() {
        var dual = login("dual");
        assertTrue(detail(dual, "401").allowedActions().contains(CLOSE));
        var orders = detail(dual, "403?serviceId=301&ownerTeamId=201&teamRole=TEAM_LEAD");
        assertEquals(302L, orders.serviceId());
        assertEquals("Order timeout", orders.description());
        assertEquals(PUBLIC, orders.allowedActions());
        assertEquals(PUBLIC, detail(login("operator"), "401").allowedActions());
        assertEquals(PUBLIC, detail(login("employee"), "401").allowedActions());
        assertEquals(PUBLIC, detail(login("legacy"), "401").allowedActions());
    }

    @Test
    void supporterCanInvestigateButCannotCloseAndStatusChangesRefreshCapabilities() {
        var support = login("support");
        var open = detail(support, "401").allowedActions();
        assertTrue(open.containsAll(Set.of(READ_COMMENTS, COMMENT, ACKNOWLEDGE)));
        assertFalse(open.contains(CLOSE));
        assertFalse(open.contains(INVESTIGATE));
        sql.update("update incidents set status='ACKNOWLEDGED' where id=401");
        var acknowledged = detail(support, "401").allowedActions();
        assertTrue(acknowledged.contains(INVESTIGATE));
        assertFalse(acknowledged.contains(ACKNOWLEDGE));
    }

    @Test
    void revocationAndUnmappingTakeEffectOnTheSameCookie() {
        var dual = login("dual");
        var support = login("support");
        assertTrue(detail(dual, "401").allowedActions().contains(CLOSE));
        login("operator").delete().uri("/teams/201/members/102").exchange().expectStatus().isOk();
        assertEquals(PUBLIC, detail(dual, "401").allowedActions());
        assertEquals(PUBLIC, detail(support, "402").allowedActions());
        assertTrue(detail(support, "401").allowedActions().contains(EDIT));
        sql.update("update services set owner_team_id=null where id=301");
        assertEquals(PUBLIC, detail(support, "401").allowedActions());
    }

    private IncidentResponse detail(RestTestClient client, String path) {
        return client.get().uri("/incidents/" + path).exchange().expectStatus().isOk()
                .expectBody(IncidentResponse.class).returnResult().getResponseBody();
    }
}
