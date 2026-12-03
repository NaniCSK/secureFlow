package com.secureflow.projectservice.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AssignTaskRequest(

        @NotNull(message = "Assignee Auth User ID is required")
        UUID assigneeAuthUserId

) {}