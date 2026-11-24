package com.secureflow.userservice.dto;

import java.util.UUID;

public record InternalUserResponse(
        UUID id,
        String email,
        String status
) {
}