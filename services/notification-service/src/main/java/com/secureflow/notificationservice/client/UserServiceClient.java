package com.secureflow.notificationservice.client;

import com.secureflow.notificationservice.dto.InternalUserResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

// Looks up the caller (JWT subject = auth ID) in User Service: profile ID, organization, roles.
@Component
public class UserServiceClient {

    private final RestClient restClient;
    private final String apiSecret;

    public UserServiceClient(
            @Value("${user.service.url}") String userServiceUrl,
            @Value("${user.service.internal-api-secret}") String apiSecret
    ) {
        this.restClient = RestClient.builder()
                .baseUrl(userServiceUrl)
                .build();
        this.apiSecret = apiSecret;
    }

    public InternalUserResponse getUser(UUID authUserId) {
        try {
            InternalUserResponse user = restClient.get()
                    .uri("/internal/users/{authUserId}", authUserId)
                    .header("X-Internal-API-Key", apiSecret)
                    .retrieve()
                    .body(InternalUserResponse.class);

            if (user == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "User Service returned an empty response");
            }
            return user;

        } catch (HttpClientErrorException.NotFound exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "User profile not found", exception);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Unable to retrieve user from User Service", exception);
        }
    }
}
