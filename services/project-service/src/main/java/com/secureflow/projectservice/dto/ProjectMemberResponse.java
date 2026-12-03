package com.secureflow.projectservice.dto;

import com.secureflow.projectservice.entity.ProjectMemberRole;

import java.time.Instant;
import java.util.UUID;

// userId is the User Service profile ID (the same ID used for project owner and task assignee).
public record ProjectMemberResponse(
        UUID id,
        UUID projectId,
        UUID userId,
        ProjectMemberRole role,
        boolean owner,
        Instant joinedAt
) {
}
