package com.secureflow.authservice.service;

import com.secureflow.authservice.dto.LoginRequest;
import com.secureflow.authservice.dto.LoginResponse;
import com.secureflow.authservice.dto.RegisterRequest;
import com.secureflow.authservice.entity.RefreshToken;
import com.secureflow.authservice.entity.User;
import com.secureflow.authservice.repository.UserRepository;
import com.secureflow.authservice.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

// Registration, login, refresh, logout and OAuth account linking.
class AuthServiceTest {

    private static final String PASSWORD = "Secret1!pass";

    private UserRepository userRepository;
    private RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);   // fast for tests
    private final JwtService jwtService =
            new JwtService("unit-test-secret-that-is-at-least-32-bytes-long", 60_000);
    private AuthService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        refreshTokenService = mock(RefreshTokenService.class);
        service = new AuthService(userRepository, passwordEncoder, jwtService, refreshTokenService);

        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                ReflectionTestUtils.setField(u, "id", UUID.randomUUID());
            }
            return u;
        });
        when(refreshTokenService.generateRefreshToken(any())).thenAnswer(inv -> refreshToken(inv.getArgument(0)));
    }

    private static RefreshToken refreshToken(UUID userId) {
        RefreshToken t = new RefreshToken();
        t.setToken(UUID.randomUUID().toString());
        t.setUserId(userId);
        t.setExpiresAt(Instant.now().plusSeconds(3600));
        return t;
    }

    private User existingUser(String email) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", UUID.randomUUID());
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode(PASSWORD));
        u.setProvider("LOCAL");
        u.setRole("USER");
        u.setStatus("ACTIVE");
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(u));
        when(userRepository.findById(u.getId())).thenReturn(Optional.of(u));
        return u;
    }

    private static RegisterRequest register(String email, String password) {
        RegisterRequest r = new RegisterRequest();
        r.setEmail(email);
        r.setPassword(password);
        return r;
    }

    private static LoginRequest login(String email, String password) {
        LoginRequest r = new LoginRequest();
        r.setEmail(email);
        r.setPassword(password);
        return r;
    }

    private static HttpStatus statusOf(Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(ex.getStatusCode().value());
    }

    // ---- register ----

    @Test
    void registerStoresABcryptHashNeverThePassword() {
        service.register(register("new@example.test", PASSWORD));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        String hash = saved.getValue().getPasswordHash();
        assertNotEquals(PASSWORD, hash);
        assertTrue(hash.startsWith("$2"));
        assertTrue(passwordEncoder.matches(PASSWORD, hash));
        assertEquals("LOCAL", saved.getValue().getProvider());
    }

    @Test
    void duplicateEmailIsConflict() {
        when(userRepository.existsByEmail("taken@example.test")).thenReturn(true);

        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.register(register("taken@example.test", PASSWORD))));
        verify(userRepository, never()).save(any());
    }

    // ---- login ----

    @Test
    void loginIssuesAnAccessTokenForTheUserAndARefreshToken() {
        User user = existingUser("ada@example.test");

        LoginResponse res = service.login(login("ada@example.test", PASSWORD));

        assertEquals(user.getId().toString(), jwtService.extractUserId(res.getAccessToken()));
        assertEquals("ada@example.test", jwtService.extractEmail(res.getAccessToken()));
        assertNotNull(res.getRefreshToken());
        assertEquals("Bearer", res.getTokenType());
    }

    @Test
    void wrongPasswordAndUnknownEmailFailTheSameWay() {
        existingUser("ada@example.test");
        when(userRepository.findByEmail("nobody@example.test")).thenReturn(Optional.empty());

        ResponseStatusException wrongPassword = assertThrows(ResponseStatusException.class,
                () -> service.login(login("ada@example.test", "Wrong1!pass")));
        ResponseStatusException unknownEmail = assertThrows(ResponseStatusException.class,
                () -> service.login(login("nobody@example.test", PASSWORD)));

        // Same status and message: the response must not reveal which emails are registered.
        assertEquals(HttpStatus.UNAUTHORIZED.value(), wrongPassword.getStatusCode().value());
        assertEquals(wrongPassword.getStatusCode(), unknownEmail.getStatusCode());
        assertEquals(wrongPassword.getReason(), unknownEmail.getReason());
        verify(refreshTokenService, never()).generateRefreshToken(any());
    }

    @Test
    void googleOnlyAccountCannotLogInWithAPassword() {
        User google = existingUser("g@example.test");
        google.setPasswordHash(null);
        google.setProvider("GOOGLE");

        assertThrows(Exception.class, () -> service.login(login("g@example.test", PASSWORD)));
        verify(refreshTokenService, never()).generateRefreshToken(any());
    }

    // ---- refresh / logout ----

    @Test
    void refreshRotatesTheTokenAndIssuesANewAccessToken() {
        User user = existingUser("ada@example.test");
        when(refreshTokenService.rotateRefreshToken("old")).thenReturn(refreshToken(user.getId()));

        LoginResponse res = service.refresh("old");

        verify(refreshTokenService).rotateRefreshToken("old");
        assertEquals(user.getId().toString(), jwtService.extractUserId(res.getAccessToken()));
    }

    @Test
    void logoutRevokesTheRefreshToken() {
        service.logout("token-1");

        verify(refreshTokenService).revokeRefreshToken("token-1");
    }

    // ---- OAuth ----

    @Test
    void firstGoogleLoginCreatesAnAccountWithoutPassword() {
        when(userRepository.findByEmail("g@example.test")).thenReturn(Optional.empty());

        LoginResponse res = service.oauth2Login("google", "g@example.test", "G", "google-123");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertEquals("GOOGLE", saved.getValue().getProvider());
        assertEquals("google-123", saved.getValue().getProviderId());
        assertNull(saved.getValue().getPasswordHash());
        assertEquals(saved.getValue().getId().toString(), jwtService.extractUserId(res.getAccessToken()));
    }

    @Test
    void googleLoginForAnExistingEmailReusesTheAccount() {
        User user = existingUser("ada@example.test");

        LoginResponse res = service.oauth2Login("google", "ada@example.test", "Ada", "google-9");

        assertEquals(user.getId().toString(), jwtService.extractUserId(res.getAccessToken()));
        verify(userRepository, never()).save(argThat(u -> u != user));
        verify(userRepository, never()).existsByEmail(anyString());
    }
}
