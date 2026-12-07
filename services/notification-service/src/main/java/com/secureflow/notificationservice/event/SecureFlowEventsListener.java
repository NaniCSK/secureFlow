package com.secureflow.notificationservice.event;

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

        notificationService.handle(event, record.topic());
    }
}
