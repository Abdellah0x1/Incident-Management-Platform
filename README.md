# Incident Management Platform

A full-stack application for engineering teams handling service outages. Responders can see who owns an incident, how long they have to respond, and what changed during the investigation. Managers can track active incidents, missed deadlines, and average resolution time across services.

**Java 21 · Spring Boot 4 · PostgreSQL · React 19 · TypeScript · Docker**

[Web client](https://github.com/Abdellah0x1/Incident-Management-frontend) · [Architecture](#architecture) · [Engineering decisions](#engineering-decisions) · [Tests](#tests) · [Run locally](#run-locally)

## What happens during an outage?

Suppose customers start seeing timeouts at checkout. A responder opens a high-severity incident against the payment service and assigns it to an engineer. The platform sets two deadlines from the service-level agreement (SLA) rule for that severity. One tracks the first response and the other tracks resolution.

| During the incident | What the platform does |
| --- | --- |
| The engineer acknowledges the incident. | Records the response time, updates SLA tracking, and adds an entry to the activity history. |
| The team investigates. | Keeps comments and supporting files with the incident. A scheduled check evaluates SLA warnings and breaches every minute. |
| A fix goes live. | Records resolution. If the symptoms return, the team can reopen the incident before closing it. |
| A manager reviews the response. | Shows incident counts by severity and status, service health, SLA alerts, and average resolution time. |

The [workflow rules](src/main/java/com/incidentplatform/incident/entity/IncidentStatus.java) distinguish **resolved** from **closed**. A resolved incident can reopen. A closed incident is final. The API rejects an invalid transition such as moving directly from open to resolved with HTTP 409.

## Architecture

The backend is a **modular monolith**. One Spring Boot application contains separate packages for incidents, identity, teams, services, SLA tracking, audit, notifications, and dashboard queries. This keeps deployment simple and lets related database writes share a transaction. The React client lives in a [separate repository](https://github.com/Abdellah0x1/Incident-Management-frontend).

```mermaid
flowchart TD
    UI["React and TypeScript client"] -->|HTTP and JSON| API
    subgraph App["Spring Boot application"]
        API["Spring Security and REST controllers"] --> Core["Incident workflow"]
        API --> Identity["Accounts and teams"]
        API --> Reads["Dashboard and search"]
        Core -->|Spring events| Listeners["SLA, audit and notification listeners"]
        Timer["Scheduled SLA check"] -->|Warning and breach events| Listeners
        Core --> Files["Attachment storage interface"]
    end
    Identity --> DB[("PostgreSQL")]
    Reads --> DB
    Core --> DB
    Listeners --> DB
    Timer --> DB
    Files --> Objects[("MinIO")]
```

### Follow a status change through the code

1. [IncidentController](src/main/java/com/incidentplatform/incident/controller/IncidentController.java) accepts `PATCH /api/incidents/{id}/status` after Spring Security checks the caller's role.
2. [IncidentService](src/main/java/com/incidentplatform/incident/service/IncidentService.java) checks the transition, records timestamps, saves the incident, and publishes a status-change event.
3. The [SLA](src/main/java/com/incidentplatform/sla/listener/SlaLifeCycleListener.java), [audit](src/main/java/com/incidentplatform/audit/listener/ActivityLogListener.java), and [notification](src/main/java/com/incidentplatform/notification/listener/NotificationListener.java) listeners handle their own updates before the transaction commits.

## Engineering decisions

| Decision | Benefit and trade-off |
| --- | --- |
| **Synchronous domain events** | Each listener owns its part of the workflow. A failed listener can roll back the database transaction, which keeps records consistent but makes the request depend on every listener succeeding. |
| **Separate file storage from incident records** | [AttachmentService](src/main/java/com/incidentplatform/incident/service/AttachmentService.java) stores metadata and the object key in PostgreSQL. [MinIO](src/main/java/com/incidentplatform/incident/storage/MinioFileStorageService.java) holds the file bytes. A database rollback cannot undo an object upload, so failures can leave an orphaned file. |
| **Compute dashboard metrics in the database** | [DashboardService](src/main/java/com/incidentplatform/dashboard/service/DashboardService.java) combines grouped counts and averages. The browser receives a compact summary, while each refresh incurs database work. |
| **Serialize changes to administrator access** | Two administrators could each see two active admins and disable one another. A [PostgreSQL transaction lock](src/main/java/com/incidentplatform/identity/service/AccountLifecycleService.java) makes the second request wait and recheck authority. This trades some write concurrency for a guarantee that an active administrator remains. |

### Account lifecycle

When an engineer leaves, an administrator can deactivate the account and review its outstanding assignments. Past comments, incident ownership, and audit entries still identify the original contributor.

The backend issues a signed JWT in an HttpOnly cookie. The token contains a user ID and a session version. Deactivation increments the stored version. On the next authenticated request, the [session check](src/main/java/com/incidentplatform/common/security/UserDetailsServiceImpl.java) compares both versions and checks the account state. Reactivation requires a new login on every device. The cost is a database lookup per authenticated request.

[Account management API and upgrade guide](docs/operations.md#account-lifecycle-and-the-v2-upgrade)

## Tests

The latest verified backend run passed **66 unit tests and 27 integration tests**. The integration suite starts disposable PostgreSQL databases with Testcontainers, applies Flyway migrations, and exercises the API over HTTP. The HTTP tests replace file storage with a test double.

| Question | Test evidence |
| --- | --- |
| Can two admins disable one another concurrently? Do old cookies work after reactivation? | [Account lifecycle and concurrency tests](src/test/java/com/incidentplatform/AccountLifecycleIT.java) |
| Does a failed incident creation leave partial records? | [HTTP workflow and rollback tests](src/test/java/com/incidentplatform/BackendApplicationIT.java) |
| Does the schema upgrade preserve existing users, memberships, and incident evidence? | [Populated database migration test](src/test/java/com/incidentplatform/PostgresMigrationIT.java) |
| Does restarting the application create another administrator? | [Bootstrap and restart test](src/test/java/com/incidentplatform/RuntimeBootstrapIT.java) |

Run the full suite with **JDK 21 and Docker**. It needs no local database or `.env` file.

```sh
sh ./mvnw verify
```

On Windows PowerShell, use `.\mvnw.cmd verify`. See [test commands and reports](docs/operations.md#running-the-tests) for the separate suites.

## Run locally

1. Install Docker with Compose. From this repository, copy [`.env.example`](.env.example) to `.env` if you do not already have one. Fill in PostgreSQL, MinIO, and JWT settings using the [setup guide](docs/operations.md#local-development).
2. For an empty database, configure the [one-time administrator](docs/operations.md#first-administrator). Run the commands below, verify login, then remove the temporary bootstrap settings and recreate the backend container.

   ```sh
   docker compose config --quiet
   docker compose up --build -d
   ```

3. Check [API health](http://localhost:8080/actuator/health) and explore [Swagger UI](http://localhost:8080/swagger-ui.html). The first build compiles MinIO from pinned source and may take several minutes.
4. Start the [React client](https://github.com/Abdellah0x1/Incident-Management-frontend) with `npm ci` and `npm run dev`. Open [localhost:5173](http://localhost:5173), create a service, and walk through the checkout incident above.

## Current limits

Roles currently apply across the organization. Team-scoped permissions and tighter access to investigation files are planned. The [SLA tests](src/test/java/com/incidentplatform/sla/service/SlaServiceTest.java) also document a timing gap where an action just after its deadline can count as on time until the next scheduled check. Use synthetic data for demonstrations.
