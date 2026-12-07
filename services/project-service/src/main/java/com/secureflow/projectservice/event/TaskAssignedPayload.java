package com.secureflow.projectservice.event;

import java.util.UUID;

// Payload of a "TaskAssigned" event.
public record TaskAssignedPayload(
        UUID taskId,
        String taskTitle,              // snapshot for the notification text
        UUID projectId,
        String projectName,            // snapshot: "You were assigned X in Apollo"
        UUID assigneeUserId,           // who gets the task now
        UUID previousAssigneeUserId    // null on first assignment; set on reassignment
) {
}