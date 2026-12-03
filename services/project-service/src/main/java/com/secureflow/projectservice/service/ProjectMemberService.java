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

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class ProjectMemberService {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final UserServiceClient userServiceClient;
    private final ProjectAuthorizationService projectAuthorizationService;

    public ProjectMemberService(
            ProjectRepository projectRepository,
            ProjectMemberRepository projectMemberRepository,
            UserServiceClient userServiceClient,
            ProjectAuthorizationService projectAuthorizationService
    ) {
        this.projectRepository = projectRepository;
        this.projectMemberRepository = projectMemberRepository;
        this.userServiceClient = userServiceClient;
        this.projectAuthorizationService = projectAuthorizationService;
    }

    // Resolve authenticated user and verify active status and organization.
    private InternalUserResponse getActiveUser(UUID authUserId) {

        InternalUserResponse user = userServiceClient.getUser(authUserId);

        if (!user.active()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Your account is inactive"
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

    // Load a project only if it belongs to the requester's organization.
    private Project getProjectInOrganization(
            UUID projectId,
            InternalUserResponse user
    ) {
        return projectRepository
                .findByIdAndOrganizationId(projectId, user.organizationId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Project not found"
                ));
    }

    private ProjectMember getMember(UUID projectId, UUID userId) {
        return projectMemberRepository
                .findByProjectIdAndUserId(projectId, userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Project member not found"
                ));
    }

    // List members: anyone who can view the project.
    @Transactional(readOnly = true)
    public List<ProjectMemberResponse> getMembers(
            UUID projectId,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);
        Project project = getProjectInOrganization(projectId, user);

        projectAuthorizationService.requireCanView(project, user);

        return projectMemberRepository
                .findAllByProjectIdOrderByJoinedAtAsc(project.getId())
                .stream()
                .map(member -> toResponse(member, project))
                .toList();
    }

    // Add member: project owner or PROJECT_ADMIN only.
    @Transactional
    public ProjectMemberResponse addMember(
            UUID projectId,
            AddProjectMemberRequest request,
            UUID authUserId
    ) {
        InternalUserResponse requester = getActiveUser(authUserId);
        Project project = getProjectInOrganization(projectId, requester);

        projectAuthorizationService.requireCanManage(project, requester.userId());

        InternalUserResponse newMember =
                userServiceClient.getUser(request.authUserId());

        if (!newMember.active()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cannot add an inactive user to a project"
            );
        }

        if (!project.getOrganizationId().equals(newMember.organizationId())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "User does not belong to this project's organization"
            );
        }

        if (projectMemberRepository.existsByProjectIdAndUserId(
                project.getId(), newMember.userId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "User is already a member of this project"
            );
        }

        ProjectMember member = new ProjectMember();
        member.setProjectId(project.getId());
        member.setUserId(newMember.userId());
        member.setRole(
                request.role() != null ? request.role() : ProjectMemberRole.VIEWER
        );

        return toResponse(projectMemberRepository.save(member), project);
    }

    // Change a member's role: project owner or PROJECT_ADMIN only.
    @Transactional
    public ProjectMemberResponse updateMemberRole(
            UUID projectId,
            UUID memberUserId,
            ProjectMemberRole role,
            UUID authUserId
    ) {
        InternalUserResponse requester = getActiveUser(authUserId);
        Project project = getProjectInOrganization(projectId, requester);

        projectAuthorizationService.requireCanManage(project, requester.userId());

        if (project.getOwnerId().equals(memberUserId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The project owner's role cannot be changed"
            );
        }

        ProjectMember member = getMember(project.getId(), memberUserId);
        member.setRole(role);

        return toResponse(projectMemberRepository.save(member), project);
    }

    // Remove a member: project owner or PROJECT_ADMIN, or members removing themselves.
    @Transactional
    public void removeMember(
            UUID projectId,
            UUID memberUserId,
            UUID authUserId
    ) {
        InternalUserResponse requester = getActiveUser(authUserId);
        Project project = getProjectInOrganization(projectId, requester);

        if (project.getOwnerId().equals(memberUserId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The project owner cannot be removed"
            );
        }

        if (!requester.userId().equals(memberUserId)) {
            projectAuthorizationService.requireCanManage(project, requester.userId());
        }

        projectMemberRepository.delete(getMember(project.getId(), memberUserId));
    }

    private ProjectMemberResponse toResponse(ProjectMember member, Project project) {
        return new ProjectMemberResponse(
                member.getId(),
                member.getProjectId(),
                member.getUserId(),
                member.getRole(),
                project.getOwnerId().equals(member.getUserId()),
                member.getJoinedAt()
        );
    }
}
