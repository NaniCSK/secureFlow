package com.secureflow.userservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

// Declares the Kafka topic this service writes to; KafkaAdmin creates it on startup.
@Configuration
public class KafkaTopicConfig {

    public static final String USER_EVENTS_TOPIC = "secureflow.user-events";

    @Bean
    public NewTopic userEventsTopic() {
        return TopicBuilder.name(USER_EVENTS_TOPIC)
                .partitions(3)  // key = userId, so one user's events stay in order
                .replicas(1)    // only 1 broker locally
                .build();
    }
}
