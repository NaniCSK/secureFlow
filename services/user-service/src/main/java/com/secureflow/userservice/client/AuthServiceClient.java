package com.secureflow.userservice.client;

import com.secureflow.userservice.dto.InternalUserResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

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
                .build();

        this.apiSecret = apiSecret;
    }

    public InternalUserResponse getUser(UUID authUserId) {

        try {
            return restClient.get()
                    .uri("/internal/users/{id}", authUserId)
                    .header("X-Internal-API-Key", apiSecret)
                    .retrieve()
                    .body(InternalUserResponse.class);

        } catch (RestClientException exception) {
            throw new IllegalArgumentException(
                    "Unable to verify user with Auth Service",
                    exception
            );
        }
    }

    public InternalUserResponse verifyUser(UUID authUserId, String email) {

        InternalUserResponse authUser = getUser(authUserId);

        if (authUser == null) {
            throw new IllegalArgumentException("User not found in Auth Service");
        }

        if (!authUser.id().equals(authUserId)) {
            throw new IllegalArgumentException("Auth user ID mismatch");
        }

        if (!authUser.email().equalsIgnoreCase(email)) {
            throw new IllegalArgumentException("Email does not match Auth Service account");
        }

        if (!"ACTIVE".equalsIgnoreCase(authUser.status())) {
            throw new IllegalArgumentException("Auth account is not active");
        }

        return authUser;
    }
}