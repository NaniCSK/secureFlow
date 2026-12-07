package com.secureflow.notificationservice.config;

import com.secureflow.notificationservice.event.InvalidEventException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

@Configuration
public class KafkaErrorConfig {

    // Each DLT needs at least as many partitions as its main topic,
    // because a failed record goes to the SAME partition number there.
    @Bean
    public NewTopic projectEventsDlt() {
        return TopicBuilder.name(KafkaTopics.PROJECT_EVENTS + KafkaTopics.DLT_SUFFIX)
                .partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic userEventsDlt() {
        return TopicBuilder.name(KafkaTopics.USER_EVENTS + KafkaTopics.DLT_SUFFIX)
                .partitions(3).replicas(1).build();
    }

    // Spring Boot finds this bean and plugs it into every @KafkaListener.
    @Bean
    public DefaultErrorHandler errorHandler(KafkaOperations<?, ?> kafkaTemplate) {

        // When we give up: copy the record to "<its topic>.DLT", same partition.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + KafkaTopics.DLT_SUFFIX, record.partition()));

        // Temporary problems (e.g. database down): 3 attempts, 1 second apart, then the DLT.
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2));

        // A broken message stays broken: straight to the DLT, no retries.
        handler.addNotRetryableExceptions(JacksonException.class, InvalidEventException.class);

        return handler;
    }
}
