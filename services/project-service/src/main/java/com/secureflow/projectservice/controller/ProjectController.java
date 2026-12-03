
package com.secureflow.projectservice.controller;

import com.secureflow.projectservice.dto.CreateProjectRequest;
import com.secureflow.projectservice.dto.PageResponse;
import com.secureflow.projectservice.dto.ProjectResponse;
import com.secureflow.projectservice.dto.UpdateProjectStatusRequest;
import com.secureflow.projectservice.entity.ProjectStatus;
import com.secureflow.projectservice.service.ProjectService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/projects")
@Tag(name = "Projects", description = "Create, list, update and delete projects in your organization")
@SecurityRequirement(name = "bearerAuth")
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a project; the caller becomes its owner and PROJECT_ADMIN")
    public ProjectResponse createProject(
            @Valid @RequestBody CreateProjectRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return projectService.createProject(request, authUserId);
    }

    @GetMapping
    @Operation(summary = "Page through the organization's projects, with optional status filter and name/description search")
    public PageResponse<ProjectResponse> getProjects(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) ProjectStatus status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return projectService.searchProjects(
                organizationId,
                status,
                search,
                page,
                size,
                sortBy,
                direction,
                authUserId
        );
    }

    @GetMapping("/{projectId}")
    @Operation(summary = "Get one project")
    public ProjectResponse getProject(
            @PathVariable UUID projectId,
            @RequestParam UUID organizationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return projectService.getProject(
                projectId,
                organizationId,
                authUserId
        );
    }

    @PutMapping("/{projectId}")
    @Operation(summary = "Update a project (owner, PROJECT_ADMIN or EDITOR)")
    public ProjectResponse updateProject(
            @PathVariable UUID projectId,
            @RequestParam UUID organizationId,
            @Valid @RequestBody CreateProjectRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return projectService.updateProject(
                projectId,
                organizationId,
                request,
                authUserId
        );
    }

    @PatchMapping("/{projectId}/status")
    @Operation(summary = "Change project status (owner, PROJECT_ADMIN or EDITOR)")
    public ProjectResponse updateProjectStatus(
            @PathVariable UUID projectId,
            @RequestParam UUID organizationId,
            @Valid @RequestBody UpdateProjectStatusRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        return projectService.updateProjectStatus(
                projectId,
                organizationId,
                request.status(),
                authUserId
        );
    }

    @DeleteMapping("/{projectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a project with its tasks and members (owner or PROJECT_ADMIN)")
    public void deleteProject(
            @PathVariable UUID projectId,
            @RequestParam UUID organizationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authUserId = UUID.fromString(jwt.getSubject());

        projectService.deleteProject(
                projectId,
                organizationId,
                authUserId
        );
    }
}
