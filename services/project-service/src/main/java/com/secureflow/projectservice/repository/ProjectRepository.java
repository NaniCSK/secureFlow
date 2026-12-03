
package com.secureflow.projectservice.repository;

import com.secureflow.projectservice.entity.Project;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository
        extends JpaRepository<Project, UUID>, JpaSpecificationExecutor<Project> {

    // Find all projects belonging to an organization
    List<Project> findAllByOrganizationId(UUID organizationId);

    // Find a project only if it belongs to the specified organization
    Optional<Project> findByIdAndOrganizationId(
            UUID projectId,
            UUID organizationId
    );

    // Check whether a project belongs to an organization
    boolean existsByIdAndOrganizationId(
            UUID projectId,
            UUID organizationId
    );
}
