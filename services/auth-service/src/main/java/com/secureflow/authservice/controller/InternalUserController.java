package com.secureflow.authservice.controller;

import com.secureflow.authservice.dto.InternalUserResponse;
import com.secureflow.authservice.entity.User;
import com.secureflow.authservice.repository.UserRepository;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/internal/users")
public class InternalUserController {

    private final UserRepository userRepository;

    public InternalUserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/{id}")
    public InternalUserResponse getUser(@PathVariable UUID id) {

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Auth user not found"
                ));

        return new InternalUserResponse(
                user.getId(),
                user.getEmail(),
                user.getStatus()
        );
    }
}