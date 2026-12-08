package com.secureflow.authservice.controller;

import com.secureflow.authservice.config.SecurityConfig;
import com.secureflow.authservice.dto.LoginResponse;
import com.secureflow.authservice.entity.User;
import com.secureflow.authservice.repository.UserRepository;
import com.secureflow.authservice.security.InternalApiKeyFilter;
import com.secureflow.authservice.security.JwtAuthenticationFilter;
import com.secureflow.authservice.security.JwtService;
import com.secureflow.authservice.security.OAuth2AuthenticationSuccessHandler;
import com.secureflow.authservice.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// HTTP-level security of Auth Service: status codes, error bodies, JWT and internal-key checks.
@WebMvcTest(controllers = {AuthController.class, InternalUserController.class})
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class,
        InternalApiKeyFilter.class, OAuth2AuthenticationSuccessHandler.class})
@TestPropertySource(properties = {
        "jwt.secret=web-test-secret-that-is-at-least-32-bytes-long",
        "jwt.expiration=60000",
        "secureflow.internal.api-secret=internal-test-key"
})
class AuthApiSecurityTest {

    private static final String LOGIN_JSON = "{\"email\":\"ada@example.test\",\"password\":\"Secret1!pass\"}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserRepository userRepository;

    // ---- login ----

    @Test
    void loginIsPublicAndReturnsTokens() throws Exception {
        when(authService.login(any())).thenReturn(new LoginResponse("access", "refresh", "Bearer", "ok"));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access"));
    }

    @Test
    void failedLoginIs401WithAJsonBodyNotARedirect() throws Exception {
        // Regression: this used to fall through to /error and come back as a 302 to the OAuth login page.
        when(authService.login(any()))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void duplicateRegistrationIs409() throws Exception {
        when(authService.register(any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Email address already in use"));

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email address already in use"));
    }

    @Test
    void weakPasswordIsRejectedBeforeReachingTheService() throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists());

        verify(authService, never()).register(any());
    }

    // ---- JWT-protected endpoints ----

    @Test
    void protectedEndpointWithoutTokenIs401NotARedirect() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void validTokenIdentifiesTheUser() throws Exception {
        UUID id = UUID.randomUUID();
        String token = jwtService.generateToken(id, "ada@example.test", "USER");

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.email").value("ada@example.test"));
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() throws Exception {
        JwtService attacker = new JwtService("attacker-secret-that-is-at-least-32-bytes!", 60_000);
        String forged = attacker.generateToken(UUID.randomUUID(), "admin@example.test", "ADMIN");

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        JwtService expired = new JwtService("web-test-secret-that-is-at-least-32-bytes-long", -1_000);

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + expired.generateToken(UUID.randomUUID(), "a@b.c", "USER")))
                .andExpect(status().isUnauthorized());
    }

    // ---- internal API (service-to-service) ----

    @Test
    void internalApiNeedsTheSharedKey() throws Exception {
        UUID id = UUID.randomUUID();

        mockMvc.perform(get("/internal/users/{id}", id))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/users/{id}", id).header("X-Internal-API-Key", "wrong"))
                .andExpect(status().isUnauthorized());
        // A user's JWT is not enough either.
        mockMvc.perform(get("/internal/users/{id}", id)
                        .header("Authorization", "Bearer " + jwtService.generateToken(id, "a@b.c", "USER")))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(userRepository);
    }

    @Test
    void internalApiWithTheKeyReturnsTheUser() throws Exception {
        User user = new User();
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(user, "id", id);
        user.setEmail("ada@example.test");
        user.setStatus("ACTIVE");
        when(userRepository.findById(id)).thenReturn(Optional.of(user));

        mockMvc.perform(get("/internal/users/{id}", id).header("X-Internal-API-Key", "internal-test-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("ada@example.test"));
    }

    // ---- correlation ID ----

    @Test
    void everyResponseCarriesACorrelationId() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(header().exists("X-Correlation-ID"));
        mockMvc.perform(get("/api/auth/me").header("X-Correlation-ID", "abc12345-from-gateway"))
                .andExpect(header().string("X-Correlation-ID", "abc12345-from-gateway"));
        // A malformed ID (log injection attempt) is replaced, not echoed.
        mockMvc.perform(get("/api/auth/me").header("X-Correlation-ID", "x\nFAKE LOG LINE"))
                .andExpect(header().string("X-Correlation-ID", org.hamcrest.Matchers.not("x\nFAKE LOG LINE")));
    }
}
