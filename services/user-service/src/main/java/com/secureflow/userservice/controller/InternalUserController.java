
package com.secureflow.userservice.controller;

import com.secureflow.userservice.dto.InternalUserResponse;
import com.secureflow.userservice.entity.User;
import com.secureflow.userservice.repository.UserRepository;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/internal/users")
public class InternalUserController {

    private final UserRepository userRepository;

    public InternalUserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/{authUserId}")
    public ResponseEntity<InternalUserResponse> getUser(
            @PathVariable UUID authUserId
    ) {

        User user = userRepository.findByAuthUserId(authUserId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "User profile not found"
                ));

        Set<String> roles = user.getRoles()
                .stream()
                .map(role -> role.getName().name())
                .collect(Collectors.toSet());

        InternalUserResponse response = new InternalUserResponse(
                user.getId(),
                user.getAuthUserId(),
                // null when the user has no organization; callers decide how to respond.
                user.getOrganization() != null ? user.getOrganization().getId() : null,
                user.getEmail(),
                user.isActive(),
                roles
        );

        return ResponseEntity.ok(response);
    }
}
