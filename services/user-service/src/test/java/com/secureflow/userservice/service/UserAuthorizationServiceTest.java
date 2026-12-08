package com.secureflow.userservice.service;

import com.secureflow.userservice.entity.Organization;
import com.secureflow.userservice.entity.Role;
import com.secureflow.userservice.entity.RoleName;
import com.secureflow.userservice.entity.User;
import com.secureflow.userservice.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Organization-level RBAC and tenant isolation in User Service (UserAuthorizationService).
class UserAuthorizationServiceTest {

    private UserRepository userRepository;
    private UserAuthorizationService authz;

    private Organization acme;
    private Organization globex;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        authz = new UserAuthorizationService(userRepository);
        acme = org("Acme");
        globex = org("Globex");
    }

    private static Organization org(String name) {
        Organization o = new Organization(name, "test");
        o.setId(UUID.randomUUID());
        return o;
    }

    /** A profile that findByAuthUserId resolves. */
    private User user(Organization org, boolean active, RoleName... roles) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setAuthUserId(UUID.randomUUID());
        u.setEmail(u.getId() + "@example.test");
        u.setOrganization(org);
        u.setActive(active);
        u.setRoles(Arrays.stream(roles).map(r -> new Role(r, "test")).collect(Collectors.toCollection(HashSet::new)));
        when(userRepository.findByAuthUserId(u.getAuthUserId())).thenReturn(Optional.of(u));
        return u;
    }

    private User user(Organization org, RoleName... roles) {
        return user(org, true, roles);
    }

    private static boolean allowed(Runnable check) {
        try {
            check.run();
            return true;
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.FORBIDDEN.value(), e.getStatusCode().value());
            return false;
        }
    }

    // ---- listing an organization's users ----

    @ParameterizedTest(name = "{0} lists own org users: {1}")
    @CsvSource({
            "SUPER_ADMIN, true",
            "ORG_ADMIN,   true",
            "MANAGER,     true",
            "VIEWER,      true",
            "MEMBER,      false",
    })
    void listingOwnOrganizationUsers(RoleName role, boolean expected) {
        User caller = user(acme, role);

        assertEquals(expected, allowed(() -> authz.requireCanViewOrganizationUsers(caller.getAuthUserId(), acme.getId())));
    }

    @ParameterizedTest(name = "{0} lists ANOTHER org's users: {1}")
    @CsvSource({
            "SUPER_ADMIN, true",
            "ORG_ADMIN,   false",
            "MANAGER,     false",
            "VIEWER,      false",
            "MEMBER,      false",
    })
    void listingAnotherOrganizationsUsers(RoleName role, boolean expected) {
        User caller = user(acme, role);

        assertEquals(expected, allowed(() -> authz.requireCanViewOrganizationUsers(caller.getAuthUserId(), globex.getId())));
    }

    // ---- viewing one profile ----

    @Test
    void everyoneCanViewThemselves() {
        User member = user(acme, RoleName.MEMBER);

        assertTrue(allowed(() -> authz.requireCanViewUser(member.getAuthUserId(), member)));
    }

    @Test
    void memberCannotViewColleagues() {
        User member = user(acme, RoleName.MEMBER);
        User colleague = user(acme, RoleName.MEMBER);

        assertFalse(allowed(() -> authz.requireCanViewUser(member.getAuthUserId(), colleague)));
    }

    @Test
    void orgAdminCannotViewSomeoneInAnotherOrganization() {
        User admin = user(acme, RoleName.ORG_ADMIN);
        User outsider = user(globex, RoleName.MEMBER);

        assertFalse(allowed(() -> authz.requireCanViewUser(admin.getAuthUserId(), outsider)));
    }

    @Test
    void userWithoutOrganizationCannotViewOthers() {
        User loner = user(null, RoleName.VIEWER);
        User someone = user(acme, RoleName.MEMBER);

        assertFalse(allowed(() -> authz.requireCanViewUser(loner.getAuthUserId(), someone)));
    }

    // ---- adding users ----

    @Test
    void onlyOrgAdminAddsUsersAndOnlyToOwnOrganization() {
        User admin = user(acme, RoleName.ORG_ADMIN);
        User manager = user(acme, RoleName.MANAGER);

        assertTrue(allowed(() -> authz.requireCanCreateUsers(admin.getAuthUserId(), acme.getId())));
        assertFalse(allowed(() -> authz.requireCanCreateUsers(admin.getAuthUserId(), globex.getId())));
        assertFalse(allowed(() -> authz.requireCanCreateUsers(manager.getAuthUserId(), acme.getId())));
    }

    // ---- changing roles ----

    @Test
    void orgAdminChangesRolesOnlyInsideOwnOrganization() {
        User admin = user(acme, RoleName.ORG_ADMIN);
        User colleague = user(acme, RoleName.MEMBER);
        User outsider = user(globex, RoleName.MEMBER);

        assertTrue(allowed(() -> authz.requireCanChangeRoles(admin.getAuthUserId(), colleague, Set.of(RoleName.MANAGER))));
        assertFalse(allowed(() -> authz.requireCanChangeRoles(admin.getAuthUserId(), outsider, Set.of(RoleName.MANAGER))));
    }

    @Test
    void privilegeEscalationIsBlocked() {
        User admin = user(acme, RoleName.ORG_ADMIN);
        User colleague = user(acme, RoleName.MEMBER);

        // nobody promotes themselves, and only a super admin can grant SUPER_ADMIN
        assertFalse(allowed(() -> authz.requireCanChangeRoles(admin.getAuthUserId(), admin, Set.of(RoleName.SUPER_ADMIN))));
        assertFalse(allowed(() -> authz.requireCanChangeRoles(admin.getAuthUserId(), colleague, Set.of(RoleName.SUPER_ADMIN))));
    }

    @Test
    void superAdminChangesRolesAnywhere() {
        User superAdmin = user(null, RoleName.SUPER_ADMIN);
        User outsider = user(globex, RoleName.MEMBER);

        assertTrue(allowed(() -> authz.requireCanChangeRoles(superAdmin.getAuthUserId(), outsider, Set.of(RoleName.SUPER_ADMIN))));
    }

    // ---- account state ----

    @Test
    void inactiveOrUnknownCallersAreRejectedEverywhere() {
        User inactiveAdmin = user(acme, false, RoleName.ORG_ADMIN);
        UUID unknown = UUID.randomUUID();
        when(userRepository.findByAuthUserId(unknown)).thenReturn(Optional.empty());

        assertFalse(allowed(() -> authz.requireCanViewOrganizationUsers(inactiveAdmin.getAuthUserId(), acme.getId())));
        assertFalse(allowed(() -> authz.requireCanCreateUsers(inactiveAdmin.getAuthUserId(), acme.getId())));
        assertFalse(allowed(() -> authz.requireCanViewOrganizationUsers(unknown, acme.getId())));
    }
}
