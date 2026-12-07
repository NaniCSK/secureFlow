package com.secureflow.notificationservice.entity;

import com.secureflow.notificationservice.event.IncomingEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// Audit log: one row per event consumed, of every type, with its raw payload.
// Answers "who did what, when" across services without asking each service.
@Entity
@Table(name = "audit_events")
public class AuditEvent {

    @Id
    private UUID eventId;

    @Column(nullable = false)
    private String eventType;

    @Column(nullable = false)
    private int eventVersion;

    @Column(nullable = false)
    private String sourceTopic;

    private UUID organizationId;

    private UUID actorUserId;

    private Instant occurredAt;     // when it happened (producer's clock)

    @Column(columnDefinition = "text")
    private String payload;         // raw JSON, kept as received

    @Column(nullable = false)
    private Instant receivedAt;     // when this service recorded it

    protected AuditEvent() {
        // for JPA
    }

    public AuditEvent(IncomingEvent event, String sourceTopic) {
        this.eventId = event.eventId();
        this.eventType = event.eventType();
        this.eventVersion = event.eventVersion();
        this.sourceTopic = sourceTopic;
        this.organizationId = event.organizationId();
        this.actorUserId = event.actorUserId();
        this.occurredAt = event.occurredAt();
        this.payload = event.payload() != null ? event.payload().toString() : null;
        this.receivedAt = Instant.now();
    }

    public UUID getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public int getEventVersion() { return eventVersion; }
    public String getSourceTopic() { return sourceTopic; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getActorUserId() { return actorUserId; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getPayload() { return payload; }
    public Instant getReceivedAt() { return receivedAt; }
}
