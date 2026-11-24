package com.secureflow.userservice.repository;

import com.secureflow.userservice.entity.Role;
import com.secureflow.userservice.entity.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByName(RoleName name);


}
