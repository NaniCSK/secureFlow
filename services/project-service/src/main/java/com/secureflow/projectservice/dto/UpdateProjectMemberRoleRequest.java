package com.secureflow.projectservice.dto;

import com.secureflow.projectservice.entity.ProjectMemberRole;

import jakarta.validation.constraints.NotNull;

public record UpdateProjectMemberRoleRequest(
        @NotNull ProjectMemberRole role
) {
}
