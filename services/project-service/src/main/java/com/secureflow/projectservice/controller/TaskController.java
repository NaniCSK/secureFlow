package com.secureflow.projectservice.controller;

import com.secureflow.projectservice.dto.CreateTaskRequest;
import com.secureflow.projectservice.dto.TaskResponse;
import com.secureflow.projectservice.dto.UpdateTaskRequest;
import com.secureflow.projectservice.service.TaskService;
import com.secureflow.projectservice.dto.UpdateTaskStatusRequest;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import com.secureflow.projectservice.dto.AssignTaskRequest;
import com.secureflow.projectservice.dto.PageResponse;
import com.secureflow.projectservice.entity.TaskPriority;
import com.secureflow.projectservice.entity.TaskStatus;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.UUID;

@RestController
@RequestMapping("/api/tasks")
@Tag(name = "Tasks", description = "Tasks inside a project: CRUD, assignment and workflow status")
@SecurityRequirement(name = "bearerAuth")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    // Create task
    @PostMapping
    @Operation(summary = "Create a task in a project (owner, PROJECT_ADMIN or EDITOR)")
    public ResponseEntity<TaskResponse> createTask(
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        TaskResponse response = taskService.createTask(
                request,
                authUserId
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // Page through a project's tasks
    @GetMapping
    @Operation(summary = "Page through a project's tasks, filtered by status, priority, assignee and title/description search")
    public ResponseEntity<PageResponse<TaskResponse>> getTasksByProject(
            @RequestParam UUID projectId,
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) TaskPriority priority,
            @RequestParam(required = false) UUID assignedTo,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return ResponseEntity.ok(
                taskService.searchTasks(
                        projectId,
                        status,
                        priority,
                        assignedTo,
                        search,
                        page,
                        size,
                        sortBy,
                        direction,
                        authUserId
                )
        );
    }

    // Get task by ID
    @GetMapping("/{taskId}")
    @Operation(summary = "Get one task")
    public ResponseEntity<TaskResponse> getTask(
            @PathVariable UUID taskId,
            @RequestParam UUID projectId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return ResponseEntity.ok(
                taskService.getTask(taskId, projectId, authUserId)
        );
    }

    // Update task
    @PutMapping("/{taskId}")
    @Operation(summary = "Update a task's title, description, priority and due date")
    public ResponseEntity<TaskResponse> updateTask(
            @PathVariable UUID taskId,
            @RequestParam UUID projectId,
            @Valid @RequestBody UpdateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return ResponseEntity.ok(
                taskService.updateTask(
                        taskId,
                        projectId,
                        request,
                        authUserId
                )
        );
    }

    // Delete task
    @DeleteMapping("/{taskId}")
    @Operation(summary = "Delete a task")
    public ResponseEntity<Void> deleteTask(
            @PathVariable UUID taskId,
            @RequestParam UUID projectId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        taskService.deleteTask(taskId, projectId, authUserId);

        return ResponseEntity.noContent().build();
    }

    // Assign task
    @PatchMapping("/{taskId}/assignment")
    @Operation(summary = "Assign a task to a project member")
    public ResponseEntity<TaskResponse> assignTask(
            @PathVariable UUID taskId,
            @RequestParam UUID projectId,
            @Valid @RequestBody AssignTaskRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterAuthUserId = UUID.fromString(jwt.getSubject());

        return ResponseEntity.ok(
                taskService.assignTask(
                        taskId,
                        projectId,
                        request.assigneeAuthUserId(),
                        requesterAuthUserId
                )
        );
    }

    // Update task workflow status
    @PatchMapping("/{taskId}/status")
    @Operation(summary = "Move a task to another workflow status")
    public ResponseEntity<TaskResponse> updateTaskStatus(
            @PathVariable UUID taskId,
            @RequestParam UUID projectId,
            @Valid @RequestBody UpdateTaskStatusRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return ResponseEntity.ok(
                taskService.updateTaskStatus(
                        taskId,
                        projectId,
                        request.status(),
                        authUserId
                )
        );
    }

}