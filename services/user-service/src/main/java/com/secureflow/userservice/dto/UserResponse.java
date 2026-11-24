
package com.secureflow.userservice.dto;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String name,
        String email,
        UUID organizationId,
        String organizationName,
        Set<String> roles,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {}
