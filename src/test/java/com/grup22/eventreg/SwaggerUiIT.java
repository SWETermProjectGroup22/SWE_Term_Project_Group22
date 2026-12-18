package com.grup22.eventreg;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-60 (NFR-4 session EVR-59, demo of 26 Dec): Swagger UI and the OpenAPI description open without a
 * login, and the description declares HTTP Basic, so the Authorize button works with the demo users.
 * The role table of SR-15 (EVR-35) is not changed: the API still needs a login, and a path that is not in
 * the table is still denied.
 *
 * AC2: /swagger-ui/** and /v3/api-docs/** open without a login; role table unchanged (guards).
 * AC3: the OpenAPI description declares the HTTP Basic scheme.
 * AC1 (dependency, build green), AC4 (manual check through Swagger UI) and AC5 (README, SRS NFR-4)
 * are checked on the PR.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class SwaggerUiIT {

    @Autowired MockMvc mvc;

    // --- AC2: open without a login ---------------------------------------------------------------

    @Test
    void apiDescriptionOpensWithoutALoginAndListsTheApi() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.paths['/api/events']").exists())
                .andExpect(jsonPath("$.paths['/api/registrations/{registrationId}/cancel']").exists());
    }

    @Test
    void swaggerUiOpensWithoutALogin() throws Exception {
        mvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    // --- AC3: HTTP Basic in the description ------------------------------------------------------

    @Test
    void apiDescriptionDeclaresHttpBasicForTheWholeApi() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.basicAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.basicAuth.scheme").value("basic"))
                .andExpect(jsonPath("$.security[0].basicAuth").exists());
    }

    // --- AC2 guards: the role table is unchanged (pass before and after the change) -------------

    /** Guard: opening Swagger UI must not open the API itself. */
    @Test
    void apiStillNeedsALogin() throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    /** Guard: deny by default still holds for a path that is not in the role table. */
    @Test
    void pathNotInTheRoleTableIsStillDenied() throws Exception {
        mvc.perform(get("/api/not-in-the-role-table").with(asOrganizer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
