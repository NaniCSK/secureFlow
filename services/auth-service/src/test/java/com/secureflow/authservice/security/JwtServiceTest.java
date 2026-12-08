package com.secureflow.authservice.security;

import io.jsonwebtoken.security.WeakKeyException;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

// The access tokens every other service trusts.
class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-that-is-at-least-32-bytes-long";

    private final JwtService jwt = new JwtService(SECRET, 60_000);

    @Test
    void tokenCarriesSubjectEmailAndRole() {
        UUID id = UUID.randomUUID();

        String token = jwt.generateToken(id, "ada@example.test", "USER");

        assertTrue(jwt.isTokenValid(token));
        assertEquals(id.toString(), jwt.extractUserId(token));
        assertEquals("ada@example.test", jwt.extractEmail(token));
        assertEquals("USER", jwt.extractRole(token));
    }

    @Test
    void expiredTokenIsInvalid() {
        JwtService alreadyExpired = new JwtService(SECRET, -1_000);

        assertFalse(alreadyExpired.isTokenValid(alreadyExpired.generateToken(UUID.randomUUID(), "a@b.c", "USER")));
    }

    @Test
    void tokenSignedWithAnotherSecretIsInvalid() {
        JwtService other = new JwtService("another-secret-that-is-also-32-bytes-long!!", 60_000);

        assertFalse(jwt.isTokenValid(other.generateToken(UUID.randomUUID(), "a@b.c", "USER")));
    }

    @Test
    void changingTheClaimsBreaksTheSignature() {
        String token = jwt.generateToken(UUID.randomUUID(), "ada@example.test", "USER");
        String[] parts = token.split("\\.");
        String forgedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + UUID.randomUUID() + "\",\"email\":\"admin@example.test\",\"role\":\"ADMIN\"}").getBytes());

        assertFalse(jwt.isTokenValid(parts[0] + "." + forgedPayload + "." + parts[2]));
    }

    @Test
    void unsignedTokenIsRejected() {
        String header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes());
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + UUID.randomUUID() + "\"}").getBytes());

        assertFalse(jwt.isTokenValid(header + "." + payload + "."));
    }

    @Test
    void garbageIsInvalidNotAnError() {
        assertFalse(jwt.isTokenValid("not-a-jwt"));
        assertFalse(jwt.isTokenValid(""));
    }

    @Test
    void tooShortSecretIsRefusedAtStartup() {
        assertThrows(WeakKeyException.class, () -> new JwtService("short", 60_000));
    }
}
