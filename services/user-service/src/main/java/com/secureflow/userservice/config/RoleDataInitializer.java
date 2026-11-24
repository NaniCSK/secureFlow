
package com.secureflow.userservice.config;

import com.secureflow.userservice.entity.Role;
import com.secureflow.userservice.entity.RoleName;
import com.secureflow.userservice.repository.RoleRepository;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class RoleDataInitializer implements CommandLineRunner {

    private final RoleRepository roleRepository;

    public RoleDataInitializer(RoleRepository roleRepository) {
        this.roleRepository = roleRepository;
    }

    @Override
    public void run(String... args) {

        createRole(RoleName.SUPER_ADMIN,
                "Full platform administration");

        createRole(RoleName.ORG_ADMIN,
                "Organization administration");

        createRole(RoleName.MANAGER,
                "Manage projects and teams");

        createRole(RoleName.MEMBER,
                "Standard organization member");

        createRole(RoleName.VIEWER,
                "Read-only access");
    }

    private void createRole(RoleName name, String description) {

        if (roleRepository.findByName(name).isEmpty()) {

            Role role = new Role(name, description);
            roleRepository.save(role);

            System.out.println("Created role: " + name);
        }
    }
}
