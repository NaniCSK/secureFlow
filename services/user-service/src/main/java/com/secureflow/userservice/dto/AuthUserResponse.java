package com.secureflow.userservice.dto;

import java.util.UUID;

public record AuthUserResponse(
        UUID id,
        String email,
        String status
) {
}