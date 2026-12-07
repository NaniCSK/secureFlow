package com.secureflow.notificationservice.event;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

// notification-service's OWN copy of the envelope.
// The payload stays as raw JSON until we know the eventType.
public record IncomingEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        UUID organizationId,
        UUID actorUserId,
        String correlationId,
        JsonNode payload
) {
}