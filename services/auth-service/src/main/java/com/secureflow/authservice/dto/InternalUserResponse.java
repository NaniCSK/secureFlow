package com.secureflow.authservice.dto;

import java.util.UUID;

public record InternalUserResponse(
        UUID id,
        String email,
        String status
) {}