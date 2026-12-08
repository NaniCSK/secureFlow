package com.secureflow.userservice.controller;

import com.secureflow.userservice.dto.UserResponse;
import com.secureflow.userservice.service.UserService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import com.secureflow.userservice.dto.CreateUserRequest;
import com.secureflow.userservice.dto.UpdateRolesRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import com.secureflow.userservice.dto.PageResponse;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.UUID;

@RestController
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    // Declared before /{id} for readability; Spring prefers the literal path anyway.
    @GetMapping("/api/users/me")
    public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return userService.getCurrentUser(UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/api/users/{id}")
    public UserResponse getUser(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterId = UUID.fromString(jwt.getSubject());

        return userService.getUser(id, requesterId);
    }

    @GetMapping("/api/organizations/{organizationId}/users")
    public PageResponse<UserResponse> getUsersByOrganization(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "name") String sortBy,
            @RequestParam(defaultValue = "asc") String direction
    ) {
        UUID requesterId = UUID.fromString(jwt.getSubject());

        return userService.getUsersByOrganization(
                organizationId,
                requesterId,
                page,
                size,
                search,
                sortBy,
                direction
        );
    }

    @PostMapping("/api/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createUser(
            @Valid @RequestBody CreateUserRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterId = UUID.fromString(jwt.getSubject());

        return userService.createUser(request, requesterId);
    }

    // Replace a user's organization roles: {"roles": ["MANAGER"]}. Publishes RoleChanged.
    @PutMapping("/api/users/{id}/roles")
    public UserResponse changeRoles(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateRolesRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterId = UUID.fromString(jwt.getSubject());

        return userService.changeRoles(id, request, requesterId);
    }


}