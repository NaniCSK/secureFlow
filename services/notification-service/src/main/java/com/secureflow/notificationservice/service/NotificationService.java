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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final AuditEventRepository auditEventRepository;
    private final JsonMapper jsonMapper;

    public NotificationService(NotificationRepository notificationRepository,
                               ProcessedEventRepository processedEventRepository,
                               AuditEventRepository auditEventRepository,
                               JsonMapper jsonMapper) {
        this.notificationRepository = notificationRepository;
        this.processedEventRepository = processedEventRepository;
        this.auditEventRepository = auditEventRepository;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Handles one event exactly once, in ONE database transaction:
     * duplicate check, audit row, notifications and the processed marker are all saved, or none are.
     */
    @Transactional
    public void handle(IncomingEvent event, String sourceTopic) {

        // 1. Seen this event before? Then it is a redelivery: do nothing.
        if (processedEventRepository.existsById(event.eventId())) {
            log.info("Duplicate event {} ({}) skipped", event.eventId(), event.eventType());
            return;
        }

        // 2. Audit log: every event, whatever its type.
        auditEventRepository.save(new AuditEvent(event, sourceTopic));

        // 3. Notifications, depending on the type.
        switch (event.eventType()) {
            case "TaskAssigned" -> onTaskAssigned(event, payload(event, TaskAssignedPayload.class));
            case "UserInvited" -> onUserInvited(event, payload(event, UserInvitedPayload.class));
            case "RoleChanged" -> onRoleChanged(event, payload(event, RoleChangedPayload.class));
            case "ProjectCreated" -> {
                // Audit only: the owner created the project themselves, nobody else to tell.
            }
            // Newer producers may send types we don't know yet: audit them, don't crash.
            default -> log.warn("Unknown event type {} ({}): audited only", event.eventType(), event.eventId());
        }

        // 4. Remember that this event is done (same transaction as steps 2 and 3).
        processedEventRepository.save(new ProcessedEvent(event.eventId(), event.eventType()));

        log.info("Event {} ({}) processed", event.eventId(), event.eventType());
    }

    private void onTaskAssigned(IncomingEvent event, TaskAssignedPayload p) {
        notify(p.assigneeUserId(), event, "TASK_ASSIGNED",
                "You were assigned \"" + p.taskTitle() + "\" in project \"" + p.projectName() + "\"");

        if (p.previousAssigneeUserId() != null) {
            notify(p.previousAssigneeUserId(), event, "TASK_REASSIGNED_AWAY",
                    "\"" + p.taskTitle() + "\" was reassigned to someone else");
        }
    }

    private void onUserInvited(IncomingEvent event, UserInvitedPayload p) {
        notify(p.userId(), event, "USER_INVITED",
                "Welcome to " + p.organizationName() + "! Your roles: " + sorted(p.roles()));
    }

    private void onRoleChanged(IncomingEvent event, RoleChangedPayload p) {
        notify(p.userId(), event, "ROLE_CHANGED",
                "Your roles changed from " + sorted(p.previousRoles()) + " to " + sorted(p.newRoles()));
    }

    private void notify(UUID recipient, IncomingEvent event, String type, String message) {
        notificationRepository.save(new Notification(recipient, event.organizationId(), type, message, event.eventId()));
    }

    // Turns the raw payload into the type's record. A known type without a usable payload is a
    // broken message: InvalidEventException sends it straight to the DLT (see KafkaErrorConfig).
    private <T> T payload(IncomingEvent event, Class<T> type) {
        if (event.payload() == null || event.payload().isNull()) {
            throw new InvalidEventException(event.eventType() + " event " + event.eventId() + " has no payload");
        }
        return jsonMapper.treeToValue(event.payload(), type);
    }

    private static Set<String> sorted(Set<String> roles) {
        return roles == null ? Set.of() : new TreeSet<>(roles);
    }
}
