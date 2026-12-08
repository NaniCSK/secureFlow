package com.secureflow.notificationservice.event;

import com.secureflow.notificationservice.logging.CorrelationIdFilter;
import org.slf4j.MDC;
import java.util.regex.Pattern;

import com.secureflow.notificationservice.config.KafkaTopics;
import com.secureflow.notificationservice.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

// Reads every event from the project and user topics.
// It only parses the envelope and hands it on; NotificationService does the work.
@Component
public class SecureFlowEventsListener {

    private static final Logger log = LoggerFactory.getLogger(SecureFlowEventsListener.class);

    private static final Pattern VALID_CORRELATION_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    private final JsonMapper jsonMapper;
    private final NotificationService notificationService;

    public SecureFlowEventsListener(JsonMapper jsonMapper, NotificationService notificationService) {
        this.jsonMapper = jsonMapper;
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = {KafkaTopics.PROJECT_EVENTS, KafkaTopics.USER_EVENTS})
    public void onEvent(ConsumerRecord<String, String> record) {

        log.info("Received {}-{} offset={} key={}",
                record.topic(), record.partition(), record.offset(), record.key());

        // Invalid JSON throws a JacksonException here: not retried, goes straight to the DLT.
        IncomingEvent event = jsonMapper.readValue(record.value(), IncomingEvent.class);

        // Log under the correlation ID of the request that caused the event, so one ID
        // follows a user action from the gateway through the producer to this consumer.
        boolean traced = event.correlationId() != null && VALID_CORRELATION_ID.matcher(event.correlationId()).matches();
        if (traced) {
            MDC.put(CorrelationIdFilter.MDC_KEY, event.correlationId());
        }
        try {
            notificationService.handle(event, record.topic());
        } finally {
            if (traced) {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            }
        }
    }
}
