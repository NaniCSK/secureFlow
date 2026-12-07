package com.secureflow.projectservice.event;

// An event waiting to be sent to Kafka after the transaction commits.
public record OutgoingEvent(
        String topic,
        String key,              // decides the partition (projectId for project events)
        EventEnvelope<?> envelope
) {
}