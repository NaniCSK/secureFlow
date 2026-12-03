package com.secureflow.projectservice.dto;

import com.secureflow.projectservice.entity.TaskStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateTaskStatusRequest(

        @NotNull(message = "Task status is required")
        TaskStatus status

) {}