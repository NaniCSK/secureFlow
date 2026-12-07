package com.secureflow.userservice.event;

import java.util.Set;
import java.util.UUID;

// A user's organization roles were replaced.
public record RoleChangedPayload(
        UUID userId,
        Set<String> previousRoles,
        Set<String> newRoles
) {
}
