package com.secureflow.projectservice.dto;

import com.secureflow.projectservice.entity.TaskPriority;
import com.secureflow.projectservice.entity.TaskStatus;

import java.time.Instant;
import java.util.UUID;

public record TaskResponse(
        UUID id,
        String title,
        String description,
        UUID projectId,
        UUID assignedTo,
        UUID createdBy,
        TaskStatus status,
        TaskPriority priority,
        Instant dueDate,
        Instant createdAt,
        Instant updatedAt
) {}