package com.secureflow.projectservice.dto;

import com.secureflow.projectservice.entity.ProjectMemberRole;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

// The new member is identified by their Auth Service ID, as with task assignment.
// role is optional and defaults to VIEWER.
public record AddProjectMemberRequest(
        @NotNull UUID authUserId,
        ProjectMemberRole role
) {
}
