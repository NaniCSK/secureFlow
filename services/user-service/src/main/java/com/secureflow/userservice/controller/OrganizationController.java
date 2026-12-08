package com.secureflow.userservice.controller;

import com.secureflow.userservice.dto.OrganizationRequest;
import com.secureflow.userservice.dto.OrganizationResponse;
import com.secureflow.userservice.service.OrganizationService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations")
public class OrganizationController {

    private final OrganizationService organizationService;

    public OrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @PostMapping
    public ResponseEntity<OrganizationResponse> create(
            @Valid @RequestBody OrganizationRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        UUID authUserId = UUID.fromString(jwt.getSubject());
        String email = jwt.getClaimAsString("email");

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(organizationService.create(request, authUserId, email));
    }

    @GetMapping
    public ResponseEntity<List<OrganizationResponse>> findAll(
            @AuthenticationPrincipal Jwt jwt) {

        return ResponseEntity.ok(organizationService.findAll(requester(jwt)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrganizationResponse> findById(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {

        return ResponseEntity.ok(organizationService.findById(id, requester(jwt)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<OrganizationResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody OrganizationRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        return ResponseEntity.ok(
                organizationService.update(id, request, requester(jwt))
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {

        organizationService.delete(id, requester(jwt));
        return ResponseEntity.noContent().build();
    }

    private static UUID requester(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}