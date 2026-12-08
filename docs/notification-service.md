# SecureFlow — Notification Service Documentation

## 1. Overview

The Notification Service consumes SecureFlow's Kafka events and turns them into in-app notifications
and an audit log, and serves both to the frontend through two read-only, JWT-secured endpoints.

| Property | Value |
|---|---|
| Port | 8084 |
| Database | PostgreSQL, `notification_db` |
| Consumer group | `notification-service` |
| Topics read | `secureflow.project-events`, `secureflow.user-events` |
| Dead-letter topics | `secureflow.project-events.DLT`, `secureflow.user-events.DLT` |

How events, retries, dead letters and idempotency work is described in
[event-driven-architecture.md](event-driven-architecture.md).

## 2. Code

| Class | Role |
|---|---|
| `event/SecureFlowEventsListener` | `@KafkaListener` on both topics; parses the envelope |
| `service/NotificationService` | One transaction per event: duplicate check, audit row, notifications, processed marker |
| `service/NotificationQueryService` | Reads notifications and audit events with the caller's permissions |
| `controller/NotificationController` | `GET /api/notifications`, `GET /api/notifications/audit` |
| `client/UserServiceClient` | Looks up the caller (profile ID, organization, roles) via User Service's internal API |
| `config/KafkaErrorConfig` | Retry (3 attempts, 1 s apart) and dead-letter publishing; declares the DLTs |
| `event/*Payload` | The service's own copies of the event payloads |

## 3. API

Both endpoints need a valid JWT and accept `page` (from 0) and `size` (1–100).

| Endpoint | Who | Returns |
|---|---|---|
| `GET /api/notifications` | any active user | the caller's notifications, newest first |
| `GET /api/notifications/audit?eventType=TaskAssigned` | ORG_ADMIN (own organization), SUPER_ADMIN (all) | audit events, newest first; `eventType` optional |

Notifications are stored by **profile ID**, so the service converts the JWT's Auth ID with
User Service's `/internal/users/{authUserId}` (header `X-Internal-API-Key`).

## 4. Tables

| Table | Contents |
|---|---|
| `notifications` | `recipient_user_id` (profile ID), `type`, `message`, `event_id`, `created_at` |
| `audit_events` | Every consumed event: type, version, topic, organization, actor, time, raw payload |
| `processed_events` | `event_id` (primary key) of every handled event, for idempotency |

## 5. Running

```powershell
docker exec -it secureflow-postgres psql -U secureflow -d postgres -c "CREATE DATABASE notification_db;"
```

IntelliJ run configuration:

- Environment variables: `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `INTERNAL_API_SECRET`
  (same values as Project Service)
- VM options: `-Duser.timezone=Asia/Kolkata` (Postgres rejects the JVM default name `Asia/Calcutta`)

Kafka must be running (`docker compose up -d`). Start the producers (Project Service, User Service)
at least once so their topics exist with 3 partitions; this service never creates topics.

## 6. Testing

```bash
./mvnw test -Dtest="NotificationServiceTest,NotificationQueryServiceTest"
```

`NotificationServiceTest` covers new vs duplicate events, each event type's notifications, audit-only
events, unknown event types and invalid events. `NotificationQueryServiceTest` covers who may read
notifications and the audit log, and paging validation. `NotificationServiceApplicationTests.contextLoads`
needs a running PostgreSQL and Kafka.
