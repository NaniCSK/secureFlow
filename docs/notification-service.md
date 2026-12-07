# SecureFlow — Notification Service Documentation

## 1. Overview

The Notification Service consumes SecureFlow's Kafka events and turns them into in-app notifications
and an audit log. It has no public API yet; it only reacts to events.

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
| `config/KafkaErrorConfig` | Retry (3 attempts, 1 s apart) and dead-letter publishing; declares the DLTs |
| `event/*Payload` | The service's own copies of the event payloads |

## 3. Tables

| Table | Contents |
|---|---|
| `notifications` | `recipient_user_id` (profile ID), `type`, `message`, `event_id`, `created_at` |
| `audit_events` | Every consumed event: type, version, topic, organization, actor, time, raw payload |
| `processed_events` | `event_id` (primary key) of every handled event, for idempotency |

## 4. Running

```powershell
docker exec -it secureflow-postgres psql -U secureflow -d postgres -c "CREATE DATABASE notification_db;"
```

IntelliJ run configuration:

- Environment variables: `DB_USERNAME`, `DB_PASSWORD` (same as the other services)
- VM options: `-Duser.timezone=Asia/Kolkata` (Postgres rejects the JVM default name `Asia/Calcutta`)

Kafka must be running (`docker compose up -d`). Start the producers (Project Service, User Service)
at least once so their topics exist with 3 partitions; this service never creates topics.

## 5. Testing

```bash
./mvnw test -Dtest=NotificationServiceTest
```

`NotificationServiceTest` covers new vs duplicate events, each event type's notifications, audit-only
events, unknown event types and invalid events. `NotificationServiceApplicationTests.contextLoads`
needs a running PostgreSQL and Kafka.
