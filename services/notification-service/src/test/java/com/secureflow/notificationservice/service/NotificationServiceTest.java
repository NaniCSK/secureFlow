package com.secureflow.notificationservice.service;

import com.secureflow.notificationservice.entity.AuditEvent;
import com.secureflow.notificationservice.entity.Notification;
import com.secureflow.notificationservice.entity.ProcessedEvent;
import com.secureflow.notificationservice.event.IncomingEvent;
import com.secureflow.notificationservice.event.InvalidEventException;
import com.secureflow.notificationservice.event.RoleChangedPayload;
import com.secureflow.notificationservice.event.TaskAssignedPayload;
import com.secureflow.notificationservice.event.UserInvitedPayload;
import com.secureflow.notificationservice.repository.AuditEventRepository;
import com.secureflow.notificationservice.repository.NotificationRepository;
import com.secureflow.notificationservice.repository.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class NotificationServiceTest {

    private static final String PROJECT_TOPIC = "secureflow.project-events";
    private static final String USER_TOPIC = "secureflow.user-events";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private final UUID eventId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final UUID assignee = UUID.randomUUID();
    private final UUID previous = UUID.randomUUID();

    private NotificationRepository notificationRepository;
    private ProcessedEventRepository processedEventRepository;
    private AuditEventRepository auditEventRepository;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        notificationRepository = mock(NotificationRepository.class);
        processedEventRepository = mock(ProcessedEventRepository.class);
        auditEventRepository = mock(AuditEventRepository.class);
        service = new NotificationService(
                notificationRepository, processedEventRepository, auditEventRepository, jsonMapper);
    }

    // Builds an event the way it arrives from Kafka: the payload as a JSON tree.
    private IncomingEvent event(String type, Object payload) {
        return new IncomingEvent(eventId, type, 1, Instant.now(), orgId, UUID.randomUUID(), null,
                payload == null ? null : jsonMapper.valueToTree(payload));
    }

    private IncomingEvent taskAssigned(UUID previousAssignee) {
        return event("TaskAssigned", new TaskAssignedPayload(
                UUID.randomUUID(), "Write docs", UUID.randomUUID(), "Demo", assignee, previousAssignee));
    }

    // ---- idempotency ----

    @Test
    void newEventIsAuditedNotifiedAndMarkedProcessed() {
        service.handle(taskAssigned(previous), PROJECT_TOPIC);

        verify(auditEventRepository).save(argThat((AuditEvent a) ->
                a.getEventId().equals(eventId) && a.getSourceTopic().equals(PROJECT_TOPIC)
                        && a.getPayload().contains("Write docs")));
        verify(notificationRepository, times(2)).save(any(Notification.class));   // assignee + previous
        verify(processedEventRepository).save(argThat((ProcessedEvent p) -> p.getEventId().equals(eventId)));
    }

    @Test
    void duplicateEventDoesNothing() {
        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        service.handle(taskAssigned(previous), PROJECT_TOPIC);

        verifyNoInteractions(notificationRepository, auditEventRepository);
        verify(processedEventRepository, never()).save(any());
    }

    // ---- TaskAssigned ----

    @Test
    void firstAssignmentNotifiesOnlyTheAssignee() {
        service.handle(taskAssigned(null), PROJECT_TOPIC);

        verify(notificationRepository, times(1)).save(any(Notification.class));   // only one notification
        verify(notificationRepository).save(argThat((Notification n) ->
                n.getRecipientUserId().equals(assignee) && n.getType().equals("TASK_ASSIGNED")));
    }

    // ---- user events ----

    @Test
    void userInvitedWelcomesTheNewUser() {
        UUID newUser = UUID.randomUUID();

        service.handle(event("UserInvited",
                new UserInvitedPayload(newUser, "Test Member", "SecureFlow Labs", Set.of("MEMBER"))), USER_TOPIC);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals(newUser, captor.getValue().getRecipientUserId());
        assertEquals("USER_INVITED", captor.getValue().getType());
        assertEquals("Welcome to SecureFlow Labs! Your roles: [MEMBER]", captor.getValue().getMessage());
    }

    @Test
    void roleChangedTellsTheUserOldAndNewRoles() {
        UUID user = UUID.randomUUID();

        service.handle(event("RoleChanged",
                new RoleChangedPayload(user, Set.of("MEMBER"), Set.of("MANAGER", "VIEWER"))), USER_TOPIC);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals(user, captor.getValue().getRecipientUserId());
        assertEquals("ROLE_CHANGED", captor.getValue().getType());
        assertEquals("Your roles changed from [MEMBER] to [MANAGER, VIEWER]", captor.getValue().getMessage());
    }

    // ---- audit-only and broken events ----

    @Test
    void projectCreatedIsAuditedWithoutNotification() {
        service.handle(event("ProjectCreated", java.util.Map.of("projectName", "Demo")), PROJECT_TOPIC);

        verify(auditEventRepository).save(any(AuditEvent.class));
        verifyNoInteractions(notificationRepository);
        verify(processedEventRepository).save(any(ProcessedEvent.class));
    }

    @Test
    void unknownEventTypeIsAuditedNotRejected() {
        service.handle(event("TaskCompleted", java.util.Map.of("taskId", "x")), PROJECT_TOPIC);

        verify(auditEventRepository).save(argThat((AuditEvent a) -> a.getEventType().equals("TaskCompleted")));
        verifyNoInteractions(notificationRepository);
    }

    @Test
    void knownTypeWithoutPayloadIsInvalid() {
        assertThrows(InvalidEventException.class, () -> service.handle(event("TaskAssigned", null), PROJECT_TOPIC));

        // In the real service the transaction rolls back, so the audit row disappears too.
        verify(processedEventRepository, never()).save(any());
        verifyNoInteractions(notificationRepository);
    }
}
