# Homework - Notification Dispatch Service

Click **Use this template → Create a new repository**. Create a **private** repository under your own account and invite orion-homework-dev as a collaborator. Complete the assignment and send us your repository link. Please do not publish your solution or open a pull request against this template.

## Objective

Refactor the legacy code to a production ready solution for the notification dispatch service that is maintainable, readable, and scalable using modern practices.

This exercise is intended to be completed in approximately 4 hours.

The application sends `EMAIL`, `SMS`, and `PUSH` notifications, stores the outcome of those attempts, and enforces the operational safeguards already present in the system. 
The goal is to improve the design so the code is easier to understand, easier to extend, and more robust without changing the behavior that matters.

This is a design and refactoring exercise. The focus is on making a small system feel thoughtful, clean, and ready for change. 
It also acknowledges that existing API boundaries and persistence design may not be ideal and should be improved.

## System summary

The service is responsible for:

- sending notifications to different channels
- tracking the result of each attempt
- rejecting unsupported notification types
- rejecting blocked or rate-limited recipients
- recording failures and applying a simple rejection path after repeated problems

## Core expectations

The solution should be clear and defensible.

The project should demonstrate sound engineering judgment through:

- clear, readable code
- sensible use of current best practices
- no unnecessary complexity

## Behavior to preserve

The system must continue to support the existing notification types and operational safeguards:

- `EMAIL`
- `SMS`
- `PUSH`
- blocked or rate-limited recipients are rejected
- unsupported notification types fail clearly
- failures are tracked
- repeated failures eventually trigger a simple rejection path

## What matters most

We care about:

- correctness
- maintainability
- readability
- clear design decisions
- practical modernization
- scalability

## Development process

Please keep a record of the changes you make and why you make them. Preferably, use small, meaningful Git commits with messages that explain both the change and its rationale. Brief notes in the README can supplement the commit history, especially for trade-offs or alternatives you considered.

## Constraints

The solution must use Java and Spring Boot. You may upgrade the Java version and dependencies.

Everything else may be redesigned or rewritten, including the API, database schema, persistence approach, and project structure, provided the behavior described above is preserved.

Keep the solution proportional to the problem. The goal is to transform a small but messy system into something clean, understandable, and fit for future change.


## Bonus points

These are not required for the core task, but they can earn additional credit if included well:

- adding a update endpoint for notifications
- introducing a proper blacklist functionality to enforcement flow for blocked recipients

## Database migrations

Spring Boot runs Flyway on startup. An empty H2 database applies both
`V1__create_notification_history.sql` and `V2__initialize_dispatch_state.sql`.
The default in-memory H2 database loses its contents when the JVM exits and
starts empty on the next launch.

For an existing H2 database created by the legacy initializer:

1. Stop the old application and point the migration at a copy of the database first.
2. Inspect the existing schema, for example with H2's `SCRIPT NODATA`. Compare
   the `NTF_TX` columns, data types, nullability, and primary key with
   [V1](src/main/resources/db/migration/V1__create_notification_history.sql).
3. If the schema matches and Flyway has no history for it, explicitly register
   version 1 with the Flyway CLI. Supply the intended database URL and credentials
   through Flyway configuration or environment variables, then run
   `flyway -baselineVersion=1 baseline`.
4. Start the new application with the same database. V2 keeps the existing rows,
   installs the recipient/time index, seeds the global counts from history,
   and starts the ID sequence above the largest existing ID.

Automatic baselining is disabled by default. This ensures application startup
requires an explicit baseline for an existing schema with no Flyway history.
