package com.secureflow.notificationservice.event;

import java.util.Set;
import java.util.UUID;

// notification-service's own view of user-service's UserInvited payload.
public record UserInvitedPayload(
        UUID userId,
        String name,
        String organizationName,
        Set<String> roles
) {
}
