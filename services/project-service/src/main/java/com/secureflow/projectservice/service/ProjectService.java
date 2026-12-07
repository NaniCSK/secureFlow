
package com.secureflow.projectservice.service;

import com.secureflow.projectservice.client.UserServiceClient;
import com.secureflow.projectservice.dto.CreateProjectRequest;
import com.secureflow.projectservice.dto.InternalUserResponse;
import com.secureflow.projectservice.dto.ProjectResponse;
import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectMemberRole;
import com.secureflow.projectservice.entity.ProjectStatus;
import com.secureflow.projectservice.dto.PageResponse;
import com.secureflow.projectservice.repository.ProjectMemberRepository;
import com.secureflow.projectservice.repository.ProjectRepository;
import com.secureflow.projectservice.repository.ProjectSpecifications;
import com.secureflow.projectservice.repository.TaskRepository;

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
import com.secureflow.projectservice.event.ProjectCreatedPayload;
import org.springframework.context.ApplicationEventPublisher;

@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final UserServiceClient userServiceClient;
    private final ProjectMemberRepository projectMemberRepository;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final TaskRepository taskRepository;
    private final ApplicationEventPublisher eventPublisher;

    static final Set<String> SORT_FIELDS =
            Set.of("createdAt", "updatedAt", "name", "dueDate", "startDate", "status");

    public ProjectService(
            ProjectRepository projectRepository,
            UserServiceClient userServiceClient,
            ProjectMemberRepository projectMemberRepository,
            ProjectAuthorizationService projectAuthorizationService,
            TaskRepository taskRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.projectRepository = projectRepository;
        this.userServiceClient = userServiceClient;
        this.projectMemberRepository = projectMemberRepository;
        this.projectAuthorizationService = projectAuthorizationService;
        this.taskRepository = taskRepository;
        this.eventPublisher = eventPublisher;
    }

    // Resolve authenticated user and verify active status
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

    // Verify that the requested organization belongs to the user
    private void verifyOrganization(
            InternalUserResponse user,
            UUID organizationId
    ) {
        if (!user.organizationId().equals(organizationId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot access another organization's projects"
            );
        }
    }

    // Validate project dates
    private void validateDates(
            CreateProjectRequest request
    ) {
        if (request.startDate() != null
                && request.dueDate() != null
                && request.dueDate().isBefore(request.startDate())) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Due date cannot be before start date"
            );
        }
    }

    // Create project
    @Transactional
    public ProjectResponse createProject(
            CreateProjectRequest request,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        verifyOrganization(user, request.organizationId());
        validateDates(request);

        Project project = new Project();

        project.setName(request.name());
        project.setDescription(request.description());

        project.setOrganizationId(user.organizationId());

        // Store User Service profile UUID, not Auth Service UUID
        project.setOwnerId(user.userId());

        project.setStatus(ProjectStatus.PLANNING);
        project.setStartDate(request.startDate());
        project.setDueDate(request.dueDate());

        Project saved = projectRepository.save(project);

        // Record the owner as a PROJECT_ADMIN member so the member list is complete.
        ProjectMember ownerMembership = new ProjectMember();
        ownerMembership.setProjectId(saved.getId());
        ownerMembership.setUserId(user.userId());
        ownerMembership.setRole(ProjectMemberRole.PROJECT_ADMIN);
        projectMemberRepository.save(ownerMembership);

        eventPublisher.publishEvent(new OutgoingEvent(
                KafkaTopicConfig.PROJECT_EVENTS_TOPIC,
                saved.getId().toString(),                 // key = projectId
                EventEnvelope.of(
                        "ProjectCreated",
                        saved.getOrganizationId(),
                        user.userId(),                    // actor = creator
                        new ProjectCreatedPayload(
                                saved.getId(),
                                saved.getName(),
                                saved.getOwnerId(),
                                saved.getStatus().name()  // enum → String
                        )
                )
        ));

        return toResponse(saved);
    }

    // Page through the projects the user can see (owned or member of; all of them
    // for organization admins), optionally filtered by status and a name/description search.
    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> searchProjects(
            UUID organizationId,
            ProjectStatus status,
            String search,
            int page,
            int size,
            String sortBy,
            String direction,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        verifyOrganization(user, organizationId);

        Pageable pageable = Paging.of(page, size, sortBy, direction, SORT_FIELDS);

        return PageResponse.from(
                projectRepository.findAll(
                        ProjectSpecifications.search(
                                user.organizationId(),
                                projectAuthorizationService.isOrganizationAdmin(user)
                                        ? null
                                        : user.userId(),
                                status,
                                Paging.likePattern(search)
                        ),
                        pageable
                ).map(this::toResponse)
        );
    }

    // Get project by ID within the authenticated user's organization
    @Transactional(readOnly = true)
    public ProjectResponse getProject(
            UUID projectId,
            UUID organizationId,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        verifyOrganization(user, organizationId);

        Project project = projectRepository
                .findByIdAndOrganizationId(
                        projectId,
                        user.organizationId()
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Project not found"
                ));

        // Only the owner, project members and organization admins may see a project.
        projectAuthorizationService.requireCanView(project, user);

        return toResponse(project);
    }

    // Update project
    @Transactional
    public ProjectResponse updateProject(
            UUID projectId,
            UUID organizationId,
            CreateProjectRequest request,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        verifyOrganization(user, organizationId);
        verifyOrganization(user, request.organizationId());
        validateDates(request);

        Project project = projectRepository
                .findByIdAndOrganizationId(
                        projectId,
                        user.organizationId()
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Project not found"
                ));

        // Only the owner, PROJECT_ADMINs and EDITORs may change a project.
        projectAuthorizationService.requireCanEdit(project, user.userId());

        project.setName(request.name());
        project.setDescription(request.description());
        project.setStartDate(request.startDate());
        project.setDueDate(request.dueDate());

        return toResponse(projectRepository.save(project));
    }

    // Change project status (PLANNING, ACTIVE, ON_HOLD, COMPLETED, CANCELLED)
    @Transactional
    public ProjectResponse updateProjectStatus(
            UUID projectId,
            UUID organizationId,
            ProjectStatus status,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        verifyOrganization(user, organizationId);

        Project project = projectRepository
                .findByIdAndOrganizationId(
                        projectId,
                        user.organizationId()
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Project not found"
                ));

        projectAuthorizationService.requireCanEdit(project, user.userId());

        project.setStatus(status);

        return toResponse(projectRepository.save(project));
    }

    // Delete project
    @Transactional
    public void deleteProject(
            UUID projectId,
            UUID organizationId,
            UUID authUserId
    ) {
        InternalUserResponse user = getActiveUser(authUserId);

        verifyOrganization(user, organizationId);

        Project project = projectRepository
                .findByIdAndOrganizationId(
                        projectId,
                        user.organizationId()
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Project not found"
                ));

        // Only the owner and PROJECT_ADMINs may delete a project.
        projectAuthorizationService.requireCanManage(project, user.userId());

        taskRepository.deleteAllByProjectId(project.getId());
        projectMemberRepository.deleteAllByProjectId(project.getId());
        projectRepository.delete(project);
    }

    private ProjectResponse toResponse(Project project) {
        return new ProjectResponse(
                project.getId(),
                project.getName(),
                project.getDescription(),
                project.getOrganizationId(),
                project.getOwnerId(),
                project.getStatus(),
                project.getStartDate(),
                project.getDueDate(),
                project.getCreatedAt(),
                project.getUpdatedAt()
        );
    }
}
