package com.secureflow.projectservice;

import com.secureflow.projectservice.client.UserServiceClient;
import com.secureflow.projectservice.config.KafkaTopicConfig;
import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.repository.ProjectMemberRepository;
import com.secureflow.projectservice.repository.ProjectRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole service (security, JPA, transactions, Kafka) against real PostgreSQL and Kafka in Docker.
 * Only the call to User Service is stubbed: it is what tells us which organization a caller is in.
 */
@Testcontainers
@SpringBootTest(properties = {
        "jwt.secret=integration-test-secret-that-is-at-least-32-bytes",
        "user.service.internal-api-secret=unused",
        "DB_USERNAME=unused",
        "DB_PASSWORD=unused"
})
@AutoConfigureMockMvc
class ProjectServiceIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Container
    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.0");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private ProjectMemberRepository projectMemberRepository;

    @MockitoBean
    private UserServiceClient userServiceClient;

    private final UUID acme = UUID.randomUUID();
    private final UUID globex = UUID.randomUUID();

    @BeforeEach
    void cleanDatabase() {
        projectMemberRepository.deleteAll();
        projectRepository.deleteAll();
    }

    /** A caller as User Service would describe them, plus a JWT for them. */
    private RequestPostProcessor caller(UUID organizationId, String... roles) {
        UUID authUserId = UUID.randomUUID();
        when(userServiceClient.getUser(authUserId)).thenReturn(new InternalUserResponse(
                UUID.randomUUID(), authUserId, organizationId, authUserId + "@example.test", true, Set.of(roles)));
        return jwt().jwt(j -> j.subject(authUserId.toString()));
    }

    private String createProject(RequestPostProcessor who, UUID organizationId, String name, String correlationId)
            throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("name", name, "organizationId", organizationId));
        String json = mockMvc.perform(post("/api/projects").with(who)
                        .header("X-Correlation-ID", correlationId)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asString();
    }

    // ---- persistence + event, end to end ----

    @Test
    void creatingAProjectStoresItAndPublishesProjectCreated() throws Exception {
        RequestPostProcessor ada = caller(acme, "MEMBER");

        try (KafkaConsumer<String, String> consumer = consumer()) {
            String projectId = createProject(ada, acme, "Apollo", "it-create-project-0001");

            // stored, with the owner as its first member
            assertTrue(projectRepository.findById(UUID.fromString(projectId)).isPresent());
            assertEquals(1, projectMemberRepository.count());

            // and announced on Kafka, after the commit, keyed by project
            ConsumerRecord<String, String> record = awaitRecord(consumer, projectId);
            JsonNode event = objectMapper.readTree(record.value());
            assertEquals("ProjectCreated", event.get("eventType").asString());
            assertEquals(acme.toString(), event.get("organizationId").asString());
            assertEquals("Apollo", event.get("payload").get("projectName").asString());
            assertEquals("it-create-project-0001", event.get("correlationId").asString(),
                    "events carry the ID of the request that caused them");
        }
    }

    @Test
    void invalidRequestIsRejectedAndNothingIsStoredOrPublished() throws Exception {
        mockMvc.perform(post("/api/projects").with(caller(acme, "MEMBER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"organizationId\":\"" + acme + "\"}"))
                .andExpect(status().isBadRequest());

        assertEquals(0, projectRepository.count());
    }

    // ---- tenant isolation on real data ----

    @Test
    void anotherOrganizationCannotSeeOrTouchTheProject() throws Exception {
        String projectId = createProject(caller(acme, "ORG_ADMIN"), acme, "Acme secret plan", "it-tenant-000001");
        RequestPostProcessor globexAdmin = caller(globex, "ORG_ADMIN");

        // asking for Acme's organization outright is refused
        mockMvc.perform(get("/api/projects").with(globexAdmin).param("organizationId", acme.toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/projects/{id}", projectId).with(globexAdmin).param("organizationId", acme.toString()))
                .andExpect(status().isForbidden());

        // asking under its own organization, the project simply does not exist
        mockMvc.perform(get("/api/projects/{id}", projectId).with(globexAdmin).param("organizationId", globex.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/projects").with(globexAdmin).param("organizationId", globex.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        // and cannot create projects in Acme either
        String body = objectMapper.writeValueAsString(Map.of("name", "Intrusion", "organizationId", acme));
        mockMvc.perform(post("/api/projects").with(globexAdmin).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        assertEquals(1, projectRepository.count());
    }

    @Test
    void searchOnlyReturnsTheCallersOrganization() throws Exception {
        createProject(caller(acme, "ORG_ADMIN"), acme, "Shared name", "it-search-000001");
        createProject(caller(globex, "ORG_ADMIN"), globex, "Shared name", "it-search-000002");

        mockMvc.perform(get("/api/projects").with(caller(acme, "ORG_ADMIN"))
                        .param("organizationId", acme.toString()).param("search", "shared"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].organizationId").value(acme.toString()));
    }

    @Test
    void readinessIncludesTheDatabase() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    // ---- Kafka helpers ----

    private KafkaConsumer<String, String> consumer() {
        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
        consumer.subscribe(List.of(KafkaTopicConfig.PROJECT_EVENTS_TOPIC));
        return consumer;
    }

    private static ConsumerRecord<String, String> awaitRecord(KafkaConsumer<String, String> consumer, String key) {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                if (key.equals(record.key())) {
                    return record;
                }
            }
        }
        return fail("No event with key " + key + " within 20s");
    }
}
