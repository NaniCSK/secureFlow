package com.secureflow.notificationservice.controller;

import com.secureflow.notificationservice.dto.AuditEventResponse;
import com.secureflow.notificationservice.dto.NotificationResponse;
import com.secureflow.notificationservice.dto.PageResponse;
import com.secureflow.notificationservice.service.NotificationQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationQueryService queryService;

    public NotificationController(NotificationQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public PageResponse<NotificationResponse> myNotifications(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return queryService.myNotifications(UUID.fromString(jwt.getSubject()), page, size);
    }

    @GetMapping("/audit")
    public PageResponse<AuditEventResponse> auditEvents(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String eventType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return queryService.auditEvents(UUID.fromString(jwt.getSubject()), eventType, page, size);
    }
}
