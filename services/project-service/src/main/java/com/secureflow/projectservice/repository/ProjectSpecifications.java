package com.secureflow.projectservice.repository;

import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectStatus;

import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Optional filters for the project list. Null filters are skipped.
public final class ProjectSpecifications {

    private ProjectSpecifications() {
    }

    // visibleToUserId: when set, only projects that user owns or is a member of.
    // Pass null for organization admins, who see every project in the organization.
    public static Specification<Project> search(
            UUID organizationId,
            UUID visibleToUserId,
            ProjectStatus status,
            String likePattern
    ) {
        List<Specification<Project>> parts = new ArrayList<>();

        parts.add((root, query, cb) ->
                cb.equal(root.get("organizationId"), organizationId));

        if (visibleToUserId != null) {
            parts.add((root, query, cb) -> {
                Subquery<UUID> membership = query.subquery(UUID.class);
                Root<ProjectMember> member = membership.from(ProjectMember.class);
                membership.select(member.get("projectId")).where(
                        cb.equal(member.get("projectId"), root.get("id")),
                        cb.equal(member.get("userId"), visibleToUserId)
                );
                return cb.or(
                        cb.equal(root.get("ownerId"), visibleToUserId),
                        cb.exists(membership)
                );
            });
        }

        if (status != null) {
            parts.add((root, query, cb) ->
                    cb.equal(root.get("status"), status));
        }

        if (likePattern != null) {
            parts.add((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), likePattern, '\\'),
                    cb.like(cb.lower(root.get("description")), likePattern, '\\')
            ));
        }

        return Specification.allOf(parts);
    }
}
