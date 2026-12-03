package com.secureflow.projectservice.repository;

import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectMemberRole;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectMemberRepository
        extends JpaRepository<ProjectMember, UUID> {

    Optional<ProjectMember> findByProjectIdAndUserId(
            UUID projectId,
            UUID userId
    );

    boolean existsByProjectIdAndUserId(
            UUID projectId,
            UUID userId
    );

    boolean existsByProjectIdAndUserIdAndRole(
            UUID projectId,
            UUID userId,
            ProjectMemberRole role
    );

    List<ProjectMember> findAllByProjectIdOrderByJoinedAtAsc(UUID projectId);

    void deleteAllByProjectId(UUID projectId);
}