package com.grup22.eventreg;

import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.RegistrationRepository;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static com.grup22.eventreg.TestLogin.asOrganizer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-11 / SR-14: Invalid requests return an error code and message and do not change stored data.
 *
 * Error contract (decision for EVR-11, recorded in the PR): every error body is {"code", "message"};
 * invalid input -> 400, unknown resource -> 404, request that conflicts with the current state -> 409.
 * Each test checks the status, the code, a non-empty message and that the stored data did not change.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class ApiErrorContractIT {

    /** Before the registration deadline of VALID_EVENT, so events can be created and registered. */
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    private static final String VALID_EVENT = """
            {"title": "Board game night", "capacity": 1,
             "registrationDeadline": "2026-12-20T18:00:00Z",
             "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z",
             "organizerId": "ORG-01"}
            """;

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;

    private long eventsBefore;
    private long registrationsBefore;

    @BeforeEach
    void countStoredDataAndSetClock() {
        clock.setTo(NOW);
        eventsBefore = events.count();
        registrationsBefore = registrations.count();
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- 400: invalid input -------------------------------------------------------------------

    @Test
    void eventWithoutTitleIsRejectedAsValidationError() throws Exception {
        String body = VALID_EVENT.replace("\"title\": \"Board game night\",", "");

        postJson("/api/events", body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void eventWithoutCapacityIsRejectedAsValidationError() throws Exception {
        String body = VALID_EVENT.replace("\"capacity\": 1,", "");

        postJson("/api/events", body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void unreadableJsonIsRejectedAsMalformedRequest() throws Exception {
        postJson("/api/events", "{\"title\": \"Board game night\", \"capacity\": ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void eventIdThatIsNotAUuidIsRejectedAsValidationError() throws Exception {
        mvc.perform(get("/api/events/not-a-uuid").with(asOrganizer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Invalid value for eventId"));
    }

    @Test
    void domainRuleViolationKeepsItsOwnCode() throws Exception {
        String body = VALID_EVENT.replace("\"capacity\": 1,", "\"capacity\": 0,");

        postJson("/api/events", body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAPACITY_INVALID"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void registrationWithoutStudentIdIsRejectedAsValidationError() throws Exception {
        String eventId = createEvent();

        postJson("/api/events/" + eventId + "/registrations", "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(registrations.count()).isEqualTo(registrationsBefore);
    }

    /** EVR-21: the caller's identity is required to cancel (temporary query parameters, TODO EVR-19). */
    @Test
    void cancellationWithoutActorIsRejectedAsValidationError() throws Exception {
        String eventId = createEvent();
        String registrationId = register(eventId, "S-0001");

        mvc.perform(post("/api/registrations/" + registrationId + "/cancel").param("role", "STUDENT")
                        .with(asOrganizer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Missing parameter actorId"));

        assertThat(statusOf(eventId)).isEqualTo("REGISTERED");
    }

    // --- 403: caller not allowed --------------------------------------------------------------

    /** SR-7 (EVR-21) through the API: another student cannot cancel S-0001's registration. */
    @Test
    void cancellationByAnotherStudentIsForbidden() throws Exception {
        String eventId = createEvent();
        String registrationId = register(eventId, "S-0001");

        mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                        .param("actorId", "S-0002").param("role", "STUDENT").with(asOrganizer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(statusOf(eventId)).isEqualTo("REGISTERED");
    }

    // --- 404: unknown resource ----------------------------------------------------------------

    @Test
    void registrationForUnknownEventIsNotFound() throws Exception {
        postJson("/api/events/" + UUID.randomUUID() + "/registrations", "{\"studentId\": \"S-0001\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(registrations.count()).isEqualTo(registrationsBefore);
    }

    // --- 409: conflicts with the current state ------------------------------------------------

    @Test
    void repeatedRegistrationIsAConflict() throws Exception {
        String eventId = createEvent();
        register(eventId, "S-0001");
        long afterFirst = registrations.count();

        postJson("/api/events/" + eventId + "/registrations", "{\"studentId\": \"S-0001\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_REGISTRATION"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(registrations.count()).isEqualTo(afterFirst);
    }

    /** Valid while main rejects a full event (SR-4). SR-6 (EVR-22) replaces this with a WAITLISTED entry. */
    @Test
    void registrationForFullEventIsAConflict() throws Exception {
        String eventId = createEvent(); // capacity 1
        register(eventId, "S-0001");
        long afterFirst = registrations.count();

        postJson("/api/events/" + eventId + "/registrations", "{\"studentId\": \"S-0002\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_FULL"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(registrations.count()).isEqualTo(afterFirst);
    }

    /** SR-5 rule (EVR-14) through the API: a request one second after the deadline (VALID_EVENT). */
    @Test
    void registrationAfterTheDeadlineIsRejectedWithItsOwnCode() throws Exception {
        String eventId = createEvent();
        clock.setTo(Instant.parse("2026-12-20T18:00:01Z"));

        postJson("/api/events/" + eventId + "/registrations", "{\"studentId\": \"S-0001\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(registrations.count()).isEqualTo(registrationsBefore);
    }

    // --- helpers ------------------------------------------------------------------------------

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body).with(asOrganizer()));
    }

    private String createEvent() throws Exception {
        String response = postJson("/api/events", VALID_EVENT)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private String register(String eventId, String studentId) throws Exception {
        String response = postJson("/api/events/" + eventId + "/registrations",
                "{\"studentId\": \"" + studentId + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    /** Status of the only registration of the event, read through the API. */
    private String statusOf(String eventId) throws Exception {
        String response = mvc.perform(get("/api/events/" + eventId + "/registrations").with(asOrganizer()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$[0].status");
    }
}
