package com.secureflow.projectservice.service;

import com.secureflow.projectservice.client.UserServiceClient;
import com.secureflow.projectservice.dto.AddProjectMemberRequest;
import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.dto.ProjectMemberResponse;
import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectMemberRole;
import com.secureflow.projectservice.repository.ProjectMemberRepository;
import com.secureflow.projectservice.repository.ProjectRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProjectMemberServiceTest {

    private final UUID orgId = UUID.randomUUID();
    private final UUID otherOrgId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();

    private final UUID ownerAuthId = UUID.randomUUID();
    private final UUID ownerUserId = UUID.randomUUID();
    private final UUID memberAuthId = UUID.randomUUID();
    private final UUID memberUserId = UUID.randomUUID();
    private final UUID outsiderAuthId = UUID.randomUUID();
    private final UUID outsiderUserId = UUID.randomUUID();

    private ProjectRepository projectRepository;
    private ProjectMemberRepository memberRepository;
    private UserServiceClient userServiceClient;
    private ProjectMemberService service;
    private Project project;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        memberRepository = mock(ProjectMemberRepository.class);
        userServiceClient = mock(UserServiceClient.class);
        service = new ProjectMemberService(
                projectRepository,
                memberRepository,
                userServiceClient,
                new ProjectAuthorizationService(memberRepository)
        );

        project = mock(Project.class);
        when(project.getId()).thenReturn(projectId);
        when(project.getOrganizationId()).thenReturn(orgId);
        when(project.getOwnerId()).thenReturn(ownerUserId);
        when(projectRepository.findByIdAndOrganizationId(projectId, orgId))
                .thenReturn(Optional.of(project));

        when(userServiceClient.getUser(ownerAuthId)).thenReturn(user(ownerUserId, ownerAuthId, orgId, true));
        when(userServiceClient.getUser(memberAuthId)).thenReturn(user(memberUserId, memberAuthId, orgId, true));
        when(userServiceClient.getUser(outsiderAuthId)).thenReturn(user(outsiderUserId, outsiderAuthId, otherOrgId, true));

        when(memberRepository.save(any(ProjectMember.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private static InternalUserResponse user(UUID userId, UUID authId, UUID org, boolean active) {
        return new InternalUserResponse(userId, authId, org, "u@example.test", active, Set.of("MEMBER"));
    }

    private ProjectMember membership(UUID userId, ProjectMemberRole role) {
        ProjectMember m = new ProjectMember();
        m.setProjectId(projectId);
        m.setUserId(userId);
        m.setRole(role);
        return m;
    }

    @Test
    void ownerCanAddMemberWithDefaultViewerRole() {
        ProjectMemberResponse response = service.addMember(
                projectId, new AddProjectMemberRequest(memberAuthId, null), ownerAuthId);

        assertEquals(memberUserId, response.userId());
        assertEquals(ProjectMemberRole.VIEWER, response.role());
        assertFalse(response.owner());
    }

    @Test
    void cannotAddUserFromAnotherOrganization() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.addMember(projectId, new AddProjectMemberRequest(outsiderAuthId, ProjectMemberRole.EDITOR), ownerAuthId));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(memberRepository, never()).save(any());
    }

    @Test
    void cannotAddExistingMemberTwice() {
        when(memberRepository.existsByProjectIdAndUserId(projectId, memberUserId)).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.addMember(projectId, new AddProjectMemberRequest(memberAuthId, null), ownerAuthId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void editorCannotAddMembers() {
        when(memberRepository.findByProjectIdAndUserId(projectId, memberUserId))
                .thenReturn(Optional.of(membership(memberUserId, ProjectMemberRole.EDITOR)));
        UUID thirdAuth = UUID.randomUUID();
        when(userServiceClient.getUser(thirdAuth)).thenReturn(user(UUID.randomUUID(), thirdAuth, orgId, true));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.addMember(projectId, new AddProjectMemberRequest(thirdAuth, null), memberAuthId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void userFromAnotherOrganizationGets404() {
        when(projectRepository.findByIdAndOrganizationId(projectId, otherOrgId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.getMembers(projectId, outsiderAuthId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void ownerCannotBeRemovedOrDemoted() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () ->
                service.removeMember(projectId, ownerUserId, ownerAuthId)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () ->
                service.updateMemberRole(projectId, ownerUserId, ProjectMemberRole.VIEWER, ownerAuthId)).getStatusCode());
    }

    @Test
    void memberCanRemoveThemselves() {
        ProjectMember self = membership(memberUserId, ProjectMemberRole.VIEWER);
        when(memberRepository.findByProjectIdAndUserId(projectId, memberUserId)).thenReturn(Optional.of(self));

        service.removeMember(projectId, memberUserId, memberAuthId);

        verify(memberRepository).delete(self);
    }

    @Test
    void ownerCanChangeMemberRole() {
        when(memberRepository.findByProjectIdAndUserId(projectId, memberUserId))
                .thenReturn(Optional.of(membership(memberUserId, ProjectMemberRole.VIEWER)));

        ProjectMemberResponse response = service.updateMemberRole(
                projectId, memberUserId, ProjectMemberRole.EDITOR, ownerAuthId);

        assertEquals(ProjectMemberRole.EDITOR, response.role());
    }
}
