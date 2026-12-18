package com.grup22.eventreg;

import com.grup22.eventreg.domain.EventRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static com.grup22.eventreg.TestLogin.asStudent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-35 / SR-15 (ADR-003): a request without a valid login is rejected with 401 UNAUTHENTICATED,
 * using the SR-14 error body, and changes no stored data. The health check stays open (NFR-3).
 *
 * Cycle 1: a request without a valid login gets 401. Cycle 2: the role table of EVR-35 (SR-15):
 * a logged-in user whose role is not allowed, or who calls a path that is not in the table, gets
 * 403 FORBIDDEN with the SR-14 body and no data changes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class RoleAuthorizationIT {

    /** Before the registration deadline of the event below. */
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    private static final String VALID_EVENT = """
            {"title": "Board game night", "capacity": 1, "extraCapacity": 0,
             "registrationDeadline": "2026-12-20T18:00:00Z",
             "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z",
             "organizerId": "ORG-01"}
            """;

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired TestClock clock;

    @BeforeEach
    void setClock() {
        clock.setTo(NOW);
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    @Test
    void createEventWithoutLoginIsRejectedAsUnauthenticated() throws Exception {
        long eventsBefore = events.count();

        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(VALID_EVENT))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void healthCheckStaysOpenWithoutLogin() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void wrongPasswordIsRejectedAsUnauthenticated() throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(VALID_EVENT)
                        .with(httpBasic("ORG-01", "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // --- cycle 2: role table (SR-15) ----------------------------------------------------------

    @Test
    void studentCannotCreateAnEvent() throws Exception {
        long eventsBefore = events.count();

        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(VALID_EVENT)
                        .with(asStudent("S-0001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void studentCannotSeeTheRegistrationList() throws Exception {
        String eventId = createEventAsOrganizer();

        mvc.perform(get("/api/events/" + eventId + "/registrations").with(asStudent("S-0001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void organizerCanCreateAnEvent() throws Exception {
        createEventAsOrganizer();
    }

    /** A19: an organizer may register themselves as a participant (ORG-01 logs in and registers ORG-01). */
    @Test
    void organizerCanRegisterForAnEvent() throws Exception {
        String eventId = createEventAsOrganizer();

        mvc.perform(post("/api/events/" + eventId + "/registrations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\": \"ORG-01\"}").with(asOrganizer()))
                .andExpect(status().isCreated());
    }

    @Test
    void studentCanRegisterForAnEvent() throws Exception {
        String eventId = createEventAsOrganizer();

        mvc.perform(post("/api/events/" + eventId + "/registrations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\": \"S-0001\"}").with(asStudent("S-0001")))
                .andExpect(status().isCreated());
    }

    // --- allowed rows of the role table, one test per row and role (coverage, PR #22 review) ----

    @Test
    void organizerCanViewAnEvent() throws Exception {
        String eventId = createEventAsOrganizer();

        mvc.perform(get("/api/events/" + eventId).with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventId));
    }

    @Test
    void studentCanViewAnEvent() throws Exception {
        String eventId = createEventAsOrganizer();

        mvc.perform(get("/api/events/" + eventId).with(asStudent("S-0001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventId));
    }

    @Test
    void organizerCanSeeTheRegistrationList() throws Exception {
        String eventId = createEventAsOrganizer();
        registerAs("S-0001", eventId);

        mvc.perform(get("/api/events/" + eventId + "/registrations").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].studentId").value("S-0001"));
    }

    /**
     * The role table lets a student call cancel; ownership (SR-7) is checked in the service.
     * Bridge until EVR-36: actorId/role still come from query parameters and must match the login here.
     */
    @Test
    void studentCanCancelTheirOwnRegistration() throws Exception {
        String eventId = createEventAsOrganizer();
        String registrationId = registerAs("S-0001", eventId);

        mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                        .param("actorId", "S-0001").param("role", "STUDENT").with(asStudent("S-0001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    /** Organizer ORG-01 cancels a registration for their own event (SR-7). Same bridge as above. */
    @Test
    void organizerCanCancelARegistrationForTheirEvent() throws Exception {
        String eventId = createEventAsOrganizer();
        String registrationId = registerAs("S-0001", eventId);

        mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                        .param("actorId", "ORG-01").param("role", "ORGANIZER").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    /** Deny by default: a path that is not in the role table, here the actuator info endpoint. */
    @Test
    void pathOutsideTheRoleTableIsDeniedEvenToAnOrganizer() throws Exception {
        mvc.perform(get("/actuator/info").with(asOrganizer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    /** Deny by default also protects writes: a method that is not in the table changes no data. */
    @Test
    void writeOutsideTheRoleTableIsDeniedAndChangesNoData() throws Exception {
        String eventId = createEventAsOrganizer();
        String registrationId = registerAs("S-0001", eventId);

        mvc.perform(delete("/api/registrations/" + registrationId).with(asOrganizer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mvc.perform(get("/api/events/" + eventId + "/registrations").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(registrationId))
                .andExpect(jsonPath("$[0].status").value("REGISTERED"));
    }

    private String registerAs(String studentId, String eventId) throws Exception {
        String response = mvc.perform(post("/api/events/" + eventId + "/registrations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\": \"" + studentId + "\"}").with(asStudent(studentId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private String createEventAsOrganizer() throws Exception {
        String response = mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_EVENT).with(asOrganizer()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }
}
