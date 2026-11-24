
package com.secureflow.userservice.service;

import com.secureflow.userservice.client.AuthServiceClient;
import com.secureflow.userservice.dto.CreateUserRequest;
import com.secureflow.userservice.dto.UserResponse;
import com.secureflow.userservice.entity.Organization;
import com.secureflow.userservice.entity.Role;
import com.secureflow.userservice.entity.RoleName;
import com.secureflow.userservice.entity.User;
import com.secureflow.userservice.repository.OrganizationRepository;
import com.secureflow.userservice.repository.RoleRepository;
import com.secureflow.userservice.repository.UserRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.secureflow.userservice.dto.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final UserAuthorizationService authorizationService;
    private final RoleRepository roleRepository;
    private final AuthServiceClient authServiceClient;

    public UserService(
            UserRepository userRepository,
            OrganizationRepository organizationRepository,
            UserAuthorizationService authorizationService,
            RoleRepository roleRepository,
            AuthServiceClient authServiceClient
    ) {
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.authorizationService = authorizationService;
        this.roleRepository = roleRepository;
        this.authServiceClient = authServiceClient;
    }

    @Transactional(readOnly = true)
    public UserResponse getUser(UUID id, UUID requesterId) {

        User target = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "User not found"
                ));

        authorizationService.requireCanViewUser(requesterId, target);

        return toResponse(target);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> getUsersByOrganization(
            UUID organizationId,
            UUID requesterId,
            int page,
            int size,
            String search,
            String sortBy,
            String direction
    ) {
        if (!organizationRepository.existsById(organizationId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Organization not found"
            );
        }

        authorizationService.requireCanViewOrganizationUsers(
                requesterId,
                organizationId
        );

        if (page < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Page number cannot be negative"
            );
        }

        if (size < 1 || size > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Page size must be between 1 and 100"
            );
        }

        Set<String> allowedSortFields = Set.of(
                "name", "email", "createdAt", "updatedAt"
        );

        if (!allowedSortFields.contains(sortBy)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid sort field"
            );
        }

        Sort.Direction sortDirection;

        try {
            sortDirection = Sort.Direction.fromString(direction);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Direction must be asc or desc"
            );
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(sortDirection, sortBy)
        );

        String searchTerm = (search == null || search.isBlank())
                ? null
                : search.trim();

        Page<User> users = userRepository.searchByOrganization(
                organizationId,
                searchTerm,
                pageable
        );

        return PageResponse.from(users.map(this::toResponse));
    }

    @Transactional
    public UserResponse createUser(
            CreateUserRequest request,
            UUID requesterId
    ) {

        // 1. Verify organization exists
        Organization organization = organizationRepository
                .findById(request.organizationId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Organization not found"
                ));

        // 2. Verify requester is an admin of this organization
        authorizationService.requireCanCreateUsers(
                requesterId,
                organization.getId()
        );

        // 3. Check for duplicate email
        if (userRepository.existsByEmail(request.email())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A user with this email already exists"
            );
        }

        // 4. Check for duplicate Auth user ID
        if (userRepository.existsByAuthUserId(request.authUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This Auth account is already linked to a user profile"
            );
        }

        // 5. Verify account with Auth Service
        try {
            authServiceClient.verifyUser(
                    request.authUserId(),
                    request.email()
            );
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to verify account with Auth Service",
                    exception
            );
        }

        // 6. Retrieve default MEMBER role
        Role memberRole = roleRepository.findByName(RoleName.MEMBER)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "Default MEMBER role not configured"
                ));

        // 7. Create organization membership
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setAuthUserId(request.authUserId());
        user.setName(request.name());
        user.setEmail(request.email());
        user.setOrganization(organization);
        user.setRoles(Set.of(memberRole));
        user.setActive(true);

        User savedUser = userRepository.save(user);

        return toResponse(savedUser);
    }

    private UserResponse toResponse(User user) {

        var roleNames = user.getRoles()
                .stream()
                .map(role -> role.getName().name())
                .collect(Collectors.toSet());

        Organization organization = user.getOrganization();

        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                organization != null ? organization.getId() : null,
                organization != null ? organization.getName() : null,
                roleNames,
                user.isActive(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
