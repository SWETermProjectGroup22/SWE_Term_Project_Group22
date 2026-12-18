package com.grup22.eventreg.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * EVR-60: the OpenAPI description behind Swagger UI (/swagger-ui/index.html). It declares HTTP Basic for
 * the whole API (ADR-003, SR-15), so the Authorize button in Swagger UI logs in with a demo user and every
 * request it sends carries that login.
 */
@Configuration
public class OpenApiConfig {

    static final String BASIC_AUTH = "basicAuth";

    @Bean
    OpenAPI campusEventRegistrationApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Campus Event Registration API")
                        .description("Events, registration with a waiting list, cancellation, attendance and "
                                + "the organizer summary. Log in with a demo user (Authorize, HTTP Basic).")
                        .version("v1"))
                .components(new Components().addSecuritySchemes(BASIC_AUTH,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("basic")))
                .addSecurityItem(new SecurityRequirement().addList(BASIC_AUTH));
    }
}
