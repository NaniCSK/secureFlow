# SecureFlow — Event-Driven Architecture

## 1. Overview

Services announce what happened by publishing **events** to Kafka instead of calling each other.
The producer doesn't know who listens; consumers react in their own time.

| Producer | Topic | Events |
|---|---|---|
| Project Service | `secureflow.project-events` | `ProjectCreated`, `TaskAssigned` |
| User Service | `secureflow.user-events` | `UserInvited`, `RoleChanged` |

| Consumer | Group | Does |
|---|---|---|
| Notification Service | `notification-service` | Saves in-app notifications and an audit log (`notification_db`) |

Kafka runs from `docker-compose.yml` (`apache/kafka:4.1.0`, KRaft mode, `localhost:9092`).

## 2. Event flow

```mermaid
flowchart LR
    client([Client / API Gateway])

    subgraph PS[Project Service]
        ps_db[(project_db)]
        ps_pub[KafkaEventPublisher<br/>AFTER_COMMIT]
    end

    subgraph US[User Service]
        us_db[(user_db)]
        us_pub[KafkaEventPublisher<br/>AFTER_COMMIT]
    end

    subgraph K[Kafka]
        pe[[secureflow.project-events<br/>3 partitions, key = projectId]]
        ue[[secureflow.user-events<br/>3 partitions, key = userId]]
        pdlt[[secureflow.project-events.DLT]]
        udlt[[secureflow.user-events.DLT]]
    end

    subgraph NS[Notification Service]
        listener[SecureFlowEventsListener]
        svc[NotificationService<br/>one DB transaction]
        ns_db[(notification_db<br/>notifications · audit_events · processed_events)]
    end

    client -->|create project / assign task| PS
    client -->|create user / change roles| US
    PS --> ps_db --> ps_pub -->|ProjectCreated, TaskAssigned| pe
    US --> us_db --> us_pub -->|UserInvited, RoleChanged| ue
    pe --> listener
    ue --> listener
    listener --> svc --> ns_db
    listener -.->|broken message or retries exhausted| pdlt
    listener -.-> udlt
```

One event, end to end (`TaskAssigned`):

1. `PATCH /api/tasks/{id}/assignment` → Project Service saves the new assignee and **commits**.
2. After the commit, `KafkaEventPublisher` sends the event with key = `projectId`.
3. Kafka appends it to one partition (same project → same partition → same order).
4. Notification Service reads it, and in **one transaction**: checks `processed_events`, writes `audit_events`,
   writes the notifications, records the `eventId`.
5. Spring commits the consumer offset.

## 3. Event envelope

Every event has the same outer shape; only `payload` differs.

| Field | Meaning |
|---|---|
| `eventId` | UUID, new for every event. Used to detect duplicates (idempotency) and for tracing |
| `eventType` | e.g. `TaskAssigned` |
| `eventVersion` | `1`. Raised only for breaking payload changes |
| `occurredAt` | UTC ISO-8601 time it happened |
| `organizationId` | Tenant |
| `actorUserId` | Profile ID of who performed the action |
| `correlationId` | Request ID from the gateway (not wired yet, `null`) |
| `payload` | Event-specific data, below |

## 4. Payloads

| Event | Topic / key | Payload |
|---|---|---|
| `ProjectCreated` | project-events / `projectId` | `projectId`, `projectName`, `ownerUserId`, `status` |
| `TaskAssigned` | project-events / `projectId` | `taskId`, `taskTitle`, `projectId`, `projectName`, `assigneeUserId`, `previousAssigneeUserId` (nullable) |
| `UserInvited` | user-events / `userId` | `userId`, `name`, `organizationName`, `roles` |
| `RoleChanged` | user-events / `userId` | `userId`, `previousRoles`, `newRoles` |

Example on the wire:

```json
{
  "eventId": "d3433537-f650-4840-a796-a7059d5c3535",
  "eventType": "TaskAssigned",
  "eventVersion": 1,
  "occurredAt": "2026-12-07T22:02:47.912Z",
  "organizationId": "2b2f3d15-c7d7-4f5d-a225-c218556c00d0",
  "actorUserId": "878edf55-24a0-4314-8391-e0c24c3da1cc",
  "correlationId": null,
  "payload": {
    "taskId": "85f3c485-fb1d-4c02-bbbf-f6a30b83849f",
    "taskTitle": "Implement authentication module",
    "projectId": "e8c956b4-7f74-434a-ab02-02064a6f6898",
    "projectName": "New Test project",
    "assigneeUserId": "94a76b2e-249d-484d-89f9-32a96a706327",
    "previousAssigneeUserId": "878edf55-24a0-4314-8391-e0c24c3da1cc"
  }
}
```

Events are published only for **real changes**: assigning a task to its current assignee, or setting
the roles a user already has, publishes nothing.

## 5. Design decisions

- **Partition key = `projectId` (not `taskId`).** Kafka keeps order only within a partition. With
  `projectId`, every event of one project lands in the same partition, so "project created" is always
  read before "task assigned" in it. User events use `userId` for the same reason.
- **`eventId` on every event.** Kafka can deliver a message more than once; the consumer records
  `eventId`s it has handled and skips repeats.
- **IDs only, no emails.** An email can change between the event and the notification. The event
  carries the user ID; Notification Service looks up the current email when it sends one (later).
- **`eventVersion`.** Adding a field is safe (consumers ignore unknown fields, "tolerant reader").
  Removing or renaming one is breaking: that needs version 2.
- **JSON is the contract, no shared classes.** Producers send plain JSON without Java type headers
  (`spring.json.add.type.headers=false`). Notification Service maps it into its **own** records, so
  services can be released independently.
- **Producers own their topics.** Each producer declares its topic (`KafkaTopicConfig`, 3 partitions).
  Consumers may not create topics (`allow.auto.create.topics=false`); otherwise the first consumer to
  start would create it with the broker default of 1 partition.

## 6. Producing: send after commit

Services publish an `OutgoingEvent` with Spring's `ApplicationEventPublisher` inside the business
transaction. `KafkaEventPublisher` handles it with
`@TransactionalEventListener(phase = AFTER_COMMIT)`, so a rolled-back change never produces an event.
Producer settings: `acks=all`, `max.block.ms=5000` (fail fast when Kafka is down).

## 7. Consuming

- One consumer group, `notification-service`. Each partition is read by one instance of the group, and
  the group's **committed offset** is stored in Kafka, so a restart continues where it stopped.
- `auto-offset-reset=earliest`: a brand-new group starts from the oldest event.
- Values are read as strings and parsed by the service itself.

## 8. Failure handling (dead-letter topics)

| Failure | Example | Handling |
|---|---|---|
| **Permanent**: the message itself is broken | Invalid JSON, missing `eventVersion`, `TaskAssigned` without a payload | No retry. Straight to `<topic>.DLT` |
| **Temporary**: something around it is down | Database unavailable | 3 attempts, 1 s apart, then `<topic>.DLT` |

- `DefaultErrorHandler` with `DeadLetterPublishingRecoverer`; `JacksonException` and
  `InvalidEventException` are marked not retryable.
- A dead-lettered record keeps its **partition number**, so a project's failed events stay in order.
- Headers explain the failure: `kafka_dlt-exception-message`, `kafka_dlt-exception-cause-fqcn`,
  `kafka_dlt-original-topic`, `kafka_dlt-original-offset`, `kafka_dlt-original-consumer-group`.
- Spring Kafka's default (without this) retries 10 times and then **skips and logs**: the event is lost.

## 9. Idempotency and the audit log

Kafka guarantees **at-least-once** delivery: if the service crashes after saving but before the offset
commit, the event is delivered again. Notification Service makes the *effect* happen exactly once:

```
BEGIN
  if eventId in processed_events → skip (duplicate)
  insert audit_events row
  insert notification(s)
  insert processed_events(eventId)
COMMIT
```

Everything is one transaction, so there is never "notified but not recorded" (duplicate later) or
"recorded but not notified" (lost). `processed_events.event_id` is the primary key, so two instances
racing on the same event cannot both commit; the loser rolls back, is retried and is then skipped.

`audit_events` keeps **every** consumed event (any type, raw payload, topic, actor, time) for "who did
what, when" across services. `ProjectCreated` and unknown future types are audited without a
notification.

| Event | Notification |
|---|---|
| `TaskAssigned` | `TASK_ASSIGNED` to the assignee, `TASK_REASSIGNED_AWAY` to the previous assignee |
| `UserInvited` | `USER_INVITED` welcome to the new user |
| `RoleChanged` | `ROLE_CHANGED` to the user, with old and new roles |
| `ProjectCreated` | none (audit only) |

## 10. Verifying locally

```powershell
# What is on a topic (from the start)
docker exec -it secureflow-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic secureflow.project-events --from-beginning --property print.key=true

# Dead letters with their error headers
docker exec -it secureflow-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic secureflow.project-events.DLT --from-beginning --property print.headers=true

# Consumer group position and lag
docker exec secureflow-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group notification-service

# Replay everything (stop notification-service first): duplicates are skipped
docker exec secureflow-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --group notification-service --all-topics --reset-offsets --to-earliest --execute
```

Tested by hand: publish after commit, consumer group offsets across restarts, invalid JSON to the DLT,
and a full replay where only new events were processed (`Duplicate event … skipped` for the rest).
Unit tests: `NotificationServiceTest` (notification-service), `UserServiceEventsTest` (user-service).

## 11. Known limitations

- **Events can be lost when Kafka is down.** The event is sent after the database commit; if Kafka is
  unreachable, `send()` fails after `max.block.ms` (5 s), the API still returns success and the event
  is gone. Seen in testing: an assignment saved with no `TaskAssigned` on the topic.
  **Fix: the outbox pattern.** Save the event in an `outbox` table in the **same transaction** as the
  business change; a scheduled job sends unsent rows to Kafka and marks them sent. The job may send a
  row twice (crash between send and mark), which is safe because consumers deduplicate by `eventId`.
- **The DLT itself can hold duplicates** (a replay dead-letters the same broken record again). Whoever
  replays the DLT relies on the same `eventId` check.
- **No email sending yet.** Notifications are stored in-app only; email needs a user-service lookup
  (current email by user ID) and is a retryable step.
- `correlationId` is not propagated from the gateway yet.
