package com.secureflow.projectservice.controller;

import com.secureflow.projectservice.dto.AddProjectMemberRequest;
import com.secureflow.projectservice.dto.ProjectMemberResponse;
import com.secureflow.projectservice.dto.UpdateProjectMemberRoleRequest;
import com.secureflow.projectservice.service.ProjectMemberService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/projects/{projectId}/members")
@Tag(name = "Project members", description = "Who can view, edit and manage a project")
@SecurityRequirement(name = "bearerAuth")
public class ProjectMemberController {

    private final ProjectMemberService projectMemberService;

    public ProjectMemberController(ProjectMemberService projectMemberService) {
        this.projectMemberService = projectMemberService;
    }

    @GetMapping
    @Operation(summary = "List project members (anyone who can view the project)")
    public List<ProjectMemberResponse> getMembers(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return projectMemberService.getMembers(
                projectId,
                UUID.fromString(jwt.getSubject())
        );
    }

    @PostMapping
    @Operation(summary = "Add a member by Auth Service user ID (owner or PROJECT_ADMIN); role defaults to VIEWER")
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectMemberResponse addMember(
            @PathVariable UUID projectId,
            @Valid @RequestBody AddProjectMemberRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return projectMemberService.addMember(
                projectId,
                request,
                UUID.fromString(jwt.getSubject())
        );
    }

    // userId is the member's User Service profile ID.
    @PatchMapping("/{userId}")
    @Operation(summary = "Change a member's role (owner or PROJECT_ADMIN)")
    public ProjectMemberResponse updateMemberRole(
            @PathVariable UUID projectId,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateProjectMemberRoleRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return projectMemberService.updateMemberRole(
                projectId,
                userId,
                request.role(),
                UUID.fromString(jwt.getSubject())
        );
    }

    @DeleteMapping("/{userId}")
    @Operation(summary = "Remove a member (owner or PROJECT_ADMIN), or leave the project yourself")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(
            @PathVariable UUID projectId,
            @PathVariable UUID userId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        projectMemberService.removeMember(
                projectId,
                userId,
                UUID.fromString(jwt.getSubject())
        );
    }
}
