package com.secureflow.projectservice.service;

import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectMemberRole;
import com.secureflow.projectservice.repository.ProjectMemberRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.UUID;

@Service
public class ProjectAuthorizationService {

    private final ProjectMemberRepository projectMemberRepository;

    public ProjectAuthorizationService(
            ProjectMemberRepository projectMemberRepository
    ) {
        this.projectMemberRepository = projectMemberRepository;
    }

    // Project owner always has full access.
    private boolean isOwner(Project project, UUID userId) {
        return project.getOwnerId().equals(userId);
    }

    // Retrieve project membership.
    private ProjectMember getMembership(
            UUID projectId,
            UUID userId
    ) {
        return projectMemberRepository
                .findByProjectIdAndUserId(projectId, userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "You are not a member of this project"
                ));
    }

    // True when the user owns the project or is one of its members.
    public boolean isOwnerOrMember(Project project, UUID userId) {
        return isOwner(project, userId)
                || projectMemberRepository.existsByProjectIdAndUserId(project.getId(), userId);
    }

    // ORG_ADMIN and SUPER_ADMIN can see every project in their organization.
    // Callers have already checked that the project belongs to the user's organization.
    public boolean isOrganizationAdmin(InternalUserResponse user) {
        Set<String> roles = user.roles();
        return roles != null
                && (roles.contains("ORG_ADMIN") || roles.contains("SUPER_ADMIN"));
    }

    // Check whether user can view the project, its members and its tasks:
    // the owner, project members, and organization admins.
    public void requireCanView(Project project, InternalUserResponse user) {

        if (isOrganizationAdmin(user) || isOwner(project, user.userId())) {
            return;
        }

        getMembership(project.getId(), user.userId());
    }

    // Check whether user can edit the project or its tasks.
    public void requireCanEdit(Project project, UUID userId) {

        if (isOwner(project, userId)) {
            return;
        }

        ProjectMember member = getMembership(project.getId(), userId);

        if (member.getRole() != ProjectMemberRole.PROJECT_ADMIN
                && member.getRole() != ProjectMemberRole.EDITOR) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You do not have permission to modify this project"
            );
        }
    }

    // Check whether user can perform administrative operations.
    public void requireCanManage(Project project, UUID userId) {

        if (isOwner(project, userId)) {
            return;
        }

        ProjectMember member = getMembership(project.getId(), userId);

        if (member.getRole() != ProjectMemberRole.PROJECT_ADMIN) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only project owners and project admins can perform this action"
            );
        }
    }
}