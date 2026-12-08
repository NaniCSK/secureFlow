package com.secureflow.apigateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The gateway on a real port, routing to a stub "downstream service" (a tiny JDK HTTP server):
 * proves what reaches the services, not just what Spring Security decides.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayProxyTest {

    private static final String SECRET = "test-secret-for-secureflow-gateway-tests-abcdefghijklmnopqrstuvwxyz-1234567890";

    private static final HttpServer downstream;
    private static final AtomicInteger hits = new AtomicInteger();
    private static final Map<String, String> lastHeaders = new ConcurrentHashMap<>();

    static {
        try {
            downstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        downstream.createContext("/", exchange -> {
            hits.incrementAndGet();
            lastHeaders.clear();
            exchange.getRequestHeaders().forEach((k, v) -> lastHeaders.put(k.toLowerCase(), v.getFirst()));
            byte[] body = ("{\"path\":\"" + exchange.getRequestURI().getPath() + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            // like the real services: echo the correlation ID back
            String cid = exchange.getRequestHeaders().getFirst("X-Correlation-ID");
            if (cid != null) {
                exchange.getResponseHeaders().add("X-Correlation-ID", cid);
            }
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        downstream.start();
    }

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        String url = "http://127.0.0.1:" + downstream.getAddress().getPort();
        registry.add("jwt.secret", () -> SECRET);
        registry.add("AUTH_SERVICE_URL", () -> url);
        registry.add("USER_SERVICE_URL", () -> url);
        registry.add("PROJECT_SERVICE_URL", () -> url);
        registry.add("NOTIFICATION_SERVICE_URL", () -> url);
    }

    @AfterAll
    static void stop() {
        downstream.stop(0);
    }

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void reset() {
        hits.set(0);
        lastHeaders.clear();
    }

    private static String token(String secret, Date expiresAt) throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS512),
                new JWTClaimsSet.Builder().subject(UUID.randomUUID().toString()).claim("email", "ada@example.test")
                        .issueTime(new Date()).expirationTime(expiresAt).build());
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private static String validToken() throws JOSEException {
        return token(SECRET, new Date(System.currentTimeMillis() + 60_000));
    }

    private HttpResponse<String> get(String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        headers.forEach(b::header);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    // ---- authentication at the edge ----

    @Test
    void validTokenIsForwardedToTheService() throws Exception {
        String token = validToken();

        HttpResponse<String> res = get("/api/projects", Map.of("Authorization", "Bearer " + token));

        assertEquals(200, res.statusCode(), res.body());
        assertEquals(1, hits.get());
        // the service re-validates the same token itself
        assertEquals("Bearer " + token, lastHeaders.get("authorization"));
    }

    @Test
    void missingTokenStopsAtTheGateway() throws Exception {
        HttpResponse<String> res = get("/api/projects", Map.of());

        assertEquals(401, res.statusCode());
        assertTrue(res.body().contains("401"), res.body());
        assertEquals(0, hits.get(), "the service must never see the request");
    }

    @Test
    void forgedExpiredOrMalformedTokensStopAtTheGateway() throws Exception {
        String forged = token("attacker-secret-attacker-secret-attacker-secret-attacker-secret-1234", new Date(System.currentTimeMillis() + 60_000));
        String expired = token(SECRET, new Date(System.currentTimeMillis() - 60_000));

        for (String bad : new String[]{forged, expired, "not.a.jwt"}) {
            assertEquals(401, get("/api/tasks", Map.of("Authorization", "Bearer " + bad)).statusCode());
        }
        assertEquals(0, hits.get());
    }

    @Test
    void loginAndRegisterArePublic() throws Exception {
        HttpRequest login = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();

        assertEquals(200, http.send(login, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(1, hits.get());
    }

    @Test
    void healthIsPublicButOtherActuatorEndpointsAreNot() throws Exception {
        assertEquals(200, get("/actuator/health", Map.of()).statusCode());
        assertEquals(200, get("/actuator/health/readiness", Map.of()).statusCode());
        assertEquals(401, get("/actuator/env", Map.of()).statusCode());
    }

    // ---- correlation ID ----

    @Test
    void correlationIdIsCreatedAndForwardedDownstream() throws Exception {
        HttpResponse<String> res = get("/api/users/me", Map.of("Authorization", "Bearer " + validToken()));

        String id = res.headers().firstValue("X-Correlation-ID").orElseThrow();
        assertEquals(id, lastHeaders.get("x-correlation-id"), "the service logs the same ID");
    }

    @Test
    void wellFormedCorrelationIdFromTheClientIsKept() throws Exception {
        HttpResponse<String> res = get("/api/users/me", Map.of(
                "Authorization", "Bearer " + validToken(),
                "X-Correlation-ID", "client-trace-12345678"));

        assertEquals("client-trace-12345678", res.headers().firstValue("X-Correlation-ID").orElseThrow());
        assertEquals("client-trace-12345678", lastHeaders.get("x-correlation-id"));
        // Regression: the service's echo used to come through as a second header.
        assertEquals(List.of("client-trace-12345678"), res.headers().allValues("X-Correlation-ID"));
    }
}
