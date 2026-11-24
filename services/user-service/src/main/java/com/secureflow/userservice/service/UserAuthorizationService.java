package com.secureflow.userservice.service;

import com.secureflow.userservice.entity.RoleName;
import com.secureflow.userservice.entity.User;
import com.secureflow.userservice.repository.UserRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class UserAuthorizationService {

    private final UserRepository userRepository;

    public UserAuthorizationService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public User requireActiveUser(UUID requesterId) {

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

    @Transactional(readOnly = true)
    public void requireCanViewUser(UUID requesterId, User target) {

        User requester = requireActiveUser(requesterId);

        if (requester.getId().equals(target.getId())
                || requester.getAuthUserId().equals(target.getAuthUserId())) {
            return;
        }

        Set<RoleName> roles = getRoleNames(requester);

        if (roles.contains(RoleName.SUPER_ADMIN)) {
            return;
        }

        boolean sameOrganization =
                requester.getOrganization() != null
                        && target.getOrganization() != null
                        && requester.getOrganization().getId()
                        .equals(target.getOrganization().getId());

        boolean canViewOrganizationUsers =
                roles.contains(RoleName.ORG_ADMIN)
                        || roles.contains(RoleName.MANAGER)
                        || roles.contains(RoleName.VIEWER);

        if (!sameOrganization || !canViewOrganizationUsers) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You are not allowed to view this user"
            );
        }
    }

    @Transactional(readOnly = true)
    public void requireCanViewOrganizationUsers(
            UUID requesterId,
            UUID organizationId
    ) {

        User requester = requireActiveUser(requesterId);

        Set<RoleName> roles = getRoleNames(requester);

        if (roles.contains(RoleName.SUPER_ADMIN)) {
            return;
        }

        boolean sameOrganization =
                requester.getOrganization() != null
                        && requester.getOrganization().getId()
                        .equals(organizationId);

        boolean canViewUsers =
                roles.contains(RoleName.ORG_ADMIN)
                        || roles.contains(RoleName.MANAGER)
                        || roles.contains(RoleName.VIEWER);

        if (!sameOrganization || !canViewUsers) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot view users in this organization"
            );
        }
    }

    private Set<RoleName> getRoleNames(User user) {
        return user.getRoles()
                .stream()
                .map(role -> role.getName())
                .collect(Collectors.toSet());
    }

    @Transactional(readOnly = true)
    public void requireCanCreateUsers(
            UUID requesterId,
            UUID organizationId
    ) {
        User requester = requireActiveUser(requesterId);

        Set<RoleName> roles = getRoleNames(requester);

        boolean isOrgAdmin = roles.contains(RoleName.ORG_ADMIN);

        boolean sameOrganization =
                requester.getOrganization() != null
                        && requester.getOrganization().getId().equals(organizationId);

        if (!isOrgAdmin || !sameOrganization) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only organization admins can create users in their organization"
            );
        }
    }

}