package com.incidentplatform;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.http.MediaType.APPLICATION_JSON;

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

    @Test
    void privateCountsAreAbsentForOutsidersAndZeroIsPreservedForResponders() {
        var outsider = login("orders");
        outsider.get().uri("/incidents/401").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.description").isEqualTo("Card payment is slow")
                .jsonPath("$.createdBy.email").doesNotHaveJsonPath()
                .jsonPath("$.investigation").doesNotHaveJsonPath()
                .jsonPath("$.commentCount").doesNotHaveJsonPath()
                .jsonPath("$.attachmentCount").doesNotHaveJsonPath();
        outsider.get().uri("/incidents?q=Card").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[0].id").isEqualTo(401)
                .jsonPath("$.content[0].createdBy.email").doesNotHaveJsonPath();
        outsider.get().uri("/incidents/403").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.investigation.commentCount").isEqualTo(0)
                .jsonPath("$.investigation.attachmentCount").isEqualTo(0);
        login("support").get().uri("/incidents/401").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.investigation.commentCount").isEqualTo(1)
                .jsonPath("$.investigation.attachmentCount").isEqualTo(1);
    }

    @Test
    void auditFiltersBeforePagingAndRedactsBothHistoricalValues() {
        sql.update("""
                insert into activity_logs(entity_type,entity_id,action,old_value,new_value,timestamp) values
                ('Incident',401,'CREATED',null,'First',now()),
                ('Incident',403,'CREATED',null,'Order only',now()),
                ('Incident',401,'COMMENT_ADDED','private-old','private-new',now()),
                ('User',102,'USER_REACTIVATED','INACTIVE','ACTIVE',now()),
                ('Incident',402,'CREATED',null,'No service',now()),
                ('Incident',999,'CREATED',null,'Missing',now())
                """);
        sql.update("insert into user_teams(user_id,team_id,team_role,changed_by) values(102,203,'RESPONDER',103)");
        var dual = login("dual");
        dual.get().uri("/audit?size=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(2).jsonPath("$.totalPages").isEqualTo(2)
                .jsonPath("$.content[0].action").isEqualTo("COMMENT_ADDED")
                .jsonPath("$.content[0].oldValue").isEmpty().jsonPath("$.content[0].newValue").isEmpty();
        dual.get().uri("/audit?size=1&page=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[0].newValue").isEqualTo("First").jsonPath("$.last").isEqualTo(true);
        dual.get().uri("/audit/incidents/403").exchange().expectStatus().isForbidden();
        var admin = login("operator");
        admin.get().uri("/audit").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].entityType").isEqualTo("User");
        sql.update("insert into user_teams(user_id,team_id,team_role,changed_by) values(103,203,'RESPONDER',103)");
        admin.get().uri("/audit").exchange().expectStatus().isOk().expectBody().jsonPath("$.totalElements").isEqualTo(3);
        sql.update("insert into user_teams(user_id,team_id,team_role,changed_by) values(104,203,'RESPONDER',103)");
        login("legacy").get().uri("/audit/incidents/401").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(2).jsonPath("$.content[0].newValue").isEmpty();
    }

    @Test
    void commentContentIsStoredOnlyInComments() {
        login("support").post().uri("/incidents/401/comments").contentType(APPLICATION_JSON)
                .body(Map.of("content", "private-comment-marker")).exchange().expectStatus().isCreated();
        assertEquals(1, number("select count(*) from comments where content='private-comment-marker'"));
        assertEquals(1, number("select count(*) from activity_logs where action='COMMENT_ADDED' and new_value is null"));
    }

    @Test
    void timelineContainsOnlyCreationAndValidStatusPairsBeforePaging() {
        var outsider = login("orders");
        sql.update("""
                insert into activity_logs(entity_type,entity_id,action,old_value,new_value,timestamp) values
                ('Incident',401,'CREATED',null,'private-creation-title',now()),
                ('Incident',401,'STATUS_CHANGED','OPEN','ACKNOWLEDGED',now()),
                ('Incident',401,'STATUS_CHANGED','ACKNOWLEDGED','INVESTIGATING',now()),
                ('Incident',401,'STATUS_CHANGED','OPEN','CLOSED private-marker',now()),
                ('Incident',401,'STATUS_CHANGED','OPEN','RESOLVED',now()),
                ('Incident',401,'FUTURE_ACTION',null,'private-action',now()),
                ('Other',401,'STATUS_CHANGED','OPEN','CLOSED',now()),
                ('Incident',403,'STATUS_CHANGED','OPEN','CLOSED',now())
                """);
        String path = "/incidents/401/timeline?size=2&sort=oldValue,asc";
        String before = outsider.get().uri(path).exchange().expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
        sql.update("""
                insert into activity_logs(entity_type,entity_id,action,new_value,timestamp)
                select 'Incident',401,'COMMENT_ADDED','private-marker',now() from generate_series(1,100)
                """);
        outsider.get().uri(path).exchange().expectStatus().isOk().expectBody(String.class).isEqualTo(before);
        outsider.get().uri(path).exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(3).jsonPath("$.totalPages").isEqualTo(2)
                .jsonPath("$.content[0].type").isEqualTo("STATUS_CHANGED")
                .jsonPath("$.content[0].fromStatus").isEqualTo("ACKNOWLEDGED")
                .jsonPath("$.content[0].toStatus").isEqualTo("INVESTIGATING")
                .jsonPath("$.content[0].id").doesNotHaveJsonPath()
                .jsonPath("$.content[0].actorId").doesNotHaveJsonPath()
                .jsonPath("$.content[0].newValue").doesNotHaveJsonPath()
                .jsonPath("$.content[1].toStatus").isEqualTo("ACKNOWLEDGED");
        outsider.get().uri(path + "&page=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.last").isEqualTo(true).jsonPath("$.content.length()").isEqualTo(1)
                .jsonPath("$.content[0].type").isEqualTo("CREATED")
                .jsonPath("$.content[0].fromStatus").doesNotHaveJsonPath();
        outsider.get().uri("/incidents/402/timeline").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].type").isEqualTo("CREATED");
        outsider.get().uri("/incidents/999/timeline").exchange().expectStatus().isNotFound();
    }

    @Test
    void notificationsUseCurrentRecipientScopeIncludingCountsAndReadOperations() {
        sql.update("""
                insert into notifications(id,user_id,incident_id,type,title,message,is_read,created_at) values
                (801,105,401,'COMMENT_ADDED','private-title','private-body',false,now()),
                (802,105,401,'STATUS_CHANGED','private-title','private-body',false,now()),
                (803,105,403,'INCIDENT_ASSIGNED','private-title','private-body',false,now()),
                (804,102,401,'COMMENT_ADDED','private-title','private-body',false,now()),
                (805,105,null,'SYSTEM_ALERT','private-title','private-body',false,now()),
                (806,105,401,'INCIDENT_CREATED','private-title','private-body',false,now())
                """);
        var support = login("support");
        support.get().uri("/notifications?size=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(3).jsonPath("$.content[0].id").isEqualTo(806);
        support.patch().uri("/notifications/804/read").exchange().expectStatus().isNotFound();
        support.patch().uri("/notifications/806/read").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.title").isEqualTo("New incident assigned");
        support.get().uri("/notifications/unread-count").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.unreadCount").isEqualTo(2);
        login("operator").delete().uri("/teams/203/members/105").exchange().expectStatus().isOk();
        for (var path : List.of("/notifications", "/notifications?unreadOnly=true")) {
            support.get().uri(path).exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.totalElements").isEqualTo(1).jsonPath("$.content[0].id").isEqualTo(802)
                    .jsonPath("$.content[0].title").isEqualTo("Incident status updated")
                    .jsonPath("$.content[0].message").isEqualTo("Incident status updated · Incident #401");
        }
        support.get().uri("/notifications/unread-count").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.unreadCount").isEqualTo(1);
        support.patch().uri("/notifications/801/read").exchange().expectStatus().isNotFound();
        support.patch().uri("/notifications/read-all").exchange().expectStatus().isOk();
        assertEquals(2, number("select count(*) from notifications where is_read"));
        assertEquals(0, number("select count(*) from notifications where is_read and id not in (802,806)"));
        support.get().uri("/notifications/unread-count").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.unreadCount").isEqualTo(0);
    }

    @Test
    void commentDeliveryChecksTheRecipientAndDeduplicatesParticipants() {
        sql.update("update incidents set assigned_to=102 where id=401");
        var support = login("support");
        support.post().uri("/incidents/401/comments").contentType(APPLICATION_JSON)
                .body(Map.of("content", "private-note")).exchange().expectStatus().isCreated();
        assertEquals(1, number("select count(*) from notifications where user_id=102 and type='COMMENT_ADDED'"));
        assertEquals(0, number("select count(*) from notifications where message like '%private-note%'"));
        login("operator").delete().uri("/teams/201/members/102").exchange().expectStatus().isOk();
        support.post().uri("/incidents/401/comments").contentType(APPLICATION_JSON)
                .body(Map.of("content", "second note")).exchange().expectStatus().isCreated();
        assertEquals(1, number("select count(*) from notifications where user_id=102"));
        login("dual").get().uri("/notifications").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(0);
    }

    @Test
    void privateMarkersNeverCrossPublicResponsesOrSearch() {
        sql.update("update comments set content='marker-comment' where id=501");
        sql.update("update attachments set file_name='marker-file', file_url='marker-storage' where id=601");
        sql.update("""
                insert into activity_logs(entity_type,entity_id,action,new_value,timestamp)
                values ('Incident',401,'COMMENT_ADDED','marker-audit',now())
                """);
        sql.update("""
                insert into notifications(user_id,incident_id,type,title,message,is_read,created_at)
                values (106,401,'COMMENT_ADDED','marker-title','marker-message',false,now())
                """);
        var outsider = login("orders");
        for (var path : List.of("/incidents", "/incidents/401", "/incidents/401/timeline", "/audit",
                "/notifications", "/notifications?unreadOnly=true", "/notifications/unread-count")) {
            var body = outsider.get().uri(path).exchange().expectStatus().isOk()
                    .expectBody(String.class).returnResult().getResponseBody();
            assertNotNull(body);
            assertFalse(body.contains("marker-"), path);
            assertFalse(body.contains("COMMENT_ADDED"), path);
            assertFalse(body.contains("@example.test"), path);
        }
        outsider.get().uri("/incidents?q=marker").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(0);
        for (String sort : List.of("comments.content", "attachments.fileName", "createdBy.email")) {
            outsider.get().uri("/incidents?sort=" + sort + ",asc").exchange().expectStatus().isBadRequest();
        }
        var lead = login("dual");
        lead.get().uri("/incidents/401/comments").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[0].content").isEqualTo("marker-comment")
                .jsonPath("$.content[0].author.email").doesNotHaveJsonPath();
        lead.get().uri("/incidents/401/attachments").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[0].fileName").isEqualTo("marker-file")
                .jsonPath("$.content[0].fileUrl").doesNotHaveJsonPath()
                .jsonPath("$.content[0].uploadedBy.email").doesNotHaveJsonPath();
        lead.put().uri("/incidents/401").contentType(APPLICATION_JSON).body(Map.of("title", "Slow payment"))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.investigation.commentCount").isEqualTo(1)
                .jsonPath("$.createdBy.email").doesNotHaveJsonPath();
    }

    @Test
    void sameSessionsFollowMembershipDowngradeAndServiceTransfer() {
        var support = login("support");
        var lead = login("dual");
        var admin = login("operator");
        var orders = login("orders");
        sql.update("""
                insert into activity_logs(entity_type,entity_id,action,timestamp)
                values ('Incident',401,'CREATED',now())
                """);
        for (var eligible : List.of(lead, support)) {
            eligible.get().uri("/audit/incidents/401").exchange().expectStatus().isOk();
            eligible.get().uri("/audit").exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.totalElements").isEqualTo(1);
        }
        admin.put().uri("/teams/203/members/105").contentType(APPLICATION_JSON)
                .body(Map.of("teamRole", "OBSERVER")).exchange().expectStatus().isOk();
        support.get().uri("/audit/incidents/401").exchange().expectStatus().isForbidden();
        orders.get().uri("/incidents/401/comments").exchange().expectStatus().isForbidden();
        admin.put().uri("/services/301/ownership").contentType(APPLICATION_JSON)
                .body(Map.of("ownerTeamId", 202, "supportingTeamIds", List.of())).exchange().expectStatus().isOk();
        for (var previous : List.of(lead, support)) {
            previous.get().uri("/audit").exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.totalElements").isEqualTo(0);
            previous.get().uri("/incidents/401").exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.investigation").doesNotHaveJsonPath();
            previous.get().uri("/incidents/401/comments").exchange().expectStatus().isForbidden();
            previous.get().uri("/incidents/401/timeline").exchange().expectStatus().isOk();
        }
        orders.get().uri("/incidents/401/comments").exchange().expectStatus().isOk();
        orders.get().uri("/audit").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(1);
        sql.update("update services set owner_team_id=null where id=301");
        orders.get().uri("/audit").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.totalElements").isEqualTo(0);
        orders.get().uri("/incidents/401/attachments").exchange().expectStatus().isForbidden();
    }
}
