package com.secureflow.userservice.dto;

import com.secureflow.userservice.entity.RoleName;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;

// Replaces all of a user's organization roles, e.g. {"roles": ["MANAGER"]}.
public record UpdateRolesRequest(

        @NotEmpty(message = "At least one role is required")
        Set<RoleName> roles

) {}
