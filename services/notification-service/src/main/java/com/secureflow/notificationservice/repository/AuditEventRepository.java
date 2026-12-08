package com.secureflow.notificationservice.repository;

import com.secureflow.notificationservice.entity.AuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {

    Page<AuditEvent> findByOrganizationId(UUID organizationId, Pageable pageable);

    Page<AuditEvent> findByOrganizationIdAndEventType(UUID organizationId, String eventType, Pageable pageable);

    Page<AuditEvent> findByEventType(String eventType, Pageable pageable);
}
