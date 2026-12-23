# Service ownership

Each new service has one accountable team and zero or more supporting teams. A payment API might belong to Payments while Orders and Infrastructure help respond. The owner and supporters are separate in the catalog. All three supply the same input to incident authorization.

## Try it locally

Sign in as a platform administrator in Swagger UI. Use `GET /api/teams` to find team IDs or `POST /api/teams` to create a team with a name and description. Replace the example IDs below with IDs returned by your instance.

### Create a service

Send `POST /api/services` with the following body.

```json
{
  "title": "Payment API",
  "description": "Processes checkout payments",
  "ownerTeamId": 201,
  "supportingTeamIds": [202, 203]
}
```

The API returns 201. The initial status defaults to `OPERATIONAL`. The supporter list defaults to empty during creation. The current web client needs the ownership form in PR 07 before it can create services.

### Transfer ownership

Send `PUT /api/services/301/ownership` to make Infrastructure the owner, keep Payments as a supporter and remove Orders.

```json
{
  "ownerTeamId": 203,
  "supportingTeamIds": [201]
}
```

This replaces the entire mapping. Always provide both fields. Use `[]` to remove all supporters. The service keeps its existing status, metadata and incident links. A retry with the same mapping, including a different order of supporters, returns 200 without another audit entry.

| Request | Access and behavior |
| --- | --- |
| `GET /api/services` or `GET /api/services/{id}` | Authenticated users see `ownerTeamId` and sorted `supportingTeamIds`. An unmapped legacy service has no owner. |
| `GET /api/services/unmapped?page=0&size=20` | Platform admins receive a page of ownerless services sorted by title and ID. |
| `POST /api/services`, `PUT /api/services/{id}/ownership`, `DELETE /api/services/{id}` | Platform admins manage creation, ownership and deletion. |
| `PUT /api/services/{id}` and `PATCH /api/services/{id}/status` | Existing incident managers and legacy admins retain ordinary edits. These endpoints reject ownership fields. |

Missing or invalid team IDs, repeated supporters and owner/support overlap return 400. An unauthorized role receives 403 for a valid administrative request. Mapping a missing service returns 404. Deleting an empty team referenced by a service returns 409 with `TEAM_REFERENCED_BY_SERVICE`. Reassign or remove every service link before deleting the team. Teams with members remain protected separately.

## Upgrade from V3

1. Back up PostgreSQL and stop old service writers before applying Flyway V4. The owner column is nullable so upgrades preserve all existing records. An old application could still insert ownerless services.
2. Check the unmapped report and confirm the accountable team and supporters with the service owner. No links are inferred from titles, user roles or historical incidents.
3. Submit one ownership request per service. When mapping as you go, refresh page zero after each batch because mapped services leave the results. Verify that `totalElements` reaches zero.
4. Review the admin audit feed. Each assignment or change records the actor, service ID, time and before/after team IDs. The audit event and service mapping commit together.

## Implementation notes

- [ServiceTeamLookup](../src/main/java/com/incidentplatform/service/ServiceTeamLookup.java) exposes persisted team IDs for triage and authorization. An unknown service or a service without an owner returns an empty set, even if a partial import added supporters. A team ID alone grants no action. The caller must check the user's current membership.
- [ServiceOwnershipService](../src/main/java/com/incidentplatform/service/service/ServiceOwnershipService.java) serializes changes to the same service and locks the selected team rows in ascending ID order while validating them. Team deletion takes a conflicting lock. PostgreSQL also enforces both team references and unique service/support pairs. The application rejects owner/support overlap.
- Page reads use a consistent database snapshot and load supporter IDs in batches. This avoids a separate query per service while keeping service pagination intact.
- Incident commands and [investigation reads](incident-access.md#protected-reads) check the current service team mapping. Status remains manually controlled until the health calculation work in PR 23.

See the [membership guide](team-memberships.md) for scoped team roles and the [HTTP tests](../src/test/java/com/incidentplatform/ServiceOwnershipIT.java) for the permission and concurrency cases.
