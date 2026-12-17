# Incident Management Platform backend

## Running the tests

Use JDK 21 and the Maven wrapper from this directory. Integration tests also
require a running Docker engine. The first run may download container images.

| Suite | PowerShell command | Reports |
| --- | --- | --- |
| Unit | `.\mvnw.cmd test` | `target/surefire-reports` |
| Integration | `.\mvnw.cmd "-DskipUnitTests=true" verify` | `target/failsafe-reports` |
| Both | `.\mvnw.cmd verify` | Both directories |

On Linux or macOS, use `./mvnw` in place of `.\mvnw.cmd`.

The HTTP suite starts the application on a random port, runs Flyway on empty
PostgreSQL and signs in through the real login endpoint. It replaces file
storage with a test double. The migration suite starts a separate database,
loads [the V1 fixture](src/test/resources/fixtures/v1.sql), then migrates to
the latest version and checks that legacy data survives a second run.
Testcontainers disposes of both databases. No local database, Compose stack,
MinIO server or `.env` file is required.

V1 stores a single global role per user. The `dual` account belongs to both
Payments and Orders. Team-specific roles and the Infrastructure support
relationship are reserved for PRs 05 and 06.

Tests tagged `legacy-gap` deliberately reproduce existing behavior. Update
the access assertions as PRs 09 and 10 restrict writes and private evidence.
The SLA cases record late actions counted as met before the next scan and
incident creation rolling back when a rule is missing.
