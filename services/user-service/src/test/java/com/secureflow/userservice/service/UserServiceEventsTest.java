package com.secureflow.userservice.service;

import com.secureflow.userservice.client.AuthServiceClient;
import com.secureflow.userservice.config.KafkaTopicConfig;
import com.secureflow.userservice.dto.CreateUserRequest;
import com.secureflow.userservice.dto.UpdateRolesRequest;
import com.secureflow.userservice.entity.Organization;
import com.secureflow.userservice.entity.Role;
import com.secureflow.userservice.entity.RoleName;
import com.secureflow.userservice.entity.User;
import com.secureflow.userservice.event.OutgoingEvent;
import com.secureflow.userservice.event.RoleChangedPayload;
import com.secureflow.userservice.event.UserInvitedPayload;
import com.secureflow.userservice.repository.OrganizationRepository;
import com.secureflow.userservice.repository.RoleRepository;
import com.secureflow.userservice.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// UserInvited / RoleChanged publishing and the role-change permission rules.
class UserServiceEventsTest {

    private final UUID orgId = UUID.randomUUID();
    private final UUID adminId = UUID.randomUUID();
    private final UUID adminAuth = UUID.randomUUID();
    private final UUID memberId = UUID.randomUUID();
    private final UUID memberAuth = UUID.randomUUID();

    private UserRepository userRepository;
    private OrganizationRepository organizationRepository;
    private ApplicationEventPublisher eventPublisher;
    private UserService service;
    private Organization organization;
    private User admin;
    private User member;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        organizationRepository = mock(OrganizationRepository.class);
        RoleRepository roleRepository = mock(RoleRepository.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        service = new UserService(
                userRepository,
                organizationRepository,
                new UserAuthorizationService(userRepository),
                roleRepository,
                mock(AuthServiceClient.class),
                eventPublisher
        );

        organization = new Organization("SecureFlow Labs", "test");
        organization.setId(orgId);

        admin = user(adminId, adminAuth, organization, RoleName.ORG_ADMIN);
        member = user(memberId, memberAuth, organization, RoleName.MEMBER);

        when(userRepository.findByAuthUserId(adminAuth)).thenReturn(Optional.of(admin));
        when(userRepository.findByAuthUserId(memberAuth)).thenReturn(Optional.of(member));
        when(userRepository.findById(memberId)).thenReturn(Optional.of(member));
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(roleRepository.findByName(any(RoleName.class)))
                .thenAnswer(inv -> Optional.of(new Role(inv.getArgument(0), "test")));
        when(organizationRepository.findById(orgId)).thenReturn(Optional.of(organization));
    }

    private static User user(UUID id, UUID authId, Organization org, RoleName... roles) {
        User u = new User();
        u.setId(id);
        u.setAuthUserId(authId);
        u.setName("User " + id.toString().substring(0, 4));
        u.setEmail(id + "@example.test");
        u.setOrganization(org);
        u.setRoles(Arrays.stream(roles).map(r -> new Role(r, "test")).collect(Collectors.toCollection(HashSet::new)));
        u.setActive(true);
        return u;
    }

    private OutgoingEvent publishedEvent() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(captor.capture());
        return assertInstanceOf(OutgoingEvent.class, captor.getValue());
    }

    private static HttpStatus statusOf(Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(ex.getStatusCode().value());
    }

    // ---- UserInvited ----

    @Test
    void createUserPublishesUserInvited() {
        UUID newAuthId = UUID.randomUUID();

        var created = service.createUser(
                new CreateUserRequest("New Member", "new@example.test", newAuthId, orgId), adminAuth);

        OutgoingEvent event = publishedEvent();
        assertEquals(KafkaTopicConfig.USER_EVENTS_TOPIC, event.topic());
        assertEquals(created.id().toString(), event.key());           // key = userId
        assertEquals("UserInvited", event.envelope().eventType());
        assertEquals(orgId, event.envelope().organizationId());
        assertEquals(adminId, event.envelope().actorUserId());         // profile ID, not auth ID

        UserInvitedPayload payload = assertInstanceOf(UserInvitedPayload.class, event.envelope().payload());
        assertEquals(created.id(), payload.userId());
        assertEquals("New Member", payload.name());
        assertEquals("SecureFlow Labs", payload.organizationName());
        assertEquals(Set.of("MEMBER"), payload.roles());
    }

    @Test
    void rejectedCreateUserPublishesNothing() {
        when(userRepository.existsByEmail("dup@example.test")).thenReturn(true);

        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.createUser(
                new CreateUserRequest("Dup", "dup@example.test", UUID.randomUUID(), orgId), adminAuth)));
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    // ---- RoleChanged ----

    @Test
    void orgAdminChangesRolesAndRoleChangedIsPublished() {
        var updated = service.changeRoles(memberId, new UpdateRolesRequest(Set.of(RoleName.MANAGER)), adminAuth);

        assertEquals(Set.of("MANAGER"), updated.roles());

        OutgoingEvent event = publishedEvent();
        assertEquals(KafkaTopicConfig.USER_EVENTS_TOPIC, event.topic());
        assertEquals(memberId.toString(), event.key());
        assertEquals("RoleChanged", event.envelope().eventType());
        assertEquals(adminId, event.envelope().actorUserId());

        RoleChangedPayload payload = assertInstanceOf(RoleChangedPayload.class, event.envelope().payload());
        assertEquals(memberId, payload.userId());
        assertEquals(Set.of("MEMBER"), payload.previousRoles());
        assertEquals(Set.of("MANAGER"), payload.newRoles());
    }

    @Test
    void sameRolesAgainPublishNothing() {
        service.changeRoles(memberId, new UpdateRolesRequest(Set.of(RoleName.MEMBER)), adminAuth);

        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void cannotChangeOwnRoles() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.changeRoles(adminId, new UpdateRolesRequest(Set.of(RoleName.MEMBER)), adminAuth)));
    }

    @Test
    void memberCannotChangeRoles() {
        User other = user(UUID.randomUUID(), UUID.randomUUID(), organization, RoleName.MEMBER);
        when(userRepository.findById(other.getId())).thenReturn(Optional.of(other));

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.changeRoles(other.getId(), new UpdateRolesRequest(Set.of(RoleName.MANAGER)), memberAuth)));
    }

    @Test
    void orgAdminCannotGrantSuperAdmin() {
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.changeRoles(memberId, new UpdateRolesRequest(Set.of(RoleName.SUPER_ADMIN)), adminAuth)));
        assertEquals(Set.of("MEMBER"), member.getRoles().stream()
                .map(r -> r.getName().name()).collect(Collectors.toSet()));
    }

    @Test
    void orgAdminCannotChangeRolesInAnotherOrganization() {
        Organization otherOrg = new Organization("Other", "test");
        otherOrg.setId(UUID.randomUUID());
        User outsider = user(UUID.randomUUID(), UUID.randomUUID(), otherOrg, RoleName.MEMBER);
        when(userRepository.findById(outsider.getId())).thenReturn(Optional.of(outsider));

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() ->
                service.changeRoles(outsider.getId(), new UpdateRolesRequest(Set.of(RoleName.MANAGER)), adminAuth)));
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void unknownUserIsNotFound() {
        assertEquals(HttpStatus.NOT_FOUND, statusOf(() ->
                service.changeRoles(UUID.randomUUID(), new UpdateRolesRequest(Set.of(RoleName.MANAGER)), adminAuth)));
    }
}
