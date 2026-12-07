package com.secureflow.notificationservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID recipientUserId;     // profile ID, same as in the event

    private UUID organizationId;

    @Column(nullable = false)
    private String type;              // e.g. TASK_ASSIGNED, TASK_REASSIGNED_AWAY

    @Column(nullable = false, length = 500)
    private String message;

    @Column(nullable = false)
    private UUID eventId;             // which event created it (useful for tracing)

    @Column(nullable = false)
    private Instant createdAt;

    protected Notification() {
        // for JPA
    }

    public Notification(UUID recipientUserId, UUID organizationId, String type, String message, UUID eventId) {
        this.recipientUserId = recipientUserId;
        this.organizationId = organizationId;
        this.type = type;
        this.message = message;
        this.eventId = eventId;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getRecipientUserId() { return recipientUserId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getType() { return type; }
    public String getMessage() { return message; }
    public UUID getEventId() { return eventId; }
    public Instant getCreatedAt() { return createdAt; }
}