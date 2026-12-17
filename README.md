# Notification Dispatch Service

A Java 21 / Spring Boot service that sends `EMAIL`, `SMS` and `PUSH` notifications, records admitted delivery attempts and enforces recipient and channel safeguards. Rejections for blocked, suppressed or rate-limited recipients do not create dispatch records. The implementation uses simulated providers in local and test profiles; production providers are not included. See the [assignment](ASSIGNMENT.md).

## What changed from the original

| Original design | Current design | Why this is an improvement |
|---|---|---|
| XML-configured WAR with a legacy controller and one notification engine | Spring Boot application packaged as an executable JAR; controller, service, channel, domain and persistence code have separate roles | Configuration and dependency wiring use Spring Boot conventions, and each responsibility has a clear place. |
| H2 configured to imitate PostgreSQL | PostgreSQL connection configured by `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`; Flyway owns the schema changes | Runtime behavior uses real PostgreSQL locking and constraints rather than H2 compatibility mode. |
| Channel decisions and failure behavior coupled to the main engine | `ChannelRegistry` resolves `ChannelFactory` implementations into `NotificationChannel` adapters; limits are validated and configured in YAML | A channel implementation can be added without branching the dispatch service, and policy values are visible outside the code. |
| Shared failure state and generated IDs tied to application logic | PostgreSQL stores recipient, recipient/channel and per-channel state separately; dispatch IDs use database identity | State has the right scope, independent channels do not share one circuit breaker, and concurrent instances use database-backed coordination. |
| Short status strings and loosely structured failures | `DispatchStatus`, `FailureReason` and `ErrorCode` enums; RFC 9457 Problem Details at the API boundary | Outcomes are readable in code and responses tell clients whether to correct, retry or escalate a request. |
| RPC-style `/send`, `/history` and `/latest` endpoints | Versioned resource API: `POST /api/v1/dispatches`, `GET /api/v1/dispatches`, `GET /api/v1/dispatches/{id}` | Creation returns `201 Created` with a `Location`; reads use one consistent resource model. `limit` and exclusive `beforeId` support stable keyset pagination. |
| Raw request handling and exception details reaching HTTP responses | Bean Validation, explicit length and non-whitespace constraints, stable public error codes and sanitized diagnostics | Invalid requests fail at the API boundary, while internal/provider details stay out of responses. |
| Mutable attempt history | Dispatch records are append-only in the API and mapped as immutable in persistence | An outcome remains associated with the exact payload that was sent; a correction should create a new attempt. |
| Separately installed servlet container | Spring Boot's default embedded Tomcat | `bootRun` and the executable JAR include the server; no local Tomcat install or Docker is required. |

## Safeguards and trade-offs

- A blocked recipient is rejected before delivery. Recipient blocking is case-insensitive; admitted dispatch records preserve the recipient's original spelling.
- The default rate limit is three attempts per exact recipient in 60 seconds, across channels. The window includes its lower boundary, and a rejected request does not create a dispatch record.
- Repeated target failures are tracked per recipient and channel. Success clears an unsuppressed failure streak; after the configured threshold suppresses a pair, an operator must release it manually in the database. There is no API for releasing a suppressed pair.
- `CHANNEL_FAILURE` increments that channel's circuit-breaker counter and opens the circuit at its configured threshold. After the recovery time, one request can probe the channel. `SUCCESS` closes the circuit; another `CHANNEL_FAILURE` starts a new pause. `TARGET_FAILURE` resets the channel counter and closes the circuit. `UNKNOWN_FAILURE` does not increment the counter, but during a recovery probe it restarts the pause.
- Each delivery attempt and its state changes are written in one `READ_COMMITTED` transaction. The recipient lock serializes admission for that case-normalized recipient across channels; a channel-state lock serializes attempts for that channel across recipients and application instances. Both locks remain held during `adapter.deliver`, so slow providers can reduce throughput. The `lockHeldMs` log measures elapsed time from just before lock acquisition begins until transaction completion, including time waiting for locks; it is not the precise duration for which locks were held.

## Run locally

The application needs PostgreSQL. Set `DB_URL` to the database you intend to use; the application and Flyway use its `dispatch` schema. Flyway creates the schema and tables, so the database role must be allowed to create schemas and objects. The migration chain creates the original `ntf_tx` model, upgrades it to the PR #1 state, then creates the current schema and transfers the legacy data. For example, create a local database and role in `psql`:

```sql
CREATE ROLE dispatch LOGIN;
\password dispatch
CREATE DATABASE dispatch OWNER dispatch;
```

Set the connection values and run with the `local` profile. `bootRun` defaults to `local`; this profile activates `SimulatedChannelFactory`, which supplies the configured simulated delivery results. The current version relies on this profile to register the simulated channel provider.

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/dispatch'
$env:DB_USERNAME = 'dispatch'
$env:DB_PASSWORD = (Get-Credential -UserName 'dispatch' -Message 'Development database').GetNetworkCredential().Password
.\gradlew.bat bootRun
```

With `local` active, `EMAIL` returns `CHANNEL_FAILURE`, `SMS` returns `SUCCESS`, `PUSH` returns `TARGET_FAILURE` and `WHATSAPP` returns `UNKNOWN_FAILURE`. Provider results and per-channel thresholds are declared in [application.yaml](src/main/resources/application.yaml) and [application-local.yaml](src/main/resources/application-local.yaml). After Flyway applies migrations in the local profile, local callbacks clear dispatch/state tables and add one blocked-recipient example. `SimulatedChannelFactory` is restricted to local/test profiles. A production deployment must provide real `ChannelFactory` implementations and configuration.

## API

Create a dispatch:

```powershell
$body = '{"channel":"SMS","recipient":"device-1","payload":"Hello"}'
Invoke-RestMethod http://localhost:8080/api/v1/dispatches -Method Post `
  -ContentType 'application/json' -Body $body
```

The response contains an ID and a `Location` header. Read one attempt with `GET /api/v1/dispatches/{id}` or list recent attempts with `GET /api/v1/dispatches?limit=20`. The default limit is 20; the accepted range is 1–100. To continue, pass the last item ID from the previous page as an exclusive cursor, for example `GET /api/v1/dispatches?limit=20&beforeId=123`. The API trims and uppercases the channel, trims the recipient, and preserves the payload. Channel, recipient and payload must contain non-whitespace text; maximum lengths are 32, 255 and 4000 characters.

Typical outcomes use `400` for invalid input (including malformed cursors), `403` for blocked/suppressed recipients, `404` for a missing dispatch, `422` for unsupported channels or target failures, `429` for rate limits, `502` for channel failures, `503` while a circuit is open or for recognized database connection failures, and `500` for unexpected internal failures. Error responses use `application/problem+json`. A recorded failed attempt includes its `dispatchId`; technical details are logged without recipient or payload content.

## Tests and coverage

Run the unit and Spring integration tests without PostgreSQL:

```powershell
.\gradlew.bat clean test
```

Tests use an in-memory persistence fake and verify that no `DataSource` is registered. They cover service decisions, HTTP behavior, validation, channel configuration, logs and domain state. They do **not** execute Flyway SQL or verify real PostgreSQL locking and rollback behavior; the SQL-backed persistence adapter therefore has intentionally limited JaCoCo coverage. PostgreSQL behavior is checked separately against the local database rather than through Java tests that connect directly to a database.

JaCoCo runs with the test task and writes HTML and XML reports under `build/reports/jacoco/test/`.

## Main design references

- [Channel configuration](src/main/resources/application.yaml)
- [Original-schema migration](src/main/resources/db/migration/V1__create_original_notification_schema.sql)
- [PR #1 upgrade migration](src/main/resources/db/migration/V2__upgrade_to_pr1_schema.sql)
- [Legacy data transfer](src/main/resources/db/migration/V4__transfer_legacy_notification_data.sql)
- [Final-schema cleanup and admission function](src/main/resources/db/migration/V5__finalize_notification_schema.sql)
- [API controller](src/main/java/com/example/homework/notification/api/DispatchController.java)
- [Service entry point](src/main/java/com/example/homework/notification/service/DispatchService.java)
- [Dispatch transaction and safeguards](src/main/java/com/example/homework/notification/service/DispatchAttemptService.java)
