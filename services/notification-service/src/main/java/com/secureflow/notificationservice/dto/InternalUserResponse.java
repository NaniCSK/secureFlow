package com.secureflow.notificationservice.dto;

import java.util.Set;
import java.util.UUID;

public record InternalUserResponse(
        UUID userId,
        UUID authUserId,
        UUID organizationId,
        String email,
        boolean active,
        Set<String> roles
) {
}