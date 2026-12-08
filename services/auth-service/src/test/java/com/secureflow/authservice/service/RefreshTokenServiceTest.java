package com.secureflow.authservice.service;

import com.secureflow.authservice.entity.RefreshToken;
import com.secureflow.authservice.repository.RefreshTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// Lifetime, rotation and revocation of refresh tokens.
class RefreshTokenServiceTest {

    private static final long SEVEN_DAYS_MS = 604_800_000L;   // the value in application.properties

    private RefreshTokenRepository repository;
    private RefreshTokenService service;

    @BeforeEach
    void setUp() {
        repository = mock(RefreshTokenRepository.class);
        when(repository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));
        service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
    }

    private RefreshToken stored(String value, Instant expiresAt, boolean revoked) {
        RefreshToken t = new RefreshToken();
        t.setToken(value);
        t.setUserId(UUID.randomUUID());
        t.setExpiresAt(expiresAt);
        t.setRevoked(revoked);
        when(repository.findByToken(value)).thenReturn(Optional.of(t));
        return t;
    }

    private static HttpStatus statusOf(Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(ex.getStatusCode().value());
    }

    @Test
    void newTokenLivesSevenDaysNotNineteenYears() {
        Instant before = Instant.now();

        RefreshToken token = service.generateRefreshToken(UUID.randomUUID());

        // Regression: the millisecond setting was once passed to plusSeconds (~19 years).
        Duration lifetime = Duration.between(before, token.getExpiresAt());
        assertTrue(lifetime.compareTo(Duration.ofDays(7).plusMinutes(1)) < 0, "lifetime " + lifetime);
        assertTrue(lifetime.compareTo(Duration.ofDays(7).minusMinutes(1)) > 0, "lifetime " + lifetime);
        assertFalse(token.isRevoked());
    }

    @Test
    void tokensAreUnique() {
        assertNotEquals(service.generateRefreshToken(UUID.randomUUID()).getToken(),
                service.generateRefreshToken(UUID.randomUUID()).getToken());
    }

    @Test
    void rotationRevokesTheOldTokenAndIssuesOneForTheSameUser() {
        RefreshToken old = stored("old", Instant.now().plusSeconds(60), false);

        RefreshToken fresh = service.rotateRefreshToken("old");

        assertTrue(old.isRevoked());
        assertEquals(old.getUserId(), fresh.getUserId());
        assertNotEquals("old", fresh.getToken());
    }

    @Test
    void aRotatedTokenCannotBeUsedAgain() {
        stored("old", Instant.now().plusSeconds(60), false);
        service.rotateRefreshToken("old");

        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(() -> service.rotateRefreshToken("old")));
    }

    @Test
    void expiredTokenIsRejectedAndRevoked() {
        RefreshToken expired = stored("exp", Instant.now().minusSeconds(1), false);

        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(() -> service.rotateRefreshToken("exp")));
        assertTrue(expired.isRevoked());
    }

    @Test
    void revokedTokenIsRejected() {
        stored("rev", Instant.now().plusSeconds(60), true);

        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(() -> service.rotateRefreshToken("rev")));
        verify(repository, never()).save(argThat(t -> !"rev".equals(t.getToken()) && !t.isRevoked()));
    }

    @Test
    void unknownTokenIsUnauthorized() {
        when(repository.findByToken("nope")).thenReturn(Optional.empty());

        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(() -> service.rotateRefreshToken("nope")));
        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(() -> service.revokeRefreshToken("nope")));
    }

    @Test
    void logoutRevokes() {
        RefreshToken token = stored("t", Instant.now().plusSeconds(60), false);

        service.revokeRefreshToken("t");

        assertTrue(token.isRevoked());
    }
}
