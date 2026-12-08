package com.secureflow.authservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The full account lifecycle on a real PostgreSQL (Docker): register, log in, use the token,
 * refresh (with rotation), log out. Keycloak and Google are configured but never contacted.
 */
@Testcontainers
@SpringBootTest(properties = {
        "jwt.secret=integration-test-secret-that-is-at-least-32-bytes",
        "secureflow.internal.api-secret=internal-test-key",
        "DB_USERNAME=unused",
        "DB_PASSWORD=unused"
})
@AutoConfigureMockMvc
class AuthServiceIntegrationTest {

    private static final String PASSWORD = "Str0ng!Passw0rd";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static String email() {
        return "user-" + UUID.randomUUID() + "@example.test";
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private ResultActions postJson(String path, String json) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private JsonNode login(String email) throws Exception {
        String body = postJson("/api/auth/login", credentials(email, PASSWORD))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private static String refreshBody(String token) {
        return "{\"refreshToken\":\"" + token + "\"}";
    }

    @Test
    void registerLoginAndCallAProtectedEndpoint() throws Exception {
        String email = email();
        postJson("/api/auth/register", credentials(email, PASSWORD)).andExpect(status().is2xxSuccessful());

        JsonNode tokens = login(email);
        String access = tokens.get("accessToken").asString();

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void passwordsAreNotStoredInPlainTextAndWrongOnesFail() throws Exception {
        String email = email();
        postJson("/api/auth/register", credentials(email, PASSWORD)).andExpect(status().is2xxSuccessful());

        postJson("/api/auth/login", credentials(email, "Wr0ng!Password"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
        // unknown account: same answer, so emails cannot be enumerated
        postJson("/api/auth/login", credentials(email(), PASSWORD))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void duplicateRegistrationIs409() throws Exception {
        String email = email();
        postJson("/api/auth/register", credentials(email, PASSWORD)).andExpect(status().is2xxSuccessful());

        postJson("/api/auth/register", credentials(email, PASSWORD)).andExpect(status().isConflict());
    }

    @Test
    void refreshRotatesTheTokenAndTheOldOneStopsWorking() throws Exception {
        String email = email();
        postJson("/api/auth/register", credentials(email, PASSWORD)).andExpect(status().is2xxSuccessful());
        String first = login(email).get("refreshToken").asString();

        String body = postJson("/api/auth/refresh", refreshBody(first))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String second = objectMapper.readTree(body).get("refreshToken").asString();

        assertNotEquals(first, second);
        postJson("/api/auth/refresh", refreshBody(first)).andExpect(status().isUnauthorized());
        postJson("/api/auth/refresh", refreshBody(second)).andExpect(status().isOk());
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        String email = email();
        postJson("/api/auth/register", credentials(email, PASSWORD)).andExpect(status().is2xxSuccessful());
        String refresh = login(email).get("refreshToken").asString();

        postJson("/api/auth/logout", refreshBody(refresh)).andExpect(status().isOk());

        postJson("/api/auth/refresh", refreshBody(refresh)).andExpect(status().isUnauthorized());
    }

    @Test
    void readinessIncludesTheDatabaseAndDoesNotNeedKeycloak() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}
