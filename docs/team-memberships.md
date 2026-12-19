# Platform roles and team memberships

A platform administrator manages accounts and global configuration. Team roles are independent. For example, user 102 can lead Payments and observe Orders using one login. A person can belong to zero teams. A new signup has platform role `USER` and no team memberships.

## API for clients

All requests use the existing authenticated cookie. Read `platformRole` for administration and `memberships` for each team's controls. Keep using the existing incident checks until PRs 06 and 08–10 connect services and enforce incident permissions. The legacy `role` field remains during that transition.

`GET /api/users/me` adds the following fields to the existing response. A teamless account gets an empty array.

```json
{
  "platformRole": "USER",
  "memberships": [
    {"teamId": 201, "teamName": "Payments", "teamRole": "TEAM_LEAD"},
    {"teamId": 202, "teamName": "Orders", "teamRole": "OBSERVER"}
  ]
}
```

| Request | Behavior |
| --- | --- |
| `GET /api/users?q=alex&page=0&size=20` | Searches active usernames and email addresses. Only platform admins can request `state=INACTIVE` or `state=ALL`. |
| `GET /api/teams` | Includes `memberCount` for each team, including inactive members. Empty teams have a count of zero. |
| `GET /api/teams/201` | Preserves the existing team details view. Members include `teamRole` and `accountState`. |
| `GET /api/teams/201/members?q=alex&page=0&size=20` | Management roster for a platform admin or the team's lead, ordered by case-insensitive username and then ID. |
| `PUT /api/teams/201/members/101` | Send `{"teamRole":"RESPONDER"}`. Returns 201 for creation and 200 for an update or retry. Response includes both IDs, team role, change time and editor ID. |
| `POST /api/teams/201/members/101` | Legacy client sends no body. Adds an observer only if missing. Returns team details. |
| `DELETE /api/teams/201/members/101` | Returns updated team details. An authorized caller gets 404 if the pair is missing. |
| `PATCH /api/users/101/platform-role` | Platform admins send `{"platformRole":"ADMIN"}` or `{"platformRole":"USER"}`. The former `/role` endpoint returns 410 for admins. |

A lead can add, change or remove observers and responders only on their own team. Only platform admins can appoint or remove leads and create, rename or delete teams. Nobody can edit their own team role. These checks apply to both the current and proposed role, including legacy requests. In the example, user 102 receives 403 for the same responder grant in Orders. Refresh the profile after a 403. Revoking a lead takes effect on the next request without replacing the cookie.

Invalid payloads return 400. Disabled sessions receive 401. Inactive targets cannot receive grants (409), but an authorized manager can remove their membership. Deactivation retains memberships, so review grants before reactivation. A team with members cannot be deleted (409). A team without an active lead is valid and appears in the review.

## Migration rehearsal

1. Back up the database and drain all old writers before running V3. Old clients may use the new server's POST adapter. Older servers write incomplete membership rows and can bypass the new checks.
2. Verify counts and exact user/team pairs against the backup. V3 maps legacy ADMIN to platform ADMIN and both other legacy roles to USER. An unknown legacy role stops migration. All existing pairs become OBSERVER. A null `changedBy` indicates backfill and the timestamp records migration time.
3. As a platform admin, page through `GET /api/admin/membership-review?page=0&size=20` or download `GET /api/admin/membership-review/export`. Both sort by reason, team ID and user ID. Each issue gets a row, so an account can appear more than once. A team-only issue has blank user columns. Store real exports outside the repository.
4. Confirm each elevated grant with a person and submit it explicitly. Retrying an unchanged observer grant preserves the migration marker. This report is a live view, with no approval state or bulk reconciliation. PR 26 covers reconciliation.
5. Exercise both legacy incident access and the new team checks in rehearsal. A fresh bootstrap admin has platform ADMIN and legacy VIEWER. Platform promotion grants no legacy incident rights. Demoting an old admin clears legacy ADMIN. Keep grant controls in rehearsal until service ownership and team-based incident checks ship. Repair forward if reverting would restore old privileges.

Synthetic export excerpt

```csv
userId,accountState,legacyRole,platformRole,teamId,teamRole,reason
102,INACTIVE,INCIDENT_MANAGER,USER,201,TEAM_LEAD,INACTIVE_MEMBERSHIP
104,ACTIVE,INCIDENT_MANAGER,USER,,,MANAGER_WITHOUT_TEAM
101,ACTIVE,VIEWER,USER,202,OBSERVER,MIGRATED_OBSERVER
,,,,201,,NO_ACTIVE_LEAD
```

## Transaction boundaries

Each membership write locks the team first, then the actor and target in ascending user ID order. The team lock also covers a pair that does not exist yet. Team deletion takes the same team lock. This serializes changes within a team, with extra contention when two teams share an actor or target. Account lifecycle operations retain the PR 04 administrator lock and do not acquire team locks.

After locking, the service checks session generation, active state and current permissions. Each actual mutation and its audit event commit together. The event uses entity type `TeamMembership`, the team ID and JSON values containing the target user ID and role. Identical retries preserve the original editor and timestamp. Team roles stay out of the cookie and global authorities.

Run `.\mvnw.cmd test` for unit coverage and `.\mvnw.cmd verify` with Docker available for PostgreSQL migration, authorization, rollback and concurrency tests.
