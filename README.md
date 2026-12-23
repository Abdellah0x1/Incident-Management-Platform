# Incident Management Platform

A full-stack application that helps engineering teams coordinate service outages. Responders can see **who owns the incident, when a response is due, and what changed**. Managers can track active incidents, missed deadlines, and average resolution time across services.

**Java 21 · Spring Boot 4 · PostgreSQL · React 19 · TypeScript · Docker**

[Web client](https://github.com/Abdellah0x1/Incident-Management-frontend) · [Architecture](#architecture) · [Engineering decisions](#engineering-decisions) · [Backend tests](#tests) · [Run locally](#run-locally)

This repository contains the Spring Boot API. Two examples worth exploring are [how a status change updates three parts of the system](#follow-a-status-change-through-the-code) and [how the API revokes access across devices without losing incident history](#account-lifecycle).

## What happens during an outage?

Customers start seeing timeouts at checkout. A responder opens a high-severity incident for the payment service and assigns it to an engineer. The service-level agreement (SLA) rule for that severity sets deadlines for first response and resolution.

| During the incident | What the platform does |
| --- | --- |
| The engineer acknowledges the incident. | Records the response time, updates SLA tracking, and adds an entry to the activity history. |
| The team investigates. | Keeps comments and supporting files with the incident. A scheduled check evaluates SLA warnings and breaches every minute. |
| A fix goes live. | Records resolution. If the symptoms return, the team can reopen the incident before closing it. |
| A manager reviews the response. | Shows incident counts by severity and status, service health, SLA alerts, and average resolution time. |

The [workflow rules](src/main/java/com/incidentplatform/incident/entity/IncidentStatus.java) distinguish **resolved** from **closed**. A resolved incident can reopen. A closed incident is final. The API rejects an invalid transition such as moving directly from open to resolved with HTTP 409.

## Architecture

The backend is a **modular monolith**. One Spring Boot application groups code by business function. That keeps deployment simple and lets related database writes share a transaction. The trade-off is that a change to one module requires redeploying the entire API.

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
| **Protect the last administrator** | If the last two admins try to disable one another, a [PostgreSQL transaction lock](src/main/java/com/incidentplatform/identity/service/AccountLifecycleService.java) makes the second request wait and recheck authority. This serializes account changes but keeps an administrator active. |

### Account lifecycle

When an engineer leaves, an administrator can deactivate the account and review its outstanding assignments. Past comments, incident ownership, and audit entries still identify the original contributor.

Each signed JWT carries a user ID and a session version in an HttpOnly cookie. Deactivation increments the version in PostgreSQL. The [next request](src/main/java/com/incidentplatform/common/security/UserDetailsServiceImpl.java) fails because the versions differ. Even after reactivation, every device needs a fresh login. This costs one database lookup to validate each session.

[Account management API and upgrade guide](docs/operations.md#account-lifecycle-and-the-v2-upgrade)

### Service ownership

A payment service can have one accountable team and several supporting teams. The [ownership API](docs/service-ownership.md) lets a platform admin transfer responsibility without changing health or moving incident history. Each change and its audit entry commit together. The database prevents deletion of referenced teams, while the API explains which dependency needs attention.

### Public incident history and private investigations

A lead in Payments can close a Payments incident while seeing only the public details and timeline in Orders. The [access policy](src/main/java/com/incidentplatform/incident/access/IncidentAccessPolicy.java) checks the stored primary service and current memberships on each request. [Incident capabilities](docs/incident-access.md) describe what the client can show. Every write checks the current team role. A responder on a supporting team can investigate an outage, while closing it requires a lead on an owning or supporting team.

## Tests

The integration suite starts disposable PostgreSQL databases with Testcontainers, applies Flyway migrations, and exercises the API over HTTP. The HTTP tests replace file storage with a test double.

| Question | Test evidence |
| --- | --- |
| Can two admins disable one another concurrently? Do old cookies work after reactivation? | [Account lifecycle and concurrency tests](src/test/java/com/incidentplatform/AccountLifecycleIT.java) |
| Can someone still download evidence or see private alerts after leaving a team? | [Incident visibility tests](src/test/java/com/incidentplatform/IncidentReadIT.java) |
| Can an old tab still assign work after a membership change? | [Command authorization and race tests](src/test/java/com/incidentplatform/IncidentCommandIT.java) |
| Does a failed incident creation leave partial records? | [HTTP workflow and rollback tests](src/test/java/com/incidentplatform/BackendApplicationIT.java) |
| Does the schema upgrade preserve existing users, memberships, and incident evidence? | [Populated database migration test](src/test/java/com/incidentplatform/PostgresMigrationIT.java) |
| Can a service change owners while another admin deletes a supporting team? | [Ownership, rollback and concurrency tests](src/test/java/com/incidentplatform/ServiceOwnershipIT.java) |
| Can someone lead Payments while only observing Orders? | [Team role and revocation tests](src/test/java/com/incidentplatform/TeamMembershipIT.java) |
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
4. Sign in as a platform admin and use the [service ownership example](docs/service-ownership.md#try-it-locally) to create a team and a service through Swagger UI. The web client still needs the owner picker.
5. Start the [React client](https://github.com/Abdellah0x1/Incident-Management-frontend) with `npm ci` and `npm run dev`. Open [localhost:5173](http://localhost:5173) to view the service.

## Current limits

Team membership management is scoped to each team. Incident writes use the current team and service mapping. The [public timeline](docs/incident-access.md#timeline) shows creation and legal status changes. The server checks investigation permissions before returning comments, attachment details, downloads, audit history or private alerts. The React client still needs to adopt the new timeline and optional counts. The [SLA tests](src/test/java/com/incidentplatform/sla/service/SlaServiceTest.java) also document a timing gap where an action just after its deadline can count as on time until the next scheduled check. Use synthetic data for demonstrations.
