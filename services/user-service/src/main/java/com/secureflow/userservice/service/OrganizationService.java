package com.secureflow.userservice.service;

import com.secureflow.userservice.dto.OrganizationRequest;
import com.secureflow.userservice.dto.OrganizationResponse;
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

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;

    public OrganizationService(
            OrganizationRepository organizationRepository,
            UserRepository userRepository,
            RoleRepository roleRepository
    ) {
        this.organizationRepository = organizationRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
    }

    @Transactional
    public OrganizationResponse create(
            OrganizationRequest request,
            UUID authUserId,
            String email
    ) {

        if (request.creatorName() == null || request.creatorName().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Creator name is required"
            );
        }

        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Email claim missing from access token"
            );
        }

        if (organizationRepository.existsByName(request.name().trim())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Organization already exists"
            );
        }

        Role orgAdminRole = roleRepository
                .findByName(RoleName.ORG_ADMIN)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "ORG_ADMIN role not found"
                ));

        // Profiles are linked to the Auth account by authUserId (the JWT subject), not by their own ID.
        User user = userRepository.findByAuthUserId(authUserId)
                .orElse(null);

        if (user == null) {

            if (userRepository.existsByEmail(email)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Email is already associated with another user profile"
                );
            }

            user = new User();
            user.setId(UUID.randomUUID());
            user.setAuthUserId(authUserId);
            user.setEmail(email);
            user.setName(request.creatorName());
            user.setActive(true);
            user.setRoles(new HashSet<>());
        } else {
            if (!user.getEmail().equalsIgnoreCase(email)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Authenticated identity does not match user profile"
                );
            }

            if (user.getOrganization() != null) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "User already belongs to an organization"
                );
            }

            user.setName(request.creatorName());
        }

        Organization organization = new Organization(
                request.name().trim(),
                request.description()
        );

        organization = organizationRepository.save(organization);

        user.setOrganization(organization);
        user.getRoles().add(orgAdminRole);

        userRepository.save(user);

        return mapToResponse(organization);
    }

    // SUPER_ADMIN sees every organization; everyone else only their own (or none yet).
    @Transactional(readOnly = true)
    public List<OrganizationResponse> findAll(UUID requesterId) {
        User requester = userRepository.findByAuthUserId(requesterId).orElse(null);

        if (requester == null || !requester.isActive()) {
            return List.of();
        }

        if (hasRole(requester, RoleName.SUPER_ADMIN)) {
            return organizationRepository.findAll()
                    .stream()
                    .map(this::mapToResponse)
                    .toList();
        }

        return requester.getOrganization() == null
                ? List.of()
                : List.of(mapToResponse(requester.getOrganization()));
    }

    @Transactional(readOnly = true)
    public OrganizationResponse findById(UUID id, UUID requesterId) {
        Organization organization = getOrganization(id);
        User requester = requireActiveUser(requesterId);

        if (!hasRole(requester, RoleName.SUPER_ADMIN) && !belongsTo(requester, id)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot view this organization"
            );
        }

        return mapToResponse(organization);
    }

    // Rename / describe: the organization's ORG_ADMIN, or a SUPER_ADMIN.
    @Transactional
    public OrganizationResponse update(
            UUID id,
            OrganizationRequest request,
            UUID requesterId
    ) {

        Organization organization = getOrganization(id);
        User requester = requireActiveUser(requesterId);

        boolean allowed = hasRole(requester, RoleName.SUPER_ADMIN)
                || (hasRole(requester, RoleName.ORG_ADMIN) && belongsTo(requester, id));

        if (!allowed) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only this organization's admin can update it"
            );
        }

        String newName = request.name().trim();

        if (!organization.getName().equalsIgnoreCase(newName)
                && organizationRepository.existsByName(newName)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Organization name already exists"
            );
        }

        organization.setName(newName);
        organization.setDescription(request.description());

        return mapToResponse(organizationRepository.save(organization));
    }

    // Deleting a whole tenant is a platform operation: SUPER_ADMIN only.
    @Transactional
    public void delete(UUID id, UUID requesterId) {
        Organization organization = getOrganization(id);
        User requester = requireActiveUser(requesterId);

        if (!hasRole(requester, RoleName.SUPER_ADMIN)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only a super admin can delete an organization"
            );
        }

        organizationRepository.delete(organization);
    }

    private User requireActiveUser(UUID requesterId) {
        User requester = userRepository.findByAuthUserId(requesterId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "User profile not found"
                ));

        if (!requester.isActive()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "User account is inactive"
            );
        }

        return requester;
    }

    private static boolean hasRole(User user, RoleName role) {
        return user.getRoles().stream().anyMatch(r -> r.getName() == role);
    }

    private static boolean belongsTo(User user, UUID organizationId) {
        return user.getOrganization() != null
                && user.getOrganization().getId().equals(organizationId);
    }

    private Organization getOrganization(UUID id) {
        return organizationRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Organization not found"
                ));
    }

    private OrganizationResponse mapToResponse(Organization organization) {
        return new OrganizationResponse(
                organization.getId(),
                organization.getName(),
                organization.getDescription(),
                organization.getCreatedAt(),
                organization.getUpdatedAt()
        );
    }
}