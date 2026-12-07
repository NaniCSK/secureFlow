package com.secureflow.notificationservice.config;

// Topic names this service reads. They must match the producers' names exactly.
public final class KafkaTopics {

    public static final String PROJECT_EVENTS = "secureflow.project-events";
    public static final String USER_EVENTS = "secureflow.user-events";

    // Failed records go to "<topic>.DLT", same partition number.
    public static final String DLT_SUFFIX = ".DLT";

    private KafkaTopics() {
    }
}
