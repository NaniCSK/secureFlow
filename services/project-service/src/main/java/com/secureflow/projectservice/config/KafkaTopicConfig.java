package com.secureflow.projectservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

// Declares the Kafka topics this service writes to.
// On startup Spring's KafkaAdmin creates any topic that doesn't exist yet
// (and leaves existing ones alone).
@Configuration
public class KafkaTopicConfig {

    // One place for the name, so the producer and the topic can't drift apart.
    public static final String PROJECT_EVENTS_TOPIC = "secureflow.project-events";

    @Bean
    public NewTopic projectEventsTopic() {
        return TopicBuilder.name(PROJECT_EVENTS_TOPIC)
                .partitions(3)  // up to 3 consumers in a group can read in parallel
                .replicas(1)    // only 1 broker locally; use 3 in production
                .build();
    }
}