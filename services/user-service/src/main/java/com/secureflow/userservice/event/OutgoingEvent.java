package com.secureflow.userservice.event;

// An event waiting to be sent to Kafka after the transaction commits.
public record OutgoingEvent(
        String topic,
        String key,              // decides the partition (userId for user events)
        EventEnvelope<?> envelope
) {
}