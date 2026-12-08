package com.secureflow.notificationservice.service;

import com.secureflow.notificationservice.client.UserServiceClient;
import com.secureflow.notificationservice.dto.AuditEventResponse;
import com.secureflow.notificationservice.dto.InternalUserResponse;
import com.secureflow.notificationservice.dto.NotificationResponse;
import com.secureflow.notificationservice.dto.PageResponse;
import com.secureflow.notificationservice.repository.AuditEventRepository;
import com.secureflow.notificationservice.repository.NotificationRepository;
import com.secureflow.notificationservice.entity.AuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

// Read side: what the Angular app shows. Writes happen only through Kafka events.
@Service
public class NotificationQueryService {

    private final NotificationRepository notificationRepository;
    private final AuditEventRepository auditEventRepository;
    private final UserServiceClient userServiceClient;

    public NotificationQueryService(NotificationRepository notificationRepository,
                                    AuditEventRepository auditEventRepository,
                                    UserServiceClient userServiceClient) {
        this.notificationRepository = notificationRepository;
        this.auditEventRepository = auditEventRepository;
        this.userServiceClient = userServiceClient;
    }

    // The caller's own notifications, newest first.
    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> myNotifications(UUID authUserId, int page, int size) {
        InternalUserResponse user = requireActive(authUserId);

        return PageResponse.from(notificationRepository
                .findByRecipientUserId(user.userId(), pageable(page, size, "createdAt"))
                .map(NotificationResponse::from));
    }

    // Audit log: ORG_ADMIN sees their organization's events, SUPER_ADMIN sees all.
    @Transactional(readOnly = true)
    public PageResponse<AuditEventResponse> auditEvents(UUID authUserId, String eventType, int page, int size) {
        InternalUserResponse user = requireActive(authUserId);

        UUID organizationFilter;
        if (user.roles().contains("SUPER_ADMIN")) {
            organizationFilter = null;
        } else if (user.roles().contains("ORG_ADMIN") && user.organizationId() != null) {
            organizationFilter = user.organizationId();
        } else {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only administrators can view the audit log");
        }

        String typeFilter = (eventType == null || eventType.isBlank()) ? null : eventType.trim();

        Pageable pageable = pageable(page, size, "receivedAt");
        Page<AuditEvent> result;
        if (organizationFilter == null) {
            result = typeFilter == null
                    ? auditEventRepository.findAll(pageable)
                    : auditEventRepository.findByEventType(typeFilter, pageable);
        } else {
            result = typeFilter == null
                    ? auditEventRepository.findByOrganizationId(organizationFilter, pageable)
                    : auditEventRepository.findByOrganizationIdAndEventType(organizationFilter, typeFilter, pageable);
        }

        return PageResponse.from(result.map(AuditEventResponse::from));
    }

    private InternalUserResponse requireActive(UUID authUserId) {
        InternalUserResponse user = userServiceClient.getUser(authUserId);
        if (!user.active()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "User account is inactive");
        }
        return user;
    }

    private static Pageable pageable(int page, int size, String sortField) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page must be >= 0 and size between 1 and 100");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, sortField));
    }
}
