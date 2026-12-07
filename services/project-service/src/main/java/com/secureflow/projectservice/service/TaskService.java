
package com.secureflow.projectservice.service;

import com.secureflow.projectservice.client.UserServiceClient;
import com.secureflow.projectservice.dto.CreateTaskRequest;
import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.dto.TaskResponse;
import com.secureflow.projectservice.dto.UpdateTaskRequest;
import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.Task;
import com.secureflow.projectservice.entity.TaskPriority;
import com.secureflow.projectservice.entity.TaskStatus;
import com.secureflow.projectservice.repository.ProjectRepository;
import com.secureflow.projectservice.repository.TaskRepository;
import com.secureflow.projectservice.repository.TaskSpecifications;
import com.secureflow.projectservice.dto.PageResponse;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.UUID;

import com.secureflow.projectservice.config.KafkaTopicConfig;
import com.secureflow.projectservice.event.EventEnvelope;
import com.secureflow.projectservice.event.OutgoingEvent;
import com.secureflow.projectservice.event.TaskAssignedPayload;
import org.springframework.context.ApplicationEventPublisher;

@Service
@Transactional
public class TaskService {

    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final UserServiceClient userServiceClient;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final ApplicationEventPublisher eventPublisher;

    static final Set<String> SORT_FIELDS =
            Set.of("createdAt", "updatedAt", "title", "dueDate", "status", "priority");

    public TaskService(
            TaskRepository taskRepository,
            ProjectRepository projectRepository,
            UserServiceClient userServiceClient,
            ProjectAuthorizationService projectAuthorizationService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.taskRepository = taskRepository;
        this.projectRepository = projectRepository;
        this.userServiceClient = userServiceClient;
        this.projectAuthorizationService = projectAuthorizationService;
        this.eventPublisher = eventPublisher;
    }

    // Resolve the authenticated user through User Service.
    private InternalUserResponse getActiveUser(UUID authUserId) {

        InternalUserResponse user = userServiceClient.getUser(authUserId);

        if (!user.active()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Inactive users cannot access tasks"
            );
        }

        if (user.organizationId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "User does not belong to an organization"
            );
        }

        return user;
    }

    // Verify that the project belongs to the user's organization.
    private Project getAuthorizedProject(
            UUID projectId,
            UUID organizationId
    ) {
        return projectRepository
                .findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Project not found in your organization"
                ));
    }

    // Create a task.
    public TaskResponse createTask(
            CreateTaskRequest request,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        Project project = getAuthorizedProject(
                request.projectId(),
                user.organizationId()
        );

        projectAuthorizationService.requireCanEdit(
                project,
                user.userId()
        );

        Task task = new Task();

        task.setTitle(request.title());
        task.setDescription(request.description());
        task.setProjectId(project.getId());
        task.setCreatedBy(user.userId());
        task.setAssignedTo(null);
        task.setStatus(TaskStatus.TODO);

        task.setPriority(
                request.priority() != null
                        ? request.priority()
                        : TaskPriority.MEDIUM
        );

        task.setDueDate(request.dueDate());

        Task savedTask = taskRepository.save(task);

        return mapToResponse(savedTask);
    }

    // Page through a project's tasks, with optional status, priority,
    // assignee and title/description filters.
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> searchTasks(
            UUID projectId,
            TaskStatus status,
            TaskPriority priority,
            UUID assignedTo,
            String search,
            int page,
            int size,
            String sortBy,
            String direction,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        Project project = getAuthorizedProject(
                projectId,
                user.organizationId()
        );

        projectAuthorizationService.requireCanView(project, user);

        Pageable pageable = Paging.of(page, size, sortBy, direction, SORT_FIELDS);

        return PageResponse.from(
                taskRepository.findAll(
                        TaskSpecifications.search(
                                project.getId(),
                                status,
                                priority,
                                assignedTo,
                                Paging.likePattern(search)
                        ),
                        pageable
                ).map(this::mapToResponse)
        );
    }

    // Get an individual task.
    @Transactional(readOnly = true)
    public TaskResponse getTask(
            UUID taskId,
            UUID projectId,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        Project project = getAuthorizedProject(
                projectId,
                user.organizationId()
        );

        projectAuthorizationService.requireCanView(project, user);

        Task task = taskRepository
                .findByIdAndProjectId(taskId, projectId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Task not found"
                ));

        return mapToResponse(task);
    }

    // Update an existing task.
    public TaskResponse updateTask(
            UUID taskId,
            UUID projectId,
            UpdateTaskRequest request,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        Project project = getAuthorizedProject(
                projectId,
                user.organizationId()
        );

        projectAuthorizationService.requireCanEdit(
                project,
                user.userId()
        );

        Task task = taskRepository
                .findByIdAndProjectId(taskId, projectId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Task not found"
                ));

        task.setTitle(request.title());
        task.setDescription(request.description());

        if (request.priority() != null) {
            task.setPriority(request.priority());
        }

        task.setDueDate(request.dueDate());

        Task updatedTask = taskRepository.save(task);

        return mapToResponse(updatedTask);
    }

    // Delete a task.
    public void deleteTask(
            UUID taskId,
            UUID projectId,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        Project project = getAuthorizedProject(
                projectId,
                user.organizationId()
        );

        projectAuthorizationService.requireCanEdit(
                project,
                user.userId()
        );

        Task task = taskRepository
                .findByIdAndProjectId(taskId, projectId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Task not found"
                ));

        taskRepository.delete(task);
    }

    // Assign a task to an organization user.
    public TaskResponse assignTask(
            UUID taskId,
            UUID projectId,
            UUID assigneeAuthUserId,
            UUID requesterAuthUserId
    ) {
        InternalUserResponse requester = getActiveUser(requesterAuthUserId);

        Project project = getAuthorizedProject(
                projectId,
                requester.organizationId()
        );

        projectAuthorizationService.requireCanEdit(
                project,
                requester.userId()
        );

        Task task = taskRepository
                .findByIdAndProjectId(taskId, projectId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Task not found"
                ));

        // Resolve the assignee using their Auth Service ID.
        InternalUserResponse assignee =
                userServiceClient.getUser(assigneeAuthUserId);

        if (!assignee.active()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Cannot assign a task to an inactive user"
            );
        }

        if (!project.getOrganizationId().equals(assignee.organizationId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Cannot assign a task to a user from another organization"
            );
        }

        if (!projectAuthorizationService.isOwnerOrMember(project, assignee.userId())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Assignee must be a member of the project"
            );
        }

        UUID previousAssignee = task.getAssignedTo();     // read BEFORE overwriting

        // Store the User Service profile UUID.
        task.setAssignedTo(assignee.userId());
        Task saved = taskRepository.save(task);

        // Re-assigning to the same person is not news; don't notify.
        if (!assignee.userId().equals(previousAssignee)) {
            eventPublisher.publishEvent(new OutgoingEvent(
                    KafkaTopicConfig.PROJECT_EVENTS_TOPIC,
                    project.getId().toString(),           // key = projectId, NOT taskId
                    EventEnvelope.of(
                            "TaskAssigned",
                            project.getOrganizationId(),
                            requester.userId(),           // actor = who assigned it
                            new TaskAssignedPayload(
                                    saved.getId(),
                                    saved.getTitle(),
                                    project.getId(),
                                    project.getName(),
                                    assignee.userId(),
                                    previousAssignee      // null on first assignment
                            )
                    )
            ));
        }

        return mapToResponse(saved);


    }

    // Update task workflow status.
    public TaskResponse updateTaskStatus(
            UUID taskId,
            UUID projectId,
            TaskStatus newStatus,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        Project project = getAuthorizedProject(
                projectId,
                user.organizationId()
        );

        projectAuthorizationService.requireCanEdit(
                project,
                user.userId()
        );

        Task task = taskRepository
                .findByIdAndProjectId(taskId, projectId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Task not found"
                ));

        task.setStatus(newStatus);

        return mapToResponse(taskRepository.save(task));
    }

    // Convert entity to response DTO.
    private TaskResponse mapToResponse(Task task) {

        return new TaskResponse(
                task.getId(),
                task.getTitle(),
                task.getDescription(),
                task.getProjectId(),
                task.getAssignedTo(),
                task.getCreatedBy(),
                task.getStatus(),
                task.getPriority(),
                task.getDueDate(),
                task.getCreatedAt(),
                task.getUpdatedAt()
        );
    }
}
