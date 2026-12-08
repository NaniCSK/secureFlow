
package com.secureflow.userservice.client;

import com.secureflow.userservice.dto.AuthUserResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.secureflow.userservice.logging.CorrelationIdFilter;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.UUID;

@Component
public class AuthServiceClient {

    private final RestClient restClient;
    private final String apiSecret;

    public AuthServiceClient(
            @Value("${auth.service.url}") String authServiceUrl,
            @Value("${auth.service.internal-api-secret}") String apiSecret
    ) {
        this.restClient = RestClient.builder()
                .baseUrl(authServiceUrl)
                .requestFactory(timeouts())
                .requestInterceptor(CorrelationIdFilter.propagate())
                .build();

        this.apiSecret = apiSecret;
    }

    public AuthUserResponse getUser(UUID authUserId) {

        try {
            return restClient.get()
                    .uri("/internal/users/{id}", authUserId)
                    .header("X-Internal-API-Key", apiSecret)
                    .retrieve()
                    .body(AuthUserResponse.class);

        } catch (RestClientException exception) {
            throw new IllegalArgumentException(
                    "Unable to verify user with Auth Service",
                    exception
            );
        }
    }

    public AuthUserResponse verifyUser(UUID authUserId, String email) {

        AuthUserResponse authUser = getUser(authUserId);

        if (authUser == null) {
            throw new IllegalArgumentException(
                    "User not found in Auth Service"
            );
        }

        if (!authUser.id().equals(authUserId)) {
            throw new IllegalArgumentException("Auth user ID mismatch");
        }

        if (!authUser.email().equalsIgnoreCase(email)) {
            throw new IllegalArgumentException(
                    "Email does not match Auth Service account"
            );
        }

        if (!"ACTIVE".equalsIgnoreCase(authUser.status())) {
            throw new IllegalArgumentException(
                    "Auth account is not active"
            );
        }

        return authUser;
    }

    // Fail fast instead of hanging a request thread when the other service is down or slow.
    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return factory;
    }
}
