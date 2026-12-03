package com.secureflow.projectservice.repository;

import com.secureflow.projectservice.entity.Task;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository
        extends JpaRepository<Task, UUID>, JpaSpecificationExecutor<Task> {

    void deleteAllByProjectId(UUID projectId);


    List<Task> findAllByProjectId(UUID projectId);

    Optional<Task> findByIdAndProjectId(
            UUID id,
            UUID projectId
    );

    boolean existsByIdAndProjectId(
            UUID id,
            UUID projectId
    );

    long countByProjectId(UUID projectId);
}