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

        User user = userRepository.findById(authUserId)
                .orElse(null);

        if (user == null) {

            if (userRepository.existsByEmail(email)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Email is already associated with another user profile"
                );
            }

            user = new User();
            user.setId(authUserId);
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

    @Transactional(readOnly = true)
    public List<OrganizationResponse> findAll() {
        return organizationRepository.findAll()
                .stream()
                .map(this::mapToResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public OrganizationResponse findById(UUID id) {
        return mapToResponse(getOrganization(id));
    }

    @Transactional
    public OrganizationResponse update(
            UUID id,
            OrganizationRequest request
    ) {

        Organization organization = getOrganization(id);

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

    @Transactional
    public void delete(UUID id) {
        Organization organization = getOrganization(id);
        organizationRepository.delete(organization);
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