package com.secureflow.userservice.exception;

import com.secureflow.userservice.controller.InternalUserController;
import com.secureflow.userservice.entity.User;
import com.secureflow.userservice.repository.UserRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Checks the shared error format, using a small test controller and the real InternalUserController.
class GlobalExceptionHandlerTest {

    record Body(@NotBlank(message = "Name is required") String name,
                @Email(message = "Email must be valid") String email) {
    }

    @RestController
    @RequestMapping("/test")
    static class ThrowingController {

        @PostMapping("/valid")
        String valid(@Valid @RequestBody Body body) {
            return "ok";
        }

        @GetMapping("/forbidden")
        String forbidden() {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot access another organization's users");
        }

        @GetMapping("/boom")
        String boom() {
            throw new IllegalStateException("secret internal detail");
        }

        @GetMapping("/users/{id}")
        String user(@PathVariable UUID id) {
            return id.toString();
        }
    }

    private UserRepository userRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ThrowingController(), new InternalUserController(userRepository))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void validationErrorsListEachField() throws Exception {
        mockMvc.perform(post("/test/valid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"email\":\"nope\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.name").value("Name is required"))
                .andExpect(jsonPath("$.fieldErrors.email").value("Email must be valid"))
                .andExpect(jsonPath("$.path").value("/test/valid"));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mockMvc.perform(post("/test/valid").contentType(MediaType.APPLICATION_JSON).content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));
    }

    @Test
    void responseStatusExceptionKeepsStatusAndReason() throws Exception {
        mockMvc.perform(get("/test/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("You cannot access another organization's users"));
    }

    @Test
    void invalidUuidIs400() throws Exception {
        mockMvc.perform(get("/test/users/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'id'"));
    }

    @Test
    void unexpectedErrorsHideDetails() throws Exception {
        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    @Test
    void internalLookupOfUnknownUserIs404() throws Exception {
        UUID authUserId = UUID.randomUUID();
        when(userRepository.findByAuthUserId(authUserId)).thenReturn(Optional.empty());

        mockMvc.perform(get("/internal/users/{id}", authUserId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User profile not found"));
    }

    @Test
    void internalLookupOfUserWithoutOrganizationReturnsNullOrganization() throws Exception {
        UUID authUserId = UUID.randomUUID();
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setAuthUserId(authUserId);
        user.setEmail("u@example.test");
        user.setActive(true);
        user.setRoles(new HashSet<>());
        when(userRepository.findByAuthUserId(authUserId)).thenReturn(Optional.of(user));

        mockMvc.perform(get("/internal/users/{id}", authUserId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").doesNotExist());
    }
}
