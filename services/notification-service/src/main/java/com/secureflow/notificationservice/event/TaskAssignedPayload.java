package com.secureflow.notificationservice.event;

import java.util.UUID;

// Only the fields notification-service needs. Extra JSON fields are ignored
// (Jackson 3 ignores unknown properties by default).
public record TaskAssignedPayload(
        UUID taskId,
        String taskTitle,
        UUID projectId,
        String projectName,
        UUID assigneeUserId,
        UUID previousAssigneeUserId
) {
}