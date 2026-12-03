
package com.secureflow.projectservice.client;

import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.exception.UserServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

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
                throw new UserServiceException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "User Service returned an empty response",
                        null
                );
            }

            return user;

        } catch (HttpClientErrorException.NotFound exception) {
            throw new UserServiceException(
                    HttpStatus.NOT_FOUND,
                    "User not found",
                    exception
            );
        } catch (RestClientException exception) {
            throw new UserServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Unable to retrieve user from User Service",
                    exception
            );
        }
    }
}
