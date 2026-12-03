package com.secureflow.projectservice.controller;

import com.secureflow.projectservice.config.SecurityConfig;
import com.secureflow.projectservice.dto.AddProjectMemberRequest;
import com.secureflow.projectservice.dto.CreateProjectRequest;
import com.secureflow.projectservice.dto.PageResponse;
import com.secureflow.projectservice.dto.ProjectMemberResponse;
import com.secureflow.projectservice.dto.ProjectResponse;
import com.secureflow.projectservice.entity.ProjectMemberRole;
import com.secureflow.projectservice.entity.ProjectStatus;
import com.secureflow.projectservice.entity.TaskStatus;
import com.secureflow.projectservice.exception.UserServiceException;
import com.secureflow.projectservice.service.ProjectMemberService;
import com.secureflow.projectservice.service.ProjectService;
import com.secureflow.projectservice.service.TaskService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// HTTP-level tests: security, request validation, parameter binding and the shared error format.
// Services are mocked; no database or User Service is needed.
@WebMvcTest(controllers = {ProjectController.class, TaskController.class, ProjectMemberController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = "jwt.secret=test-secret-that-is-at-least-32-bytes-long!!")
class ProjectApiTest {

    private final UUID authUserId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProjectService projectService;

    @MockitoBean
    private TaskService taskService;

    @MockitoBean
    private ProjectMemberService projectMemberService;

    private RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(authUserId.toString()));
    }

    private ProjectResponse project(String name) {
        return new ProjectResponse(projectId, name, null, orgId, UUID.randomUUID(),
                ProjectStatus.PLANNING, null, null, Instant.now(), Instant.now());
    }

    // ---- security ----

    @Test
    void requestWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/projects").param("organizationId", orgId.toString()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(projectService);
    }

    @Test
    void requestWithInvalidTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/projects")
                        .param("organizationId", orgId.toString())
                        .header("Authorization", "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized());
    }

    // ---- happy paths ----

    @Test
    void createProjectReturns201AndPassesCallerId() throws Exception {
        when(projectService.createProject(any(CreateProjectRequest.class), eq(authUserId)))
                .thenReturn(project("Apollo"));

        mockMvc.perform(post("/api/projects").with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Apollo\",\"organizationId\":\"" + orgId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Apollo"));
    }

    @Test
    void listProjectsBindsPagingAndFilters() throws Exception {
        when(projectService.searchProjects(eq(orgId), eq(ProjectStatus.ACTIVE), eq("apo"),
                eq(2), eq(5), eq("name"), eq("asc"), eq(authUserId)))
                .thenReturn(new PageResponse<>(List.of(project("Apollo")), 2, 5, 11, 3, true));

        mockMvc.perform(get("/api/projects").with(user())
                        .param("organizationId", orgId.toString())
                        .param("status", "ACTIVE")
                        .param("search", "apo")
                        .param("page", "2")
                        .param("size", "5")
                        .param("sortBy", "name")
                        .param("direction", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Apollo"))
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void listProjectsUsesDefaults() throws Exception {
        when(projectService.searchProjects(eq(orgId), isNull(), isNull(), eq(0), eq(20),
                eq("createdAt"), eq("desc"), eq(authUserId)))
                .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0, true));

        mockMvc.perform(get("/api/projects").with(user()).param("organizationId", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void addMemberReturns201() throws Exception {
        UUID newMemberAuth = UUID.randomUUID();
        when(projectMemberService.addMember(eq(projectId), any(AddProjectMemberRequest.class), eq(authUserId)))
                .thenReturn(new ProjectMemberResponse(UUID.randomUUID(), projectId, UUID.randomUUID(),
                        ProjectMemberRole.EDITOR, false, Instant.now()));

        mockMvc.perform(post("/api/projects/{id}/members", projectId).with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authUserId\":\"" + newMemberAuth + "\",\"role\":\"EDITOR\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("EDITOR"));
    }

    // ---- validation and binding errors use the shared error format ----

    @Test
    void blankProjectNameReturns400WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/projects").with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.name").value("Project name is required"))
                .andExpect(jsonPath("$.fieldErrors.organizationId").value("Organization ID is required"))
                .andExpect(jsonPath("$.path").value("/api/projects"));
        verifyNoInteractions(projectService);
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        mockMvc.perform(post("/api/projects").with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));
    }

    @Test
    void unknownTaskStatusReturns400() throws Exception {
        mockMvc.perform(patch("/api/tasks/{id}/status", UUID.randomUUID()).with(user())
                        .param("projectId", projectId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"FINISHED_ISH\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(taskService);
    }

    @Test
    void invalidUuidInPathReturns400() throws Exception {
        mockMvc.perform(get("/api/tasks/not-a-uuid").with(user()).param("projectId", projectId.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'taskId'"));
    }

    @Test
    void missingRequiredParameterReturns400() throws Exception {
        mockMvc.perform(get("/api/projects").with(user()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    // ---- service errors are mapped to statuses ----

    @Test
    void forbiddenFromServiceReturns403WithReason() throws Exception {
        when(taskService.updateTaskStatus(any(), any(), eq(TaskStatus.COMPLETED), eq(authUserId)))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "You do not have permission to modify this project"));

        mockMvc.perform(patch("/api/tasks/{id}/status", UUID.randomUUID()).with(user())
                        .param("projectId", projectId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("You do not have permission to modify this project"));
    }

    @Test
    void duplicateMemberReturns409() throws Exception {
        when(projectMemberService.addMember(any(), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT,
                        "User is already a member of this project"));

        mockMvc.perform(post("/api/projects/{id}/members", projectId).with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authUserId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("User is already a member of this project"));
    }

    @Test
    void userServiceDownReturns503() throws Exception {
        when(projectService.getProject(any(), any(), any()))
                .thenThrow(new UserServiceException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Unable to retrieve user from User Service", null));

        mockMvc.perform(get("/api/projects/{id}", projectId).with(user()).param("organizationId", orgId.toString()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Unable to retrieve user from User Service"));
    }

    @Test
    void unexpectedErrorReturns500WithoutDetails() throws Exception {
        when(projectService.getProject(any(), any(), any()))
                .thenThrow(new IllegalStateException("database password is hunter2"));

        mockMvc.perform(get("/api/projects/{id}", projectId).with(user()).param("organizationId", orgId.toString()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    @Test
    void invalidPageSizeFromServiceReturns400() throws Exception {
        when(taskService.searchTasks(any(), any(), any(), any(), any(), anyInt(), anyInt(), anyString(), anyString(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "size must be between 1 and 100"));

        mockMvc.perform(get("/api/tasks").with(user())
                        .param("projectId", projectId.toString())
                        .param("size", "1000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size must be between 1 and 100"));
    }
}
