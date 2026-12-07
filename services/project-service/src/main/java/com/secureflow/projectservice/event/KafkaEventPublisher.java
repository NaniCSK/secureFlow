package com.secureflow.projectservice.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// Sends events to Kafka only after the database transaction has committed.
@Component
public class KafkaEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaEventPublisher.class);

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public KafkaEventPublisher(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOutgoingEvent(OutgoingEvent event) {
        // send() returns immediately; the result arrives later in the future.
        kafkaTemplate.send(event.topic(), event.key(), event.envelope())
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Failed to publish {} {}",
                                event.envelope().eventType(), event.envelope().eventId(), ex);
                    } else {
                        log.info("Published {} {} to {}-{} @ offset {}",
                                event.envelope().eventType(),
                                event.envelope().eventId(),
                                result.getRecordMetadata().topic(),
                                result.getRecordMetadata().partition(),
                                result.getRecordMetadata().offset());
                    }
                });
    }
}