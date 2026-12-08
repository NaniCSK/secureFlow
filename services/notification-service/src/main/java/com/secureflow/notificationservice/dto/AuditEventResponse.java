package com.secureflow.notificationservice.dto;

import com.secureflow.notificationservice.entity.AuditEvent;

import java.time.Instant;
import java.util.UUID;

public record AuditEventResponse(
        UUID eventId,
        String eventType,
        int eventVersion,
        String sourceTopic,
        UUID organizationId,
        UUID actorUserId,
        Instant occurredAt,
        String payload,
        Instant receivedAt
) {
    public static AuditEventResponse from(AuditEvent a) {
        return new AuditEventResponse(a.getEventId(), a.getEventType(), a.getEventVersion(), a.getSourceTopic(),
                a.getOrganizationId(), a.getActorUserId(), a.getOccurredAt(), a.getPayload(), a.getReceivedAt());
    }
}
