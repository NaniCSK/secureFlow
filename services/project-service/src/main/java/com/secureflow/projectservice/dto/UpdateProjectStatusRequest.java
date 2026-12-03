package com.secureflow.projectservice.dto;

import com.secureflow.projectservice.entity.ProjectStatus;

import jakarta.validation.constraints.NotNull;

public record UpdateProjectStatusRequest(
        @NotNull(message = "Project status is required")
        ProjectStatus status
) {
}
