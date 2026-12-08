package com.secureflow.projectservice.event;

import com.secureflow.projectservice.logging.CorrelationIdFilter;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelope<T>(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        UUID organizationId,
        UUID actorUserId,
        String correlationId,
        T payload
) {

    public static <T> EventEnvelope<T> of(String eventType,
                                          UUID organizationId,
                                          UUID actorUserId,
                                          T payload) {
        return new EventEnvelope<>(
                UUID.randomUUID(),  // eventId: always new
                eventType,
                1,                  // eventVersion: all events start at 1
                Instant.now(),      // occurredAt
                organizationId,
                actorUserId,
                MDC.get(CorrelationIdFilter.MDC_KEY), // correlationId of the request that caused it (null outside a request)
                payload
        );
    }

}