# Incident access decisions

An active employee can follow an incident without joining its response team. PR 09 and PR 10 enforce ordinary access. PR 11 adds [audited emergency actions](#emergency-actions-for-platform-administrators).

## Reading incident details

`GET /api/incidents/{id}` and responses that return the same detail object include `allowedActions`. The summary list stays unchanged. The client should check for an action by name and treat missing actions as unavailable.

| Current scope | Actions |
| --- | --- |
| Any active employee, including observers and admins | `READ_SUMMARY`, `READ_DESCRIPTION`, `READ_SERVICES`, `READ_PUBLIC_TIMELINE` |
| Responder or lead on the owning or a supporting team | Public actions plus `READ_COMMENTS`, `READ_ATTACHMENTS`, `DOWNLOAD_ATTACHMENT`, `READ_AUDIT`, `EDIT`, `ASSIGN`, `CHANGE_SEVERITY`, `COMMENT`, `UPLOAD_ATTACHMENT` and legal responder transitions |
| Lead on the owning or a supporting team | Responder actions plus `CLOSE` when the current state permits it |

The existing state machine allows responders and leads to acknowledge an open incident, investigate an acknowledged incident, resolve an investigation and reopen a resolved incident. A closed incident has no status transitions. The policy grants no deletion or emergency action.

For example, an employee who leads Payments and observes Orders can close an open incident for Payments. On an Orders incident, the same cookie receives only the four public actions unless another team on Orders grants operational access. Platform administration and the legacy global role never add routine incident permissions.

## Public detail and investigation metadata

A signed-in employee can read the description, service information and safe lifecycle history even with no team membership. Keep operational details out of the public title and description. The incident list, detail, comment authors and uploaders use only `id` and `username` for user summaries. Account administration is separate.

Detail and write responses share one contract. A caller allowed to read comments and files receives this additional property. A visible count of zero means the investigation has no items of that kind.

```json
{
  "investigation": {
    "commentCount": 1,
    "attachmentCount": 0
  }
}
```

The server omits a count when its read action is missing and omits the whole `investigation` property when neither count is visible. It no longer returns top-level `commentCount` or `attachmentCount`. The list never includes these counts. Public search covers title and description. The server rejects sort paths into private collections and user emails.

## Timeline

`GET /api/incidents/401/timeline?page=0&size=20` requires a current session and `READ_PUBLIC_TIMELINE`. The endpoint returns the same content to every active employee, newest first. The backend controls the sort order.

```json
{
  "content": [
    {
      "type": "STATUS_CHANGED",
      "timestamp": "2026-12-22T09:05:00",
      "fromStatus": "OPEN",
      "toStatus": "ACKNOWLEDGED"
    },
    { "type": "CREATED", "timestamp": "2026-12-22T09:00:00" }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 2,
  "totalPages": 1,
  "last": true
}
```

Creation comes from the incident row exactly once, even when audit history is missing. Only valid lifecycle pairs on matching incident status events contribute additional entries. Missing transitions are never inferred. Comments, files, assignments, identity fields, raw audit values, SLA events and unknown actions do not contribute rows or totals. A private event cannot change the public page boundaries.

## Protected reads

| Endpoint | Required permission |
| --- | --- |
| `GET /api/incidents/{id}/comments` | `READ_COMMENTS` |
| `GET /api/incidents/{id}/attachments` | `READ_ATTACHMENTS` |
| `GET /api/incidents/{id}/attachments/{attachmentId}/download` | `DOWNLOAD_ATTACHMENT` on the parent and a matching attachment |
| `GET /api/audit/incidents/{id}` | `READ_AUDIT` |
| `GET /api/audit` | An authenticated employee receives a page containing only permitted entries. The page can be empty. |

An Orders lead can open a Payments incident and its timeline. Without an operational role on a relevant team, they receive 403 when opening a file there, even for an invented file ID. An authorized Payments responder trying to download a different incident's file receives 404. Both checks happen before storage access. A missing incident returns 404 and unauthenticated requests return 401.

The global audit query includes incident history only for the current owning or supporting responders and leads. Platform administrators independently receive account, membership and ownership events. The data and count queries apply the same filter. Comment audit entries retain event metadata. Historical comment bodies are suppressed and new bodies are no longer copied into audit records.

## Notification visibility

Notifications remain personal to the intended recipient. Comment and assignment messages require current operational access on that incident, both at delivery and when reading the inbox. Public status and SLA notices remain available to their original active recipients. Unclassified and unlinked messages are hidden. Previews use the event label and incident ID, ignoring stored titles and messages.

The same visibility rule applies to `GET /api/notifications` with either value of `unreadOnly`, `GET /api/notifications/unread-count`, `PATCH /api/notifications/{id}/read` and `PATCH /api/notifications/read-all`. A hidden or foreign ID returns 404. Bulk updates skip hidden rows. Restored access can reveal previously stored notifications again. Messages skipped at delivery are never backfilled.

## Client and rollout notes

PR 12 should load the public activity tab from the timeline endpoint. Use the separate audit endpoint only for callers with `READ_AUDIT`. Read optional counts from `investigation` and hide inaccessible tabs. Clear restricted client data on logout, user changes and permission loss. A new request after a committed membership or ownership change uses the new grants. A previously downloaded copy cannot be recalled.

No schema migration or destructive cleanup is needed. Legacy text can remain in PostgreSQL and backups. API redaction does not erase that data. If a disclosure is suspected, disable the affected route and correct the visibility filter. Reverting to PR 09 would reopen investigation reads. See [PostgreSQL read tests](../src/test/java/com/incidentplatform/IncidentReadIT.java) for the access, pagination and revocation scenarios.

## Choosing a service for direct creation

`GET /api/incidents/creation-services?q=pay&page=0&size=20` returns the normal zero-based page format. Only current responder and lead memberships qualify. The search matches a case-insensitive title substring. Results are unique and sorted by title and ID before pagination.

```json
{
  "content": [{"id": 301, "title": "Payment API"}],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1,
  "last": true
}
```

An employee without a qualifying service gets an empty page. The general service catalog remains available. Incidents with no primary service and services without an owner retain public reads only. Support links alone cannot activate an unmapped service.

## Command contract

The routes below start at `/api/incidents`. Use the signed-in session cookie. The server rejects unknown fields in command JSON. Never send a role, owner or team as proof of permission.

| Command | Rules |
| --- | --- |
| `POST /api/incidents` | Send title, description, severity and a positive `serviceId`. Omit `assignedToId` or send null to start unassigned. The service needs an owner and the actor needs an operational membership. |
| `PUT /{id}` | Send title, description or severity. Omit `serviceId` or resend the stored ID. Explicit null fails with 400. A different ID fails the entire edit with 409 `PRIMARY_SERVICE_IMMUTABLE`. |
| `PATCH /{id}/assign` | Send `{"assignedToId":105}` to assign or `{"assignedToId":null}` to unassign. An omitted field returns 400. |
| `PATCH /{id}/status` | Send a target such as `{"status":"ACKNOWLEDGED"}`. Only a lead can move a non-closed incident to CLOSED. |
| `POST /{id}/comments` | Send `{"content":"Investigating"}`. The author comes from the session. |
| `POST /{id}/attachments` | Send multipart field `file`. The server checks the incident before writing to object storage. |
| Incident, comment and attachment DELETE routes | Disabled for all authenticated callers, including administrators, authors and uploaders. |

A supporting responder can acknowledge an open incident. The same responder gets 403 when requesting CLOSED. A scoped lead repeating CLOSED gets 409. Missing authentication returns 401. An authorized caller referencing a missing incident or target gets 404.

## Finding eligible assignees

- For a new incident, query `GET /api/incidents/creation-services/{serviceId}/assignees?q=alex&page=0&size=20`.
- For an existing incident, query `GET /api/incidents/{id}/assignees?q=alex&page=0&size=20`. The stored primary service determines scope.

Both endpoints return the page format above with entries like `{"id":105,"username":"alex"}`. Search matches a case-insensitive username substring. The query filters and deduplicates before pagination, then orders by username and ID. An active responder or lead on the owner or any support team qualifies. Creation and reassignment recheck the candidate at write time. An inactive assignee returns 409 `INACTIVE_ASSIGNEE`. A user outside the eligible teams returns 409 `INELIGIBLE_ASSIGNEE`. Existing assignments survive deactivation and membership changes until explicitly updated.

`GET /api/incidents?teamId=203` filters by owner or supporting team of the mapped primary service. It composes with the other search filters. Any active employee can browse any team. Omitting the filter retains legacy incidents and the organization-wide list.

## Emergency actions for platform administrators

PR 11 adds a separate, single-use path. An administrator with no team membership still gets 403 on ordinary incident commands and private reads. The server never adds emergency rights to `allowedActions`. The client should make the emergency flow explicit, show the exact action and target for confirmation, and avoid storing the reference in URLs, query caches, browser storage, analytics or logs.

Send the session cookie and `X-Emergency-Action: confirm` on **every** route below, including history. The custom header requires a browser preflight for cross-origin calls. Cross-origin clients must use a configured origin. Responses carry `Cache-Control: no-store`.

### Example for incident 401

1. Send `POST /api/admin/emergency-grants` with JSON. The reason is required and limited to 500 characters. Keep private investigation material out of it.

```json
{
  "targetType": "INCIDENT",
  "targetId": 401,
  "action": "CLOSE",
  "reason": "On-call lead unavailable. Incident bridge BR-48 approved closure."
}
```

2. A 201 response includes the reference, exact scope and a server-selected expiry five minutes after issuance. Optional null fields are omitted below.

```json
{
  "grantId": "8c74b9c8-02b5-4ed2-8af3-2ef27f19dbac",
  "scope": { "targetType": "INCIDENT", "targetId": 401, "action": "CLOSE" },
  "expiresAt": "2026-12-12T09:17:00Z"
}
```

3. Confirm with `POST /api/admin/emergency/incidents/401/close` and the same session. Send only the reference for this operation.

```json
{ "grantId": "8c74b9c8-02b5-4ed2-8af3-2ef27f19dbac" }
```

An eligible transition returns normal incident detail. A successful close produces the ordinary status event on the public timeline. The reason and grant stay private. Refresh normal detail after a change and discard the emergency reference. An uncertain network result calls for checking the incident and emergency history before requesting another grant.

### Supported operations

All execution routes use POST under `/api/admin/emergency/incidents/{id}/` unless specified. Use `targetType: INCIDENT` and the incident ID for those routes. The server binds parameters at issue time. The second request supplies `grantId` and only the additional fields listed below.

| Action at issue | Additional issue fields | Execution route | Additional submission |
| --- | --- | --- | --- |
| `ACKNOWLEDGE`, `INVESTIGATE`, `RESOLVE`, `REOPEN`, `CLOSE` | None | Lowercase action name | None |
| `CREATE` | `targetType: SERVICE`, service ID as `targetId`, `severity`, optional `assigneeId` | `/api/admin/emergency/services/{id}/create` | Required `title` and `description` |
| `EDIT` | None | `edit` | `title`, `description` or both |
| `CHANGE_SEVERITY` | `severity` | `change-severity` | None |
| `ASSIGN` | Either `assigneeId` or `unassign: true` | `assign` | None |
| `COMMENT` | None | `comment` | Required `content` |
| `READ_COMMENTS`, `READ_ATTACHMENTS`, `READ_AUDIT` | Zero-based `page` and `size` from 1 to 50 | `read-comments`, `read-attachments`, `read-audit` respectively | None |
| `DOWNLOAD_ATTACHMENT` | `attachmentId` | `download-attachment` | None |
| `UPLOAD_ATTACHMENT` | None | `upload-attachment` | Multipart with a JSON part named `grant` containing `grantId` and a binary part named `file` |

Creation, comment and upload return 201. Other successful operations return 200. Each page and each download needs its own grant. The normal download URL in a metadata response still requires ordinary access. Creation and assignment retain active owner/support eligibility checks. The primary service must have an owner. Status changes must still be legal from the original state. No grant permits deletion or service transfer.

### Audit, failures and operations

`GET /api/admin/emergency/history?page=0&size=20` returns the restricted admin journal in descending time and ID order, with a maximum page size of 50. Correlate entries by `issueEventId`. Only the issuance event contains the reason. A successful creation records the new incident ID in `resultId`. The journal omits grant references, incident content and file metadata. Its update, delete and truncate trigger protects against ordinary application edits. Database owners still control the database.

| HTTP | Meaning |
| --- | --- |
| 400 | Invalid intent, submission or page parameters |
| 401 | Missing, inactive or invalid session |
| 403 | Insufficient role, missing confirmation header, unknown grant or mismatched scope |
| 404 | Missing resource, including an attachment outside its parent |
| 409 | Spent grant, stale state, invalid transition or ineligible candidate |
| 410 | Expired matching grant |
| 503 | Emergency persistence unavailable. Check the journal before trying again. |

A matching request commits `ATTEMPTED` and a claim before doing any privileged work. A different actor, target or action cannot spend the grant. The operation rechecks the active actor, session generation, platform role, resource and expiry under locks. A failed operation rolls back and leaves the claim spent. Business effects and `SUCCEEDED` commit together. If the failure journal is unavailable, the pending claim remains unusable. A minute-based sweep expires unused grants and marks abandoned claims older than ten minutes failed, skipping rows in active use. Expiry is enforced during use independently of the sweep.

A download success records the decision to release the stream. The client may still disconnect. Upload rollback attempts to remove the new object. Check storage manually if cleanup fails or the transaction outcome is unknown. Database and object storage commits are separate.

Apply V5 before exposing these endpoints. For emergency shutdown, block both `/api/admin/emergency-grants` and `/api/admin/emergency/**` at ingress while keeping ordinary access checks and the journal intact. See [HTTP tests](../src/test/java/com/incidentplatform/EmergencyAccessIT.java) and [migration tests](../src/test/java/com/incidentplatform/PostgresMigrationIT.java).

## Deployment and testing

No schema change or backfill is required. Check for unowned services, incidents without a primary service and teams without active responders. Correct service mappings and memberships through the administration workflows. Service-less incidents need reconciliation. Ordinary edits cannot transfer or relink them.

PR 12 should require a service, use scoped pickers, hide destructive controls and refresh the detail and choices after a 403 or 409. Older clients can offer actions or candidates the API now rejects. If legitimate writes fail, check the mapping and current membership first. Reverting enforcement would restore legacy write paths.

The command service locks the existing incident, then shares a lock on the service with other commands. Ownership changes require an exclusive service lock. Account and membership updates use the same user rows as incident commands. Assignment locks actor and target in ID order. Uploads hold locks during storage I/O. Database rollback cannot undo a successful object write.

See the [policy matrix](../src/test/java/com/incidentplatform/incident/access/IncidentAccessPolicyTest.java), [command tests](../src/test/java/com/incidentplatform/IncidentCommandIT.java) and [account lifecycle tests](../src/test/java/com/incidentplatform/AccountLifecycleIT.java).
