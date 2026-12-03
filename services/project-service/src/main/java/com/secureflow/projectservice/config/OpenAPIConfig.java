package com.secureflow.projectservice.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Swagger UI: http://localhost:8083/swagger-ui.html
@Configuration
public class OpenAPIConfig {

    @Bean
    public OpenAPI secureFlowOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("SecureFlow Project Service API")
                        .description("Projects, project members, tasks and workflow statuses")
                        .version("1.0.0")
                )
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        "bearerAuth",
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")
                                )
                );
    }
}
