package com.secureflow.projectservice.service;

import com.secureflow.projectservice.client.UserServiceClient;
import com.secureflow.projectservice.dto.CreateTaskRequest;
import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.dto.PageResponse;
import com.secureflow.projectservice.dto.TaskResponse;
import com.secureflow.projectservice.dto.UpdateTaskRequest;
import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectMemberRole;
import com.secureflow.projectservice.entity.Task;
import com.secureflow.projectservice.entity.TaskPriority;
import com.secureflow.projectservice.entity.TaskStatus;
import com.secureflow.projectservice.repository.ProjectMemberRepository;
import com.secureflow.projectservice.repository.ProjectRepository;
import com.secureflow.projectservice.repository.TaskRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TaskServiceTest {

    private final UUID orgId = UUID.randomUUID();
    private final UUID otherOrgId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID taskId = UUID.randomUUID();

    private final UUID ownerAuth = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private final UUID viewerAuth = UUID.randomUUID();
    private final UUID viewerId = UUID.randomUUID();
    private final UUID editorAuth = UUID.randomUUID();
    private final UUID editorId = UUID.randomUUID();
    private final UUID nonMemberAuth = UUID.randomUUID();
    private final UUID nonMemberId = UUID.randomUUID();
    private final UUID outsiderAuth = UUID.randomUUID();
    private final UUID inactiveAuth = UUID.randomUUID();
    private final UUID noOrgAuth = UUID.randomUUID();

    private TaskRepository taskRepository;
    private ProjectRepository projectRepository;
    private ProjectMemberRepository memberRepository;
    private UserServiceClient userServiceClient;
    private TaskService service;
    private Project project;
    private Task task;

    @BeforeEach
    void setUp() {
        taskRepository = mock(TaskRepository.class);
        projectRepository = mock(ProjectRepository.class);
        memberRepository = mock(ProjectMemberRepository.class);
        userServiceClient = mock(UserServiceClient.class);

        service = new TaskService(
                taskRepository,
                projectRepository,
                userServiceClient,
                new ProjectAuthorizationService(memberRepository),
                mock(ApplicationEventPublisher.class)
        );

        project = mock(Project.class);
        when(project.getId()).thenReturn(projectId);
        when(project.getOrganizationId()).thenReturn(orgId);
        when(project.getOwnerId()).thenReturn(ownerId);
        when(projectRepository.findByIdAndOrganizationId(projectId, orgId)).thenReturn(Optional.of(project));
        when(projectRepository.findByIdAndOrganizationId(projectId, otherOrgId)).thenReturn(Optional.empty());

        stubUser(ownerAuth, ownerId, orgId, true);
        stubUser(viewerAuth, viewerId, orgId, true);
        stubUser(editorAuth, editorId, orgId, true);
        stubUser(nonMemberAuth, nonMemberId, orgId, true);
        stubUser(outsiderAuth, UUID.randomUUID(), otherOrgId, true);
        stubUser(inactiveAuth, UUID.randomUUID(), orgId, false);
        stubUser(noOrgAuth, UUID.randomUUID(), null, true);

        membership(viewerId, ProjectMemberRole.VIEWER);
        membership(editorId, ProjectMemberRole.EDITOR);

        task = new Task();
        task.setId(taskId);
        task.setProjectId(projectId);
        task.setTitle("Write docs");
        task.setStatus(TaskStatus.TODO);
        when(taskRepository.findByIdAndProjectId(taskId, projectId)).thenReturn(Optional.of(task));
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private void stubUser(UUID authId, UUID userId, UUID org, boolean active) {
        when(userServiceClient.getUser(authId))
                .thenReturn(new InternalUserResponse(userId, authId, org, "u@example.test", active, Set.of("MEMBER")));
    }

    private void membership(UUID userId, ProjectMemberRole role) {
        ProjectMember m = new ProjectMember();
        m.setProjectId(projectId);
        m.setUserId(userId);
        m.setRole(role);
        when(memberRepository.findByProjectIdAndUserId(projectId, userId)).thenReturn(Optional.of(m));
        when(memberRepository.existsByProjectIdAndUserId(projectId, userId)).thenReturn(true);
    }

    private static HttpStatus statusOf(Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(ex.getStatusCode().value());
    }

    // ---- create ----

    @Test
    void editorCreatesTaskWithDefaults() {
        TaskResponse created = service.createTask(
                new CreateTaskRequest("New task", null, projectId, null, null), editorAuth);

        assertEquals(TaskStatus.TODO, created.status());
        assertEquals(TaskPriority.MEDIUM, created.priority());
        assertEquals(editorId, created.createdBy());
        assertNull(created.assignedTo());
    }

    @Test
    void viewerCannotCreateTask() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.createTask(new CreateTaskRequest("x", null, projectId, null, null), viewerAuth)));
        verify(taskRepository, never()).save(any());
    }

    @Test
    void nonMemberCannotCreateTask() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.createTask(new CreateTaskRequest("x", null, projectId, null, null), nonMemberAuth)));
    }

    // ---- read ----

    @Test
    void viewerCanListTasks() {
        when(taskRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(task)));

        PageResponse<TaskResponse> page = service.searchTasks(
                projectId, TaskStatus.TODO, null, null, "docs", 0, 20, "createdAt", "desc", viewerAuth);

        assertEquals(1, page.totalElements());
        assertEquals("Write docs", page.content().get(0).title());
    }

    @Test
    void nonMemberCannotListTasks() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.searchTasks(projectId, null, null, null, null, 0, 20, "createdAt", "desc", nonMemberAuth)));
    }

    @Test
    void invalidPagingIsRejected() {
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() ->
                service.searchTasks(projectId, null, null, null, null, -1, 20, "createdAt", "desc", ownerAuth)));
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() ->
                service.searchTasks(projectId, null, null, null, null, 0, 500, "createdAt", "desc", ownerAuth)));
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() ->
                service.searchTasks(projectId, null, null, null, null, 0, 20, "passwordHash", "desc", ownerAuth)));
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() ->
                service.searchTasks(projectId, null, null, null, null, 0, 20, "createdAt", "sideways", ownerAuth)));
    }

    @Test
    void taskFromAnotherProjectIsNotFound() {
        UUID otherTask = UUID.randomUUID();
        when(taskRepository.findByIdAndProjectId(otherTask, projectId)).thenReturn(Optional.empty());

        assertEquals(HttpStatus.NOT_FOUND, statusOf(() -> service.getTask(otherTask, projectId, ownerAuth)));
    }

    // ---- update / status / delete ----

    @Test
    void editorUpdatesTaskButKeepsPriorityWhenNull() {
        task.setPriority(TaskPriority.HIGH);

        TaskResponse updated = service.updateTask(
                taskId, projectId, new UpdateTaskRequest("Renamed", "d", null, null), editorAuth);

        assertEquals("Renamed", updated.title());
        assertEquals(TaskPriority.HIGH, updated.priority());
    }

    @Test
    void editorMovesTaskThroughWorkflow() {
        assertEquals(TaskStatus.IN_PROGRESS,
                service.updateTaskStatus(taskId, projectId, TaskStatus.IN_PROGRESS, editorAuth).status());
        assertEquals(TaskStatus.COMPLETED,
                service.updateTaskStatus(taskId, projectId, TaskStatus.COMPLETED, editorAuth).status());
    }

    @Test
    void viewerCannotChangeStatus() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.updateTaskStatus(taskId, projectId, TaskStatus.COMPLETED, viewerAuth)));
        assertEquals(TaskStatus.TODO, task.getStatus());
    }

    @Test
    void viewerCannotDeleteButOwnerCan() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.deleteTask(taskId, projectId, viewerAuth)));
        verify(taskRepository, never()).delete(any(Task.class));

        service.deleteTask(taskId, projectId, ownerAuth);
        verify(taskRepository).delete(task);
    }

    // ---- assignment ----

    @Test
    void assignToProjectMember() {
        TaskResponse assigned = service.assignTask(taskId, projectId, viewerAuth, ownerAuth);
        assertEquals(viewerId, assigned.assignedTo());
    }

    @Test
    void assignToOwnerWorksWithoutMembershipRow() {
        TaskResponse assigned = service.assignTask(taskId, projectId, ownerAuth, editorAuth);
        assertEquals(ownerId, assigned.assignedTo());
    }

    @Test
    void cannotAssignToNonMember() {
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() ->
                service.assignTask(taskId, projectId, nonMemberAuth, ownerAuth)));
        assertNull(task.getAssignedTo());
    }

    @Test
    void cannotAssignToUserFromAnotherOrganization() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.assignTask(taskId, projectId, outsiderAuth, ownerAuth)));
    }

    @Test
    void cannotAssignToInactiveUser() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.assignTask(taskId, projectId, inactiveAuth, ownerAuth)));
    }

    @Test
    void viewerCannotAssign() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.assignTask(taskId, projectId, editorAuth, viewerAuth)));
    }

    // ---- requester edge cases ----

    @Test
    void inactiveRequesterIsRejected() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.getTask(taskId, projectId, inactiveAuth)));
    }

    @Test
    void requesterWithoutOrganizationIsRejected() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.getTask(taskId, projectId, noOrgAuth)));
    }

    @Test
    void userFromAnotherOrganizationSeesProjectAsNotFound() {
        assertEquals(HttpStatus.NOT_FOUND, statusOf(() -> service.getTask(taskId, projectId, outsiderAuth)));
        verify(taskRepository, never()).findByIdAndProjectId(eq(taskId), any());
    }
}
