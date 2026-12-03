
package com.secureflow.projectservice.dto;

import com.secureflow.projectservice.entity.ProjectStatus;

import java.time.Instant;
import java.util.UUID;

public record ProjectResponse(
        UUID id,
        String name,
        String description,
        UUID organizationId,
        UUID ownerId,
        ProjectStatus status,
        Instant startDate,
        Instant dueDate,
        Instant createdAt,
        Instant updatedAt
) {}
