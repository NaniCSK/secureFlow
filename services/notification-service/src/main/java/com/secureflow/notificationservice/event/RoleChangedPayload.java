package com.secureflow.notificationservice.event;

import java.util.Set;
import java.util.UUID;

// notification-service's own view of user-service's RoleChanged payload.
public record RoleChangedPayload(
        UUID userId,
        Set<String> previousRoles,
        Set<String> newRoles
) {
}
