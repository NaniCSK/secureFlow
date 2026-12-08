package com.secureflow.userservice.service;

import com.secureflow.userservice.dto.OrganizationRequest;
import com.secureflow.userservice.entity.Organization;
import com.secureflow.userservice.entity.Role;
import com.secureflow.userservice.entity.RoleName;
import com.secureflow.userservice.entity.User;
import com.secureflow.userservice.repository.OrganizationRepository;
import com.secureflow.userservice.repository.RoleRepository;
import com.secureflow.userservice.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// Who may see, change and delete organizations, and how a creator's profile is linked.
class OrganizationServiceTest {

    private UserRepository userRepository;
    private OrganizationRepository organizationRepository;
    private OrganizationService service;

    private Organization labs;
    private Organization other;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        organizationRepository = mock(OrganizationRepository.class);
        RoleRepository roleRepository = mock(RoleRepository.class);
        service = new OrganizationService(organizationRepository, userRepository, roleRepository);

        labs = org("SecureFlow Labs");
        other = org("Other Co");
        when(organizationRepository.findById(labs.getId())).thenReturn(Optional.of(labs));
        when(organizationRepository.findById(other.getId())).thenReturn(Optional.of(other));
        when(organizationRepository.findAll()).thenReturn(List.of(labs, other));
        when(organizationRepository.save(any(Organization.class))).thenAnswer(inv -> {
            Organization o = inv.getArgument(0);
            if (o.getId() == null) {
                o.setId(UUID.randomUUID());
            }
            return o;
        });
        when(roleRepository.findByName(RoleName.ORG_ADMIN))
                .thenReturn(Optional.of(new Role(RoleName.ORG_ADMIN, "test")));
    }

    private static Organization org(String name) {
        Organization o = new Organization(name, "test");
        o.setId(UUID.randomUUID());
        return o;
    }

    // Registers a user profile that findByAuthUserId will return; returns its auth ID.
    private UUID requester(Organization org, RoleName... roles) {
        UUID authId = UUID.randomUUID();
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setAuthUserId(authId);
        u.setEmail(authId + "@example.test");
        u.setOrganization(org);
        Set<Role> roleSet = new HashSet<>();
        for (RoleName r : roles) {
            roleSet.add(new Role(r, "test"));
        }
        u.setRoles(roleSet);
        u.setActive(true);
        when(userRepository.findByAuthUserId(authId)).thenReturn(Optional.of(u));
        return authId;
    }

    private static HttpStatus statusOf(Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(ex.getStatusCode().value());
    }

    private static OrganizationRequest rename(String name) {
        return new OrganizationRequest(name, "updated", null);
    }

    // ---- listing ----

    @Test
    void memberSeesOnlyOwnOrganization() {
        UUID member = requester(labs, RoleName.MEMBER);

        assertEquals(List.of(labs.getId()), service.findAll(member).stream().map(o -> o.id()).toList());
    }

    @Test
    void superAdminSeesAllOrganizations() {
        UUID superAdmin = requester(null, RoleName.SUPER_ADMIN);

        assertEquals(2, service.findAll(superAdmin).size());
    }

    @Test
    void userWithoutProfileSeesNothing() {
        assertTrue(service.findAll(UUID.randomUUID()).isEmpty());
    }

    @Test
    void cannotViewAnotherOrganization() {
        UUID member = requester(labs, RoleName.ORG_ADMIN);

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.findById(other.getId(), member)));
    }

    // ---- update / delete ----

    @Test
    void orgAdminUpdatesOwnOrganization() {
        UUID admin = requester(labs, RoleName.ORG_ADMIN);

        assertEquals("Labs Renamed", service.update(labs.getId(), rename("Labs Renamed"), admin).name());
    }

    @Test
    void orgAdminCannotUpdateAnotherOrganization() {
        UUID admin = requester(labs, RoleName.ORG_ADMIN);

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.update(other.getId(), rename("Hijacked"), admin)));
        assertEquals("Other Co", other.getName());
    }

    @Test
    void memberCannotUpdateOwnOrganization() {
        UUID member = requester(labs, RoleName.MEMBER);

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.update(labs.getId(), rename("x"), member)));
    }

    @Test
    void onlySuperAdminDeletes() {
        UUID admin = requester(labs, RoleName.ORG_ADMIN);
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.delete(labs.getId(), admin)));
        verify(organizationRepository, never()).delete(any(Organization.class));

        UUID superAdmin = requester(null, RoleName.SUPER_ADMIN);
        service.delete(labs.getId(), superAdmin);
        verify(organizationRepository).delete(labs);
    }

    // ---- create ----

    @Test
    void creatorWithoutProfileGetsLinkedProfileAsOrgAdmin() {
        UUID authId = UUID.randomUUID();

        service.create(new OrganizationRequest("New Org", "d", "Founder"), authId, "founder@example.test");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        User profile = saved.getValue();
        assertEquals(authId, profile.getAuthUserId());              // linked to the Auth account
        assertNotNull(profile.getId());
        assertEquals("New Org", profile.getOrganization().getName());
        assertTrue(profile.getRoles().stream().anyMatch(r -> r.getName() == RoleName.ORG_ADMIN));
    }

    @Test
    void userAlreadyInAnOrganizationCannotCreateAnother() {
        UUID member = requester(labs, RoleName.MEMBER);
        String email = userRepository.findByAuthUserId(member).orElseThrow().getEmail();

        assertEquals(HttpStatus.CONFLICT, statusOf(() ->
                service.create(new OrganizationRequest("Second", "d", "Me"), member, email)));
    }
}
