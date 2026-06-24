# Appointment Event Module (OMOD)

A small, standalone OpenMRS module that publishes appointment **create / update / cancel** events to
an external, loosely coupled communication module — **without modifying OpenMRS core or the Bahmni
appointments module**.

## How it works

```
AppointmentsService (Bahmni)
   │   OpenMRS <advice> AOP — registered in config.xml, wraps the service at runtime
   ▼
AppointmentEventAdvice ──Event.fireAction(CREATED/UPDATED/VOIDED)──▶ Event module (ActiveMQ)
                                                                          │ subscribe
                                                          AppointmentEventListener (daemon thread)
                                                                          │ HTTP POST (async)
                                                                          ▼
                                                                 Communication module
```

1. **Capture** – `AppointmentEventAdvice` is attached to `AppointmentsService` through the
   `<advice>` element in [config.xml](omod/src/main/resources/config.xml). OpenMRS wraps the service
   with this advice at runtime, so no service code is touched.
2. **Publish** – after a mutating call succeeds, the advice fires an event onto the Event module's
   ActiveMQ broker. Mapping:
   | Service method | Event action |
   |---|---|
   | `validateAndSave` (new appointment) | `CREATED` |
   | `validateAndSave` (existing) / `reschedule` / `changeStatus` / `undoStatusChange` | `UPDATED` |
   | `changeStatus` / `changeStatusForAppointments` → status `Cancelled` | `VOIDED` (treat as delete) |

   > Bahmni appointments have **no hard delete** — cancelling is a status change. `VOIDED` is the
   > closest semantic to a delete for downstream consumers.
3. **Deliver** – `AppointmentEventListener` subscribes to those events and, on a daemon thread
   (authenticated context, off the request thread), loads the full appointment and `POST`s a flat
   JSON payload to the configured webhook URL.

This keeps OpenMRS and the communication module **temporally decoupled**: the appointment save
returns immediately; delivery happens asynchronously via the broker.

## Payload (FHIR R4)

The body is a FHIR R4 `Appointment` resource, sent as `Content-Type: application/fhir+json`. The
CREATED/UPDATED/VOIDED action travels in the `X-Event-Action` header so the body stays a clean FHIR
resource (a cancellation is also visible as `status: cancelled`).

```json
{
  "resourceType": "Appointment",
  "id": "…",
  "status": "booked",
  "description": "…",
  "start": "2026-06-24T09:00:00Z",
  "end": "2026-06-24T09:30:00Z",
  "serviceType": [{ "text": "General Medicine" }],
  "participant": [
    { "actor": { "reference": "Patient/…", "display": "John Doe" }, "status": "accepted" },
    { "actor": { "reference": "Location/…", "display": "Outpatient" }, "status": "accepted" }
  ]
}
```

Status mapping (OpenMRS/Bahmni → FHIR `Appointment.status`):

| OpenMRS | FHIR |
|---|---|
| Requested | pending |
| Scheduled | booked |
| CheckedIn | arrived |
| Completed | fulfilled |
| Cancelled | cancelled |
| Missed | noshow |
| WaitList | waitlist |

Headers: `Content-Type: application/fhir+json`, `Accept: application/fhir+json`,
`X-Event-Action: CREATED|UPDATED|VOIDED`, and `X-Organization-Key` when configured.

> The FHIR2 module (already in the distro) only translates core OpenMRS objects, not the Bahmni
> appointment model, so the resource is built explicitly by the listener.

## Build

```bash
cd appointment-event-omod
mvn clean package
# → omod/target/appointmentevent-omod-1.0.0-SNAPSHOT.omod
```

## Deploy

Drop the `.omod` into the running server's modules directory. For the Docker distro, mount it:

```yaml
# docker-compose override for the backend service
services:
  backend:
    volumes:
      - ./appointment-event-omod/omod/target/appointmentevent-omod-1.0.0-SNAPSHOT.omod:/openmrs/distribution/openmrs_modules/appointmentevent-1.0.0-SNAPSHOT.omod
```

(The exact modules path depends on the OpenMRS image; for the reference backend it is the
`openmrs_modules` directory of the distribution.)

Requires the **event** and **appointments** modules to be present — both already ship in this distro.

## Configure (after startup)

Set the global properties via **Administration → Settings** (or REST):

| Global property | Description |
|---|---|
| `appointmentevent.webhookUrl` | HTTP(S) endpoint of the communication module. Empty = no webhook call. |
| `appointmentevent.organizationKey` | Optional, sent as `X-Organization-Key`. |

## Notes for the project

- **No OpenMRS code changed** — integration is purely additive (a new module + AOP advice + a GP).
- **Async / resilient** — events go through ActiveMQ; delivery runs on a daemon thread and never
  breaks the appointment transaction (all failures are caught and logged).
- **FHIR mapping is isolated** in `FhirAppointmentMapper` (side-effect-free, no FHIR library), which
  keeps it unit-testable and maps cleanly onto the C4 level-3 component view.
- **ACK aware** — on a 2xx the listener inspects the response for a FHIR `OperationOutcome` error and
  logs it; non-2xx responses are logged with the response body.
- **Alternative consumption** — instead of the built-in webhook, the standalone communication module
  could subscribe to the ActiveMQ broker directly. The webhook is the simplest demoable path and
  mirrors the earlier frontend interceptor, but now server-side and covering cancellations too.
- **Tests** — `FhirAppointmentMapperTest` covers the status mapping, resource shape, participants and
  JSON escaping. Run with `mvn test`.
- **Not yet covered (next steps):** delivery retries / dead-letter handling and a consumer-side
  idempotency key (use `id` + `X-Event-Action`) — these map onto the sprint 3 resiliency deliverable.
```
