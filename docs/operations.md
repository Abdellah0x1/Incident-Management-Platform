# Running and maintaining the Incident Management Platform

[Project overview](../README.md) · [Local development](#local-development) · [First administrator](#first-administrator) · [Production](#production) · [Account lifecycle](#account-lifecycle-and-the-v2-upgrade) · [Tests](#running-the-tests)

## Local development

The checked-in Compose stack is for development. Its ports bind to loopback.
Spring Boot does not automatically start Compose.

Compose builds MinIO locally from the [pinned upstream source release](https://github.com/minio/minio/releases/tag/RELEASE.2025-10-15T17-29-55Z)
using [docker/minio/Dockerfile](../docker/minio/Dockerfile). The first build
downloads Go modules and can take several minutes. Docker caches the image
for subsequent starts. To troubleshoot the services independently, run
`docker compose pull postgres` and `docker compose build minio`. The storage
health check uses the MinIO readiness endpoint on port 9000.

1. If you have no local `.env`, copy [the example](../.env.example) to `.env`.
   Set the database name, user and password, MinIO root credentials, a new
   JWT signing key and a lifetime in milliseconds. Keep the file private.
2. For an empty database, follow the first-admin instructions below before
   starting the backend. Run `docker compose config --quiet` to check the
   configuration without printing secrets, then `docker compose up --build -d`.
3. Check `http://localhost:8080/actuator/health`. The dev profile allows
   the UI on localhost ports 5173 and 3000. It creates four example SLA rules
   only when the rules table is empty.

To run the application from your IDE, start only `postgres` and `minio`
in Compose. Set `SPRING_PROFILES_ACTIVE=dev` and supply the same environment
variables to the process. The IDE run uses PostgreSQL on localhost port
54321 and MinIO on port 9000. Spring does not read the Compose `.env` file.

## First administrator

Startup creates no administrator by default. Before exposing a new instance
to users, run one backend instance with these temporary settings supplied
through the deployment environment or the local Compose `.env`.

| Variable | Value |
| --- | --- |
| `APP_BOOTSTRAP_ENABLED` | `true` for the initial run |
| `APP_BOOTSTRAP_USERNAME` | A unique username of 3–50 characters |
| `APP_BOOTSTRAP_EMAIL` | An unused email address |
| `APP_BOOTSTRAP_PASSWORD` | A new random password, at least 8 characters and at most 72 UTF-8 bytes |

Verify login and `platformRole: ADMIN` at `GET /api/users/me`. Remove all four
settings and restart the backend. For Compose use
`docker compose up -d --force-recreate backend`. Repeated bootstrap skips
an existing administrator. A username or email collision fails startup
without promoting an existing user. Bootstrap cannot reset a password.
Leaving it enabled could recreate an administrator after the last one is removed.

## Production

Use the packaged application with `SPRING_PROFILES_ACTIVE=prod` (also the
default when no profile is selected). Supply these settings from the
deployment environment. Do not use the development Compose stack in production.

| Variable | Required configuration |
| --- | --- |
| `DATABASE_URL`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | PostgreSQL JDBC URL and application credentials |
| `JWT_SECRET`, `JWT_EXPIRATION_MS` | Base64URL encoding of at least 32 random bytes and a lifetime of at least 1000 ms |
| `CORS_ALLOWED_ORIGINS` | Comma-separated HTTPS origins such as `https://app.example.test`, without paths, wildcards or trailing slashes |
| `MINIO_ENDPOINT`, `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY` | Storage endpoint and application credentials. Override `MINIO_BUCKET` if needed. |

Serve the UI and API over HTTPS on the same site. The production cookie
uses Secure, HttpOnly, SameSite=Lax and path `/api`. Login and logout
use the same cookie scope. Changing the signing key invalidates existing
sessions. Keep it stable across replicas and routine restarts.

Flyway expects an empty schema or an existing migration history. Verify
legacy databases before upgrading. Production does not seed development
rules. Before accepting incidents, use an administrator to configure
`PUT /api/sla-rules` for LOW, MEDIUM, HIGH and CRITICAL with the approved
response minutes, resolution minutes and warning percentage. Confirm
all four via `GET /api/sla-rules`. Missing rules currently roll back creation.

### Existing development installations

Earlier revisions tracked environment values and included a default admin
password. Removing a file from Git does not erase those revisions. Replace
any reused values. For a local signing key, PowerShell 7 can generate a
value without printing it to the terminal.

```powershell
$key = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).TrimEnd('=').Replace('+','-').Replace('/','_')
```

Save it privately as `JWT_SECRET`. On a populated database, use the
PostgreSQL owner's authenticated psql session and `\password` for the
application role, then update the matching local password. Changing the
Compose value alone will not update an initialized volume. Replace any
old seeded administrator password through an authorized account recovery
process. Recreate affected containers and verify login before resuming use.
Keep existing database volumes intact.

## Account lifecycle and the V2 upgrade

V2 keeps existing user IDs and marks all accounts active at generation zero.
Cookies now contain a user ID and a session generation. **Everyone must sign
in once after upgrading from V1.** Verify access to an administrator account
and back up the database before the upgrade. Drain all older API instances
before starting the new release and letting administrators change accounts.
Older builds accept legacy cookies and expose hard deletion. If the upgrade
fails, pause the affected operations and repair forward with the new columns
and audit history intact.

Use an authenticated administrator session for the following operations.
The lifecycle commands take no request body.

| Request | Effect |
| --- | --- |
| `GET /api/users` | Lists active accounts for ordinary pickers. Admins can add `?state=INACTIVE` or `?state=ALL`. |
| `POST /api/users/{id}/deactivate` | Blocks password login and revokes every existing cookie on the next request after commit. |
| `GET /api/users/{id}/outstanding-assignments?page=0&size=20` | Returns incident IDs, titles, statuses and service IDs for work still assigned to that account. |
| `POST /api/users/{id}/reactivate` | Restores login eligibility. Require a fresh sign-in on each device. |
| `DELETE /api/users/{id}` | Returns 410 to administrators. Older clients must use the new commands. |

Deactivation preserves memberships, past contributions and existing assignments.
Use the returned `outstandingAssignments` URL to review OPEN, ACKNOWLEDGED and
INVESTIGATING incidents. Reassign them via the normal incident assignment
endpoint. A reopened incident can reappear in this list. New assignments to
inactive users return 409. Repeated lifecycle commands report `changed=false`
without duplicating audit records. Only admins can see account events.

An administrator cannot self-deactivate, demote the last active administrator
or change a disabled user's role. Deactivation and role changes use the same
transaction-scoped PostgreSQL advisory lock. Bootstrap never reactivates an
existing administrator.

## Running the tests

Use JDK 21 and the Maven wrapper from this directory. Integration tests also
require a running Docker engine. The first run may download container images.

| Suite | PowerShell command | Reports |
| --- | --- | --- |
| Unit | `.\mvnw.cmd test` | `target/surefire-reports` |
| Integration | `.\mvnw.cmd "-DskipUnitTests=true" verify` | `target/failsafe-reports` |
| Both | `.\mvnw.cmd verify` | Both directories |

On Linux or macOS, use `sh ./mvnw` in place of `.\mvnw.cmd`.

The HTTP suite starts the application on a random port, runs Flyway on empty
PostgreSQL and signs in through the real login endpoint. It replaces file
storage with a test double. The migration suite starts a separate database,
loads a populated V1, V2 or V3 schema, then migrates to
the latest version and checks that legacy data survives a second run.
Testcontainers disposes of the test databases. No local database, Compose stack,
MinIO server or `.env` file is required.

The `dual` fixture leads Payments and observes Orders. See the
[team role guide](team-memberships.md) and [service ownership guide](service-ownership.md)
for the current API. The [incident command guide](incident-access.md) covers write access and the remaining read limitations.

Tests tagged `legacy-gap` deliberately reproduce existing behavior. They
cover broad access to incident evidence, late actions counted
as on time before the next SLA scan, and incident creation rolling back
when a rule is missing. Update these assertions when the behavior changes.
