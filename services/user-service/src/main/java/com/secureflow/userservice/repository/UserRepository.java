
package com.secureflow.userservice.repository;

import com.secureflow.userservice.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    List<User> findAllByOrganizationId(UUID organizationId);

    boolean existsByEmail(String email);

    boolean existsByAuthUserId(UUID authUserId);

    Optional<User> findByIdAndOrganization_Id(
            UUID userId,
            UUID organizationId
    );

    Optional<User> findByAuthUserId(UUID authUserId);

    @Query("""
    SELECT u FROM User u
    WHERE u.organization.id = :organizationId
    AND (
        :search IS NULL
        OR :search = ''
        OR LOWER(u.name) LIKE LOWER(CONCAT('%', :search, '%'))
        OR LOWER(u.email) LIKE LOWER(CONCAT('%', :search, '%'))
    )
    """)
    Page<User> searchByOrganization(
            @Param("organizationId") UUID organizationId,
            @Param("search") String search,
            Pageable pageable
    );
}
