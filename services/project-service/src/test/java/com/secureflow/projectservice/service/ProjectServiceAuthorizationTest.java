package com.secureflow.projectservice.service;

import com.secureflow.projectservice.client.UserServiceClient;
import com.secureflow.projectservice.dto.CreateProjectRequest;
import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectMemberRole;
import com.secureflow.projectservice.entity.ProjectStatus;
import com.secureflow.projectservice.repository.ProjectMemberRepository;
import com.secureflow.projectservice.repository.ProjectRepository;
import com.secureflow.projectservice.repository.TaskRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProjectServiceAuthorizationTest {

    private final UUID orgId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID ownerUserId = UUID.randomUUID();
    private final UUID ownerAuthId = UUID.randomUUID();
    private final UUID otherUserId = UUID.randomUUID();
    private final UUID otherAuthId = UUID.randomUUID();

    private ProjectRepository projectRepository;
    private ProjectMemberRepository memberRepository;
    private TaskRepository taskRepository;
    private ProjectService service;
    private UserServiceClient userServiceClient;
    private Project project;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        memberRepository = mock(ProjectMemberRepository.class);
        taskRepository = mock(TaskRepository.class);
        userServiceClient = mock(UserServiceClient.class);
        service = new ProjectService(
                projectRepository,
                userServiceClient,
                memberRepository,
                new ProjectAuthorizationService(memberRepository),
                taskRepository,
                mock(ApplicationEventPublisher.class)
        );

        project = new Project();
        project.setName("Demo");
        project.setOrganizationId(orgId);
        project.setOwnerId(ownerUserId);
        when(projectRepository.findByIdAndOrganizationId(projectId, orgId)).thenReturn(Optional.of(project));
        // Like the database: a newly saved project gets an ID.
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> {
            Project p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(UUID.randomUUID());
            }
            return p;
        });

        when(userServiceClient.getUser(ownerAuthId))
                .thenReturn(new InternalUserResponse(ownerUserId, ownerAuthId, orgId, "o@example.test", true, Set.of("MEMBER")));
        when(userServiceClient.getUser(otherAuthId))
                .thenReturn(new InternalUserResponse(otherUserId, otherAuthId, orgId, "x@example.test", true, Set.of("MEMBER")));
    }

    private CreateProjectRequest request() {
        return new CreateProjectRequest("Renamed", null, orgId, null, null);
    }

    private void giveOtherUserRole(ProjectMemberRole role) {
        ProjectMember m = new ProjectMember();
        m.setProjectId(projectId);
        m.setUserId(otherUserId);
        m.setRole(role);
        when(memberRepository.findByProjectIdAndUserId(any(), eq(otherUserId))).thenReturn(Optional.of(m));
    }

    @Test
    void nonMemberInSameOrganizationCannotUpdate() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.updateProject(projectId, orgId, request(), otherAuthId));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(projectRepository, never()).save(any());
    }

    @Test
    void viewerCannotUpdate() {
        giveOtherUserRole(ProjectMemberRole.VIEWER);
        assertThrows(ResponseStatusException.class, () ->
                service.updateProject(projectId, orgId, request(), otherAuthId));
        verify(projectRepository, never()).save(any());
    }

    @Test
    void editorCanUpdate() {
        giveOtherUserRole(ProjectMemberRole.EDITOR);
        assertEquals("Renamed", service.updateProject(projectId, orgId, request(), otherAuthId).name());
    }

    @Test
    void editorCannotDelete() {
        giveOtherUserRole(ProjectMemberRole.EDITOR);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.deleteProject(projectId, orgId, otherAuthId));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(projectRepository, never()).delete(any(Project.class));
    }

    @Test
    void projectAdminCanDelete() {
        giveOtherUserRole(ProjectMemberRole.PROJECT_ADMIN);
        service.deleteProject(projectId, orgId, otherAuthId);
        verify(projectRepository).delete(project);
    }

    @Test
    void ownerCanUpdateAndDelete() {
        service.updateProject(projectId, orgId, request(), ownerAuthId);
        service.deleteProject(projectId, orgId, ownerAuthId);
        verify(projectRepository).delete(project);
        verify(memberRepository).deleteAllByProjectId(any());
        verify(taskRepository).deleteAllByProjectId(any());
    }

    @Test
    void passingAnotherOrganizationsIdIsForbidden() {
        UUID foreignOrg = UUID.randomUUID();
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
                service.getProject(projectId, foreignOrg, ownerAuthId)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
                service.searchProjects(foreignOrg, null, null, 0, 20, "createdAt", "desc", ownerAuthId)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
                service.deleteProject(projectId, foreignOrg, ownerAuthId)).getStatusCode());
    }

    @Test
    void viewerCannotChangeProjectStatusButEditorCan() {
        giveOtherUserRole(ProjectMemberRole.VIEWER);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
                service.updateProjectStatus(projectId, orgId, ProjectStatus.ACTIVE, otherAuthId)).getStatusCode());

        giveOtherUserRole(ProjectMemberRole.EDITOR);
        assertEquals(ProjectStatus.ACTIVE,
                service.updateProjectStatus(projectId, orgId, ProjectStatus.ACTIVE, otherAuthId).status());
    }

    @Test
    void createSavesOwnerAsProjectAdmin() {
        service.createProject(request(), ownerAuthId);

        verify(memberRepository).save(argThat(m ->
                m.getUserId().equals(ownerUserId) && m.getRole() == ProjectMemberRole.PROJECT_ADMIN));
    }

    @Test
    void dueDateBeforeStartDateIsRejected() {
        java.time.Instant now = java.time.Instant.now();
        CreateProjectRequest bad = new CreateProjectRequest("x", null, orgId, now, now.minusSeconds(3600));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () ->
                service.createProject(bad, ownerAuthId)).getStatusCode());
    }

    // ---- project visibility ----

    @Test
    void nonMemberCannotViewProject() {
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
                service.getProject(projectId, orgId, otherAuthId)).getStatusCode());
    }

    @Test
    void memberAndOwnerCanViewProject() {
        assertEquals("Demo", service.getProject(projectId, orgId, ownerAuthId).name());

        giveOtherUserRole(ProjectMemberRole.VIEWER);
        assertEquals("Demo", service.getProject(projectId, orgId, otherAuthId).name());
    }

    @Test
    void organizationAdminCanViewButNotEditWithoutMembership() {
        UUID adminAuth = UUID.randomUUID();
        when(userServiceClient.getUser(adminAuth)).thenReturn(new InternalUserResponse(
                UUID.randomUUID(), adminAuth, orgId, "admin@example.test", true, Set.of("ORG_ADMIN")));

        assertEquals("Demo", service.getProject(projectId, orgId, adminAuth).name());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
                service.updateProject(projectId, orgId, request(), adminAuth)).getStatusCode());
    }
}