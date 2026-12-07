package com.secureflow.projectservice.event;

import java.util.UUID;

// Payload of a "ProjectCreated" event.
public record ProjectCreatedPayload(
        UUID projectId,
        String projectName,   // snapshot of the name at creation time
        UUID ownerUserId,     // User Service profile ID of the owner
        String status         // String, not the ProjectStatus enum (see below)
) {
}