# Notification Dispatch Service

The [assignment](ASSIGNMENT.md) asks for a more reliable and easier-to-maintain notification service while keeping its existing rules. The starting version already simulated email, SMS and push delivery, recorded outcomes and refused sends to blocked recipients, to recipients with too many recent attempts and after repeated delivery failures. Those rules still apply. Delivery is simulated.

## What changed from the starting version

| Before | What improved |
|---|---|
| Running the service required a separate web server. | The updated Java and Spring Boot application includes its web server in one package, making it easier to start and demonstrate. |
| The sending rules, channel handling and record keeping were grouped in one part of the application. | They now have separate responsibilities, so a change to one area is easier to understand and test. |
| One running copy of the service handled sends one at a time. | The shared database now applies the rules and saves results together across running copies. For example, when four requests for the same recipient arrive together, only three can be recorded within the one-minute window. |
| Several rejection reasons shared the same generic error response. | Calling systems now get a specific reason, such as a blocked recipient, too many recent attempts or sending paused after repeated failures. |
| Database setup created the original tables. | Versioned upgrades carry forward existing dispatch history and continue the counters from saved records. |

## Optional improvements delivered

- **Correct stored message text.** A calling system can update a message in the history. The recorded delivery outcome stays the same and editing never triggers a resend.
- **Manage blocked recipients.** An operator with database access can add or remove specific recipients. The original rule for recipient addresses containing `blocked` still applies.

## How it was checked

The original tests checked successful email delivery, blocked recipients, unsupported channels and the response to repeated failures. The expanded automated tests also check SMS and push, simultaneous requests, message corrections, the blocklist and upgrades with existing history. The Postman collection checks sending and reading the results as an external system would.

See the [technical README](README.md) for setup, API details and migration instructions. The default demo starts with an empty history each time the application is restarted.
