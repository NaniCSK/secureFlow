package com.secureflow.userservice;

import com.secureflow.userservice.client.AuthServiceClient;
import com.secureflow.userservice.config.KafkaTopicConfig;
import com.secureflow.userservice.dto.AuthUserResponse;
import com.secureflow.userservice.repository.OrganizationRepository;
import com.secureflow.userservice.repository.UserRepository;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Organizations, memberships and the internal API on real PostgreSQL and Kafka (Docker).
 * Only the call to Auth Service (which confirms an invited account exists) is stubbed.
 */
@Testcontainers
@SpringBootTest(properties = {
        "jwt.secret=integration-test-secret-that-is-at-least-32-bytes",
        "auth.service.internal-api-secret=unused",
        "secureflow.internal.api-secret=internal-test-key",
        "DB_USERNAME=unused",
        "DB_PASSWORD=unused"
})
@AutoConfigureMockMvc
class UserServiceIntegrationTest {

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
    private UserRepository userRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @MockitoBean
    private AuthServiceClient authServiceClient;

    @BeforeEach
    void cleanDatabase() {
        userRepository.deleteAll();
        organizationRepository.deleteAll();
        when(authServiceClient.verifyUser(any(), anyString()))
                .thenAnswer(inv -> new AuthUserResponse(inv.getArgument(0), inv.getArgument(1), "ACTIVE"));
    }

    private record Account(UUID authUserId, String email) {
        RequestPostProcessor token() {
            return jwt().jwt(j -> j.subject(authUserId.toString()).claim("email", email));
        }
    }

    private static Account account(String name) {
        return new Account(UUID.randomUUID(), name + "-" + UUID.randomUUID() + "@example.test");
    }

    /** The account founds an organization and becomes its ORG_ADMIN. Returns the organization ID. */
    private String foundOrganization(Account founder, String name) throws Exception {
        String json = mockMvc.perform(post("/api/organizations").with(founder.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name, "creatorName", "Founder"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asString();
    }

    private String invite(Account admin, String organizationId, Account invitee, String correlationId) throws Exception {
        String json = mockMvc.perform(post("/api/users").with(admin.token())
                        .header("X-Correlation-ID", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invitee", "email", invitee.email(),
                                "authUserId", invitee.authUserId(), "organizationId", organizationId))))
                .andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asString();
    }

    // ---- onboarding ----

    @Test
    void founderBecomesOrgAdminAndOtherServicesSeeThatViaTheInternalApi() throws Exception {
        Account ada = account("ada");
        String acme = foundOrganization(ada, "Acme " + UUID.randomUUID());

        mockMvc.perform(get("/api/users/me").with(ada.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(acme))
                .andExpect(jsonPath("$.roles[0]").value("ORG_ADMIN"));

        // what project-service and notification-service get back
        mockMvc.perform(get("/internal/users/{id}", ada.authUserId()).header("X-Internal-API-Key", "internal-test-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(acme))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void internalApiIsClosedWithoutTheKeyEvenWithAValidUserToken() throws Exception {
        Account ada = account("ada");
        foundOrganization(ada, "Acme " + UUID.randomUUID());

        mockMvc.perform(get("/internal/users/{id}", ada.authUserId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/users/{id}", ada.authUserId()).with(ada.token()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/users/{id}", ada.authUserId()).header("X-Internal-API-Key", "guess"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invitingAMemberStoresItAndPublishesUserInvited() throws Exception {
        Account ada = account("ada");
        String acme = foundOrganization(ada, "Acme " + UUID.randomUUID());

        try (KafkaConsumer<String, String> consumer = consumer()) {
            String userId = invite(ada, acme, account("bob"), "it-invite-user-0001");

            JsonNode event = objectMapper.readTree(awaitRecord(consumer, userId).value());
            assertEquals("UserInvited", event.get("eventType").asString());
            assertEquals(acme, event.get("organizationId").asString());
            assertEquals("it-invite-user-0001", event.get("correlationId").asString());
        }
        assertEquals(2, userRepository.count());
    }

    @Test
    void duplicateOrganizationNameIs409() throws Exception {
        String name = "Acme " + UUID.randomUUID();
        foundOrganization(account("ada"), name);

        mockMvc.perform(post("/api/organizations").with(account("eve").token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name, "creatorName", "Eve"))))
                .andExpect(status().isConflict());
    }

    // ---- tenant isolation on real data ----

    @Test
    void adminsOfOneOrganizationCannotReachIntoAnother() throws Exception {
        Account ada = account("ada");
        String acme = foundOrganization(ada, "Acme " + UUID.randomUUID());
        String bobId = invite(ada, acme, account("bob"), "it-tenant-user-0001");

        Account gina = account("gina");
        String globex = foundOrganization(gina, "Globex " + UUID.randomUUID());

        // Gina (Globex admin) cannot list, read, or add people in Acme
        mockMvc.perform(get("/api/organizations/{id}/users", acme).with(gina.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/users/{id}", bobId).with(gina.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/users").with(gina.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Mole", "email", "mole@example.test",
                                "authUserId", UUID.randomUUID(), "organizationId", acme))))
                .andExpect(status().isForbidden());

        // her own listing contains only Globex
        mockMvc.perform(get("/api/organizations/{id}/users", globex).with(gina.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
        mockMvc.perform(get("/api/organizations").with(gina.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(globex));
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
        consumer.subscribe(List.of(KafkaTopicConfig.USER_EVENTS_TOPIC));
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
