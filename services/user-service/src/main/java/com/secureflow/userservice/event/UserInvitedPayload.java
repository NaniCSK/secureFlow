package com.secureflow.userservice.event;

import java.util.Set;
import java.util.UUID;

// A user profile was created in an organization. IDs only: no email (see the event design doc).
public record UserInvitedPayload(
        UUID userId,
        String name,
        String organizationName,
        Set<String> roles
) {
}
