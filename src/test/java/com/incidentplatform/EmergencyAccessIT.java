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

    private String grant(RestTestClient actor, String action, Map<String, Object> params) {
        var response = issue(actor, action, params).expectStatus().isCreated().returnResult(Map.class);
        return response.getResponseBody().get("grantId").toString();
    }

    private RestTestClient.ResponseSpec use(RestTestClient actor, String path, String id, Map<String, Object> fields) {
        var body = new java.util.HashMap<>(fields);
        body.put("grantId", id);
        return explicit(actor).post().uri("/admin/emergency/" + path).contentType(APPLICATION_JSON)
                .body(body).exchange();
    }

    private RestTestClient.ResponseSpec close(RestTestClient actor, String id) {
        return use(actor, "incidents/401/close", id, Map.of());
    }

    private void sla() {
        sql.update("""
                insert into sla_statuses(incident_id,response_deadline,resolution_deadline,response_state,
                    resolution_state,created_at) values(401, now(), now(), 'ACTIVE','ACTIVE', now())
                """);
    }

    private int events(String id, String type) {
        return sql.queryForObject("select count(*) from emergency_audit_events where grant_id=? and event=?",
                Integer.class, java.util.UUID.fromString(id), type);
    }

    @Test
    void twoConcurrentRequestsCanOnlyCloseOnce() throws Exception {
        sla();
        var admin = login("operator");
        var id = grant(admin, "CLOSE", Map.of());
        sql.update("update users set platform_role='ADMIN' where id=106");
        close(login("orders"), id).expectStatus().isForbidden();
        use(admin, "incidents/402/close", id, Map.of()).expectStatus().isForbidden();
        use(admin, "incidents/401/resolve", id, Map.of()).expectStatus().isForbidden();
        var results = queueOnRow("select id from emergency_grants where actor_id=? and state='ISSUED' for update",
                103, () -> status(close(admin, id)), () -> status(close(admin, id)));
        assertEquals(java.util.List.of(200, 409), results.stream().sorted().toList());
        close(admin, id).expectStatus().isEqualTo(409);
        assertEquals(1, events(id, "ATTEMPTED"));
        assertEquals(1, events(id, "SUCCEEDED"));
        assertEquals(5, events(id, "DENIED"));
        assertEquals(1, number("select count(*) from activity_logs where action='STATUS_CHANGED'"));
        ordinaryAccessDenied(admin);
    }

    @Test
    void expiryDemotionAndChangedSourceAreCheckedAgain() {
        var admin = login("operator");
        var id = grant(admin, "CLOSE", Map.of());
        sql.update("update emergency_grants set issued_at=now()-interval '6 min', expires_at=now() where id=?",
                java.util.UUID.fromString(id));
        close(admin, id).expectStatus().isEqualTo(410);
        assertEquals(1, events(id, "EXPIRED"));
        var next = grant(admin, "CLOSE", Map.of());
        sql.update("update incidents set status='INVESTIGATING' where id=401");
        close(admin, next).expectStatus().isEqualTo(409);
        assertEquals(1, events(next, "FAILED"));
        var last = grant(admin, "CLOSE", Map.of());
        sql.update("update users set platform_role='USER' where id=103");
        close(admin, last).expectStatus().isForbidden();
        assertEquals(0, events(last, "SUCCEEDED"));
    }

    @Test
    void missingSuccessLogRollsBackActionAndStillSpendsGrant() {
        sla();
        var admin = login("operator");
        var id = grant(admin, "CLOSE", Map.of());
        sql.execute("alter table emergency_audit_events add constraint outage check(event <> 'SUCCEEDED') not valid");
        try {
            close(admin, id).expectStatus().isEqualTo(503);
        } finally {
            sql.execute("alter table emergency_audit_events drop constraint outage");
        }
        assertEquals(1, events(id, "FAILED"));
        assertEquals(1, number("select count(*) from incidents where id=401 and status='OPEN'"));
        assertEquals(0, number("select count(*) from activity_logs"));
        close(admin, id).expectStatus().isEqualTo(409);
    }

    @Test
    void submitsOnlyBoundFieldsAndChecksAssigneeEligibility() {
        var admin = login("operator");
        var id = grant(admin, "ASSIGN", Map.of("assigneeId", 105));
        use(admin, "incidents/401/assign", id, Map.of("assigneeId", 102)).expectStatus().isBadRequest();
        use(admin, "incidents/401/assign", id, Map.of()).expectStatus().isOk().expectBody()
                .jsonPath("$.assignedTo.id").isEqualTo(105).jsonPath("$.investigation").doesNotExist();
        var invalid = grant(admin, "ASSIGN", Map.of("assigneeId", 106));
        use(admin, "incidents/401/assign", invalid, Map.of()).expectStatus().isEqualTo(409);
        var edit = grant(admin, "EDIT", Map.of());
        use(admin, "incidents/401/edit", edit, Map.of("severity", "CRITICAL")).expectStatus().isBadRequest();
        use(admin, "incidents/401/edit", edit, Map.of("title", "Revised")).expectStatus().isOk();
        var severity = grant(admin, "CHANGE_SEVERITY", Map.of("severity", "CRITICAL"));
        use(admin, "incidents/401/change-severity", severity, Map.of()).expectStatus().isOk();
        var comment = grant(admin, "COMMENT", Map.of());
        use(admin, "incidents/401/comment", comment, Map.of("content", "Private note")).expectStatus().isCreated();
        var creation = grant(admin, "CREATE", Map.of("targetType", "SERVICE", "targetId", 301, "severity", "HIGH"));
        use(admin, "services/301/create", creation, Map.of("title", "Outage", "description", "Offline"))
                .expectStatus().isCreated().expectBody().jsonPath("$.investigation").doesNotExist();
        assertEquals(1, events(creation, "SUCCEEDED"));
        ordinaryAccessDenied(admin);
    }

    @Test
    void pagesAreIndependentFromDownloadsAndOrdinaryAccess() {
        var admin = login("operator");
        var page = Map.<String, Object>of("page", 0, "size", 1);
        var comments = grant(admin, "READ_COMMENTS", page);
        use(admin, "incidents/401/read-comments", comments, Map.of("size", 50)).expectStatus().isBadRequest();
        use(admin, "incidents/401/read-comments", comments, Map.of()).expectStatus().isOk()
                .expectBody().jsonPath("$.content[0].content").isEqualTo("Private investigation note");
        use(admin, "incidents/401/read-comments", comments, Map.of()).expectStatus().isEqualTo(409);
        var audit = grant(admin, "READ_AUDIT", page);
        use(admin, "incidents/401/read-audit", audit, Map.of()).expectStatus().isOk()
                .expectBody().jsonPath("$.totalElements").isEqualTo(0);
        var list = grant(admin, "READ_ATTACHMENTS", page);
        use(admin, "incidents/401/download-attachment", list, Map.of()).expectStatus().isForbidden();
        use(admin, "incidents/401/read-attachments", list, Map.of()).expectStatus().isOk()
                .expectBody().jsonPath("$.content[0].id").isEqualTo(601);
        var download = grant(admin, "DOWNLOAD_ATTACHMENT", Map.of("attachmentId", 601));
        sql.update("update attachments set incident_id=402 where id=601");
        use(admin, "incidents/401/download-attachment", download, Map.of()).expectStatus().isNotFound();
        verifyNoInteractions(storage);
        ordinaryAccessDenied(admin);
    }

    private RestTestClient.ResponseSpec upload(RestTestClient admin, String id) {
        var form = new org.springframework.util.LinkedMultiValueMap<String, Object>();
        form.add("file", new org.springframework.core.io.ByteArrayResource(new byte[]{42}) {
            @Override public String getFilename() { return "test.txt"; }
        });
        var headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(APPLICATION_JSON);
        form.add("grant", new org.springframework.http.HttpEntity<>(Map.of("grantId", id), headers));
        return explicit(admin).post().uri("/admin/emergency/incidents/401/upload-attachment")
                .contentType(org.springframework.http.MediaType.MULTIPART_FORM_DATA).body(form).exchange();
    }

    @Test
    void auditFailureClosesDownloadAndCompensatesNewUpload() throws Exception {
        var admin = login("operator");
        var download = grant(admin, "DOWNLOAD_ATTACHMENT", Map.of("attachmentId", 601));
        var stream = org.mockito.Mockito.mock(java.io.InputStream.class);
        org.mockito.Mockito.when(storage.load("fixtures/trace")).thenReturn(stream);
        var upload = grant(admin, "UPLOAD_ATTACHMENT", Map.of());
        org.mockito.Mockito.when(storage.store(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(401L)))
                .thenReturn("new-object");
        sql.execute("alter table emergency_audit_events add constraint outage check(event <> 'SUCCEEDED') not valid");
        try {
            use(admin, "incidents/401/download-attachment", download, Map.of()).expectStatus().isEqualTo(503);
            org.mockito.Mockito.verify(stream).close();
            upload(admin, upload).expectStatus().isEqualTo(503);
            org.mockito.Mockito.verify(storage).delete("new-object");
            assertEquals(1, number("select count(*) from attachments"));
            assertEquals(1, events(upload, "FAILED"));
        } finally {
            sql.execute("alter table emergency_audit_events drop constraint outage");
        }
    }

    @Test
    void fileOperationsUseExactlyOneGrantEach() {
        var admin = login("operator");
        var id = grant(admin, "DOWNLOAD_ATTACHMENT", Map.of("attachmentId", 601));
        byte[] bytes = new byte[14];
        org.mockito.Mockito.when(storage.load("fixtures/trace")).thenReturn(new java.io.ByteArrayInputStream(bytes));
        use(admin, "incidents/401/download-attachment", id, Map.of()).expectStatus().isOk()
                .expectBody(byte[].class).isEqualTo(bytes);
        use(admin, "incidents/401/download-attachment", id, Map.of()).expectStatus().isEqualTo(409);
        org.mockito.Mockito.verify(storage).load("fixtures/trace");
        org.mockito.Mockito.when(storage.store(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(401L)))
                .thenReturn("fresh-object").thenThrow(new com.incidentplatform.common.Exception.ApiException("Unavailable"));
        upload(admin, grant(admin, "UPLOAD_ATTACHMENT", Map.of())).expectStatus().isCreated();
        var failed = grant(admin, "UPLOAD_ATTACHMENT", Map.of());
        upload(admin, failed).expectStatus().isBadRequest();
        assertEquals(1, events(failed, "FAILED"));
        assertEquals(2, number("select count(*) from attachments"));
        ordinaryAccessDenied(admin);
    }

    @Test
    void emergencyJournalIsRestrictedAndNeverExposesAReusableGrant() {
        sla();
        var admin = login("operator");
        var lead = login("dual");
        var grant = grant(admin, "CLOSE", Map.of("reason", "unique-private-bridge-401"));
        close(admin, grant).expectStatus().isOk().expectBody().jsonPath("$.investigation").doesNotExist();
        explicit(lead).get().uri("/admin/emergency/history").exchange().expectStatus().isForbidden();
        explicit(admin).get().uri("/admin/emergency/history?size=51").exchange().expectStatus().isBadRequest();
        var history = explicit(admin).get().uri("/admin/emergency/history?size=3")
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content[0].event").isEqualTo("SUCCEEDED")
                .jsonPath("$.content[1].event").isEqualTo("ATTEMPTED")
                .jsonPath("$.content[2].reason").isEqualTo("unique-private-bridge-401")
                .jsonPath("$.content[2].actorId").isEqualTo(103)
                .returnResult().getResponseBody();
        org.junit.jupiter.api.Assertions.assertFalse(new String(history, java.nio.charset.StandardCharsets.UTF_8).contains(grant));
        for (var path : java.util.List.of("/incidents", "/incidents/401", "/incidents/401/timeline",
                "/audit", "/audit/incidents/401", "/notifications")) {
            var json = lead.get().uri(path).exchange().expectStatus().isOk()
                    .expectBody(String.class).returnResult().getResponseBody();
            org.junit.jupiter.api.Assertions.assertFalse(json.contains("unique-private-bridge-401") || json.contains(grant), path);
        }
    }

    @Test
    void rejectedAttemptAuditPreventsAnyBusinessOperation() {
        sla();
        var admin = login("operator");
        var grant = grant(admin, "CLOSE", Map.of());
        sql.execute("alter table emergency_audit_events add constraint outage check(event <> 'ATTEMPTED') not valid");
        try {
            close(admin, grant).expectStatus().isEqualTo(503);
        } finally {
            sql.execute("alter table emergency_audit_events drop constraint outage");
        }
        assertEquals(0, events(grant, "ATTEMPTED"));
        assertEquals(1, number("select count(*) from incidents where id=401 and status='OPEN'"));
        assertEquals(0, number("select count(*) from activity_logs"));
    }

    @Test
    void cannotSkipLifecycleOrUseRevokedSession() {
        var admin = login("operator");
        issue(admin, "RESOLVE", Map.of()).expectStatus().isEqualTo(409);
        var id = grant(admin, "CLOSE", Map.of());
        sql.update("update users set account_state='INACTIVE', session_generation=session_generation+1 where id=103");
        close(admin, id).expectStatus().isUnauthorized();
        sql.update("update users set account_state='ACTIVE' where id=103");
        close(login("operator"), id).expectStatus().isForbidden();
        assertEquals(0, events(id, "ATTEMPTED"));
    }
    @Test
    void creationRollsBackWhenTheSlaListenerCannotInitialize() {
        var admin = login("operator");
        var id = grant(admin, "CREATE", Map.of("targetType", "SERVICE", "targetId", 301, "severity", "HIGH"));
        sql.update("delete from sla_rules where severity='HIGH'");
        use(admin, "services/301/create", id, Map.of("title", "Offline", "description", "Payment failure"))
                .expectStatus().isNotFound();
        assertEquals(1, events(id, "FAILED"));
        assertEquals(2, number("select count(*) from incidents"));
        assertEquals(0, number("select count(*) from activity_logs"));
    }
}
