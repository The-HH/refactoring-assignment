# Notification Dispatch Service

Simulates email, SMS and push delivery, records outcomes and enforces recipient and failure limits. [Assignment](ASSIGNMENT.md)

## Run locally

Use JDK 21 and the checked-in Gradle 9.9.3 wrapper. Spring Boot 4.2.0 runs with embedded Jetty. The default instance listens on port 8080 and starts with an empty in-memory H2 database.

```powershell
.\gradlew.bat build
.\gradlew.bat bootRun
```

On Unix, use `./gradlew`. After building, you can also run `java -jar build/libs/homework-0.0.1-SNAPSHOT.jar`.

## API

All paths start with `/api/legacy/notifications`.

| Request | Behavior |
|---|---|
| `POST /send` | Takes `type`, `target` and `payload`. Returns the stored dispatch on success. |
| `GET /latest` | Returns the dispatch with the highest ID, or an empty response. |
| `GET /history` | Returns up to 20 dispatches in descending ID order. |
| `PATCH /{id}` | Updates the stored payload and timestamp without resending. An empty string clears the payload. |

```powershell
$body = '{"type":"EMAIL","target":"buyer@example.com","payload":"Hello"}'
Invoke-RestMethod http://localhost:8080/api/legacy/notifications/send -Method Post -ContentType 'application/json' -Body $body
```

Blocked recipients and recipients with three recorded attempts in the past minute are rejected before insertion. The blocklist table `blocked_recipient` uses trimmed, lowercase recipients for exact matching. The legacy case-insensitive `blocked` substring rule still applies.

A successful delivery (`S`) resets the global failure count. Three consecutive delivery failures (`E`) pause sending until the circuit state is reset. Eligible attempts during the pause are recorded as `R`. Unsupported types with a closed circuit are recorded as `U`.

Responses use epoch-millisecond timestamps for dispatches and structured error codes for failures. Dispatch rejections retain HTTP 500 for legacy compatibility. Invalid requests return 400 and a PATCH for an unknown ID returns 404.

## Design choices

Spring Boot replaces the XML-configured WAR with a self-contained JAR and manages Spring, Jackson, Jakarta Servlet, H2 and test library versions. The Java toolchain moved from 7 to 21, Gradle from 7.6.4 to 9.9.3 and JUnit 4 to Jupiter. Exact declarations are in [build.gradle](build.gradle).

`JdbcTemplate` keeps the lock, rate-limit query and counter updates explicit. The schema has few relationships to map, and JPA would still need database-specific queries. A shared database lock serializes dispatches across instances and keeps outcome and counter writes in one transaction. The lock spans simulated delivery, so real network calls would require revisiting that boundary.

Flyway applies versioned SQL at startup and can baseline a matching legacy schema. The backfill and H2 clock alias already use database-specific SQL, so a Liquibase changelog would add a layer with little portability benefit.

## Migrate existing data

Rehearse on a copy. For an H2 1.4.196 file, export with the old engine and import into H2 2.5.252. Use `SCRIPT NODATA` to compare `NTF_TX` with V1 in the [migration scripts](src/main/resources/db/migration). If the schema matches and Flyway has no history, configure Flyway against that database and run `flyway -baselineVersion=1 baseline`. Startup applies V2 through V4 and preserves the dispatch records. The database account needs permission to create the clock alias.

## Tests

`build` runs the unit and integration suites. They verify status codes, sending policies, concurrent requests, rollback, API behavior and migration of existing history. The last Java 21 run passed 28 cases. Flyway warned that H2 2.5.252 is newer than its verified version. Both migration tests passed.

For a separate HTTP check, start a fresh default instance and run `postman collection run refactoring-assignment.postman_collection.json`. The [collection](refactoring-assignment.postman_collection.json) covers send, latest and history.
