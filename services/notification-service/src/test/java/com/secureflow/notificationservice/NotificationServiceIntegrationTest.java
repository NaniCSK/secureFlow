package com.secureflow.notificationservice;

import com.secureflow.notificationservice.client.UserServiceClient;
import com.secureflow.notificationservice.config.KafkaTopics;
import com.secureflow.notificationservice.dto.InternalUserResponse;
import com.secureflow.notificationservice.repository.AuditEventRepository;
import com.secureflow.notificationservice.repository.NotificationRepository;
import com.secureflow.notificationservice.repository.ProcessedEventRepository;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The consumer side of the event flow on real Kafka and PostgreSQL (Docker): events published to the
 * topics become audit rows and notifications exactly once, broken ones land in the dead-letter topic.
 */
@Testcontainers
@SpringBootTest(properties = {
        "jwt.secret=integration-test-secret-that-is-at-least-32-bytes",
        "user.service.internal-api-secret=unused",
        "DB_USERNAME=unused",
        "DB_PASSWORD=unused"
})
@AutoConfigureMockMvc
class NotificationServiceIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Container
    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.0");

    private static KafkaProducer<String, String> producer;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @MockitoBean
    private UserServiceClient userServiceClient;

    /** The producers own the main topics; this service only creates its DLTs (and never auto-creates). */
    @BeforeAll
    static void createTopicsAndProducer() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(KafkaTopics.PROJECT_EVENTS, 3, (short) 1),
                    new NewTopic(KafkaTopics.USER_EVENTS, 3, (short) 1))).all().get();
        }
        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    @AfterAll
    static void closeProducer() {
        producer.close();
    }

    private static void publish(String topic, String key, String value) throws Exception {
        producer.send(new ProducerRecord<>(topic, key, value)).get();
    }

    /** An envelope exactly as project-service / user-service serialize it. */
    private static String envelope(UUID eventId, String type, UUID organizationId, String payloadJson) {
        return """
                {"eventId":"%s","eventType":"%s","eventVersion":1,"occurredAt":"%s",
                 "organizationId":"%s","actorUserId":"%s","correlationId":"it-notify-000001","payload":%s}
                """.formatted(eventId, type, Instant.now(), organizationId, UUID.randomUUID(), payloadJson);
    }

    private static String taskAssigned(UUID assignee, String title) {
        return """
                {"taskId":"%s","taskTitle":"%s","projectId":"%s","projectName":"Apollo",
                 "assigneeUserId":"%s","previousAssigneeUserId":null}
                """.formatted(UUID.randomUUID(), title, UUID.randomUUID(), assignee);
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                fail("Timed out waiting for: " + what);
            }
            Thread.sleep(200);
        }
    }

    // ---- happy path ----

    @Test
    void taskAssignedBecomesAnAuditRowAndANotificationForTheAssignee() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID assignee = UUID.randomUUID();

        publish(KafkaTopics.PROJECT_EVENTS, "k1",
                envelope(eventId, "TaskAssigned", UUID.randomUUID(), taskAssigned(assignee, "Write the docs")));

        await("event processed", () -> processedEventRepository.existsById(eventId));
        assertTrue(auditEventRepository.findAll().stream().anyMatch(a -> a.getEventId().equals(eventId)));
        var mine = notificationRepository.findAll().stream().filter(n -> n.getRecipientUserId().equals(assignee)).toList();
        assertEquals(1, mine.size());
        assertTrue(mine.getFirst().getMessage().contains("Write the docs"));
    }

    @Test
    void redeliveredEventIsHandledOnlyOnce() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID assignee = UUID.randomUUID();
        String event = envelope(eventId, "TaskAssigned", UUID.randomUUID(), taskAssigned(assignee, "Once only"));

        publish(KafkaTopics.PROJECT_EVENTS, "k2", event);
        publish(KafkaTopics.PROJECT_EVENTS, "k2", event);   // at-least-once delivery: same event again
        // a later marker event on the same key/partition proves both copies were consumed
        UUID marker = UUID.randomUUID();
        publish(KafkaTopics.PROJECT_EVENTS, "k2",
                envelope(marker, "ProjectCreated", UUID.randomUUID(), "{\"projectId\":\"" + UUID.randomUUID() + "\"}"));

        await("marker processed", () -> processedEventRepository.existsById(marker));
        assertEquals(1, notificationRepository.findAll().stream()
                .filter(n -> n.getRecipientUserId().equals(assignee)).count());
        assertEquals(1, auditEventRepository.findAll().stream().filter(a -> a.getEventId().equals(eventId)).count());
    }

    // ---- poison messages ----

    @Test
    void brokenMessagesGoToTheDeadLetterTopicWithoutSideEffects() throws Exception {
        UUID noPayload = UUID.randomUUID();

        try (KafkaConsumer<String, String> dlt = dltConsumer()) {
            publish(KafkaTopics.USER_EVENTS, "bad-json", "{ this is not json");
            publish(KafkaTopics.USER_EVENTS, "no-payload", envelope(noPayload, "UserInvited", UUID.randomUUID(), "null"));

            Set<String> deadKeys = new java.util.HashSet<>();
            long deadline = System.currentTimeMillis() + 30_000;
            while (deadKeys.size() < 2 && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> r : dlt.poll(Duration.ofMillis(500))) {
                    deadKeys.add(r.key());
                }
            }
            assertEquals(Set.of("bad-json", "no-payload"), deadKeys);
        }
        // the transaction rolled back: no audit row, not marked processed
        assertFalse(processedEventRepository.existsById(noPayload));
        assertTrue(auditEventRepository.findAll().stream().noneMatch(a -> a.getEventId().equals(noPayload)));
    }

    // ---- reading notifications: only your own ----

    @Test
    void usersOnlySeeTheirOwnNotifications() throws Exception {
        UUID org = UUID.randomUUID();
        UUID adaProfile = UUID.randomUUID();
        UUID bobProfile = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        publish(KafkaTopics.PROJECT_EVENTS, "k3", envelope(eventId, "TaskAssigned", org, taskAssigned(adaProfile, "For Ada")));
        await("event processed", () -> processedEventRepository.existsById(eventId));

        mockMvc.perform(get("/api/notifications").with(caller(adaProfile, org, "MEMBER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].message").value(containsString("For Ada")));
        mockMvc.perform(get("/api/notifications").with(caller(bobProfile, org, "MEMBER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void auditLogIsForAdminsAndScopedToTheirOrganization() throws Exception {
        UUID acme = UUID.randomUUID();
        UUID globex = UUID.randomUUID();
        UUID acmeEvent = UUID.randomUUID();
        UUID globexEvent = UUID.randomUUID();
        publish(KafkaTopics.PROJECT_EVENTS, "a", envelope(acmeEvent, "ProjectCreated", acme, "{}"));
        publish(KafkaTopics.PROJECT_EVENTS, "g", envelope(globexEvent, "ProjectCreated", globex, "{}"));
        await("both processed", () -> processedEventRepository.existsById(acmeEvent)
                && processedEventRepository.existsById(globexEvent));

        mockMvc.perform(get("/api/notifications/audit").with(caller(UUID.randomUUID(), acme, "ORG_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].organizationId").value(acme.toString()));
        mockMvc.perform(get("/api/notifications/audit").with(caller(UUID.randomUUID(), acme, "MEMBER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void notificationsNeedAToken() throws Exception {
        mockMvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
    }

    // ---- helpers ----

    private RequestPostProcessor caller(UUID profileId, UUID organizationId, String... roles) {
        UUID authUserId = UUID.randomUUID();
        when(userServiceClient.getUser(authUserId)).thenReturn(new InternalUserResponse(
                profileId, authUserId, organizationId, "x@example.test", true, Set.of(roles)));
        return jwt().jwt(j -> j.subject(authUserId.toString()));
    }

    private static KafkaConsumer<String, String> dltConsumer() {
        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-dlt-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
        consumer.subscribe(List.of(KafkaTopics.USER_EVENTS + KafkaTopics.DLT_SUFFIX));
        return consumer;
    }
}
