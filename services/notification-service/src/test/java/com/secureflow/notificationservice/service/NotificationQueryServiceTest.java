package com.secureflow.notificationservice.service;

import com.secureflow.notificationservice.client.UserServiceClient;
import com.secureflow.notificationservice.dto.InternalUserResponse;
import com.secureflow.notificationservice.repository.AuditEventRepository;
import com.secureflow.notificationservice.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// Who can read which notifications and audit events.
class NotificationQueryServiceTest {

    private final UUID authId = UUID.randomUUID();
    private final UUID profileId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();

    private NotificationRepository notificationRepository;
    private AuditEventRepository auditEventRepository;
    private UserServiceClient userServiceClient;
    private NotificationQueryService service;

    @BeforeEach
    void setUp() {
        notificationRepository = mock(NotificationRepository.class);
        auditEventRepository = mock(AuditEventRepository.class);
        userServiceClient = mock(UserServiceClient.class);
        service = new NotificationQueryService(notificationRepository, auditEventRepository, userServiceClient);

        when(notificationRepository.findByRecipientUserId(any(), any())).thenReturn(Page.empty());
        when(auditEventRepository.findAll(any(Pageable.class))).thenReturn(Page.empty());
        when(auditEventRepository.findByOrganizationId(any(), any())).thenReturn(Page.empty());
        when(auditEventRepository.findByOrganizationIdAndEventType(any(), any(), any())).thenReturn(Page.empty());
    }

    private void caller(boolean active, String... roles) {
        when(userServiceClient.getUser(authId)).thenReturn(
                new InternalUserResponse(profileId, authId, orgId, "u@example.test", active, Set.of(roles)));
    }

    private HttpStatus statusOf(Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(ex.getStatusCode().value());
    }

    @Test
    void notificationsAreLoadedByProfileIdNotAuthId() {
        caller(true, "MEMBER");

        service.myNotifications(authId, 0, 20);

        verify(notificationRepository).findByRecipientUserId(eq(profileId), any());
    }

    @Test
    void inactiveUserCannotReadNotifications() {
        caller(false, "MEMBER");

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.myNotifications(authId, 0, 20)));
    }

    @Test
    void memberCannotReadAuditLog() {
        caller(true, "MEMBER", "MANAGER");

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> service.auditEvents(authId, null, 0, 20)));
        verifyNoInteractions(auditEventRepository);
    }

    @Test
    void orgAdminSeesOnlyOwnOrganization() {
        caller(true, "ORG_ADMIN");

        service.auditEvents(authId, null, 0, 20);
        service.auditEvents(authId, "TaskAssigned", 0, 20);

        verify(auditEventRepository).findByOrganizationId(eq(orgId), any());
        verify(auditEventRepository).findByOrganizationIdAndEventType(eq(orgId), eq("TaskAssigned"), any());
        verify(auditEventRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    void superAdminSeesAllOrganizations() {
        caller(true, "SUPER_ADMIN");

        service.auditEvents(authId, " ", 0, 20);   // blank filter = all types

        verify(auditEventRepository).findAll(any(Pageable.class));
    }

    @Test
    void invalidPagingIsRejected() {
        caller(true, "MEMBER");

        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() -> service.myNotifications(authId, -1, 20)));
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() -> service.myNotifications(authId, 0, 500)));
    }
}
