package com.secureflow.projectservice.repository;

import com.secureflow.projectservice.entity.Task;
import com.secureflow.projectservice.entity.TaskPriority;
import com.secureflow.projectservice.entity.TaskStatus;

import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Optional filters for the task list. Null filters are skipped.
public final class TaskSpecifications {

    private TaskSpecifications() {
    }

    public static Specification<Task> search(
            UUID projectId,
            TaskStatus status,
            TaskPriority priority,
            UUID assignedTo,
            String likePattern
    ) {
        List<Specification<Task>> parts = new ArrayList<>();

        parts.add((root, query, cb) ->
                cb.equal(root.get("projectId"), projectId));

        if (status != null) {
            parts.add((root, query, cb) ->
                    cb.equal(root.get("status"), status));
        }

        if (priority != null) {
            parts.add((root, query, cb) ->
                    cb.equal(root.get("priority"), priority));
        }

        if (assignedTo != null) {
            parts.add((root, query, cb) ->
                    cb.equal(root.get("assignedTo"), assignedTo));
        }

        if (likePattern != null) {
            parts.add((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("title")), likePattern, '\\'),
                    cb.like(cb.lower(root.get("description")), likePattern, '\\')
            ));
        }

        return Specification.allOf(parts);
    }
}
