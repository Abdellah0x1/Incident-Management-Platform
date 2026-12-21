# Incident access decisions

PR 08 exposes decisions for the signed-in employee. Existing write and investigation endpoints still use legacy checks. PR 09 enforces commands, PR 10 protects private reads and adds the public timeline, and PR 11 covers audited emergency access. Treat this release as a development step. A capability response can become stale between requests.

## Reading incident details

`GET /api/incidents/{id}` and responses that return the same detail object include `allowedActions`. The summary list stays unchanged. The client should check for an action by name and treat missing actions as unavailable.

| Current scope | Actions |
| --- | --- |
| Any active employee, including observers and admins | `READ_SUMMARY`, `READ_DESCRIPTION`, `READ_SERVICES`, `READ_PUBLIC_TIMELINE` |
| Responder or lead on the owning or a supporting team | Public actions plus `READ_COMMENTS`, `READ_ATTACHMENTS`, `DOWNLOAD_ATTACHMENT`, `READ_AUDIT`, `EDIT`, `ASSIGN`, `CHANGE_SEVERITY`, `COMMENT`, `UPLOAD_ATTACHMENT` and legal responder transitions |
| Lead on the owning or a supporting team | Responder actions plus `CLOSE` when the current state permits it |

The existing state machine allows responders and leads to acknowledge an open incident, investigate an acknowledged incident, resolve an investigation and reopen a resolved incident. A closed incident has no status transitions. The policy grants no deletion or emergency action.

For example, an employee who leads Payments and observes Orders can close an open incident for Payments. On an Orders incident, the same cookie receives only the four public actions unless another team on Orders grants operational access. Platform administration and the legacy global role never add routine incident permissions.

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

## Integrating the policy

Load the actor through `AuthUtils.getCurrentUser()`. For an existing incident, call `allows(actor, action, incidentId)` **before** mutating the entity. The policy resolves the service from that incident. For direct creation, recheck `canCreate(actor, serviceId)` against the requested destination. Never accept the client's earlier list of capabilities as proof.

Every active employee can submit a report. Service triage uses the same team eligibility as direct creation. Future central-queue handling must evaluate its designated team separately and recheck the destination before creating an incident.

See [matrix tests](../src/test/java/com/incidentplatform/incident/access/IncidentAccessPolicyTest.java) and [PostgreSQL HTTP tests](../src/test/java/com/incidentplatform/IncidentAccessIT.java) for examples.
