package com.grup22.eventreg;

import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static com.grup22.eventreg.TestLogin.DEMO_PASSWORD;
import static com.grup22.eventreg.TestLogin.asOrganizer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-53 AC1 (log check): a registration, a rejected registration and a cancellation each leave one
 * log line that names the operation, the event and the result (or the error code). The logs hold no
 * password and no Authorization header.
 *
 * The class is not @Transactional: every request commits, as on a deploy, and the test deletes its
 * own data. The log lines are read from the captured console output (OutputCaptureExtension).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class OperationLogIT {

    /** Before the registration deadline of the event. */
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    private String eventId;

    @BeforeEach
    void createEvent() throws Exception {
        clock.setTo(NOW);
        eventId = idOf(postJson("/api/events", """
                {"title": "Log check night", "capacity": 2, "extraCapacity": 0,
                 "registrationDeadline": "2026-12-20T18:00:00Z",
                 "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z",
                 "organizerId": "ORG-01"}
                """).andExpect(status().isCreated()));
    }

    /** The clock and the database are shared by all test classes. */
    @AfterEach
    void deleteOwnDataAndResetClock() {
        clock.setTo(NOW);
        if (eventId == null) {
            return; // creating the event failed; do not hide that error with another one
        }
        UUID id = UUID.fromString(eventId);
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", id);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(id));
        events.deleteById(id);
    }

    @Test
    void registrationLeavesALineWithEventStudentAndResult(CapturedOutput output) throws Exception {
        register("S-0001").andExpect(status().isCreated());

        assertThat(output.getOut())
                .contains("register event=" + eventId + " student=S-0001 result=REGISTERED");
    }

    @Test
    void rejectedRegistrationLeavesALineWithPathAndErrorCode(CapturedOutput output) throws Exception {
        clock.setTo(Instant.parse("2026-12-20T18:00:01Z")); // one second after the deadline (SR-5)

        register("S-0001").andExpect(status().isConflict());

        assertThat(output.getOut())
                .contains("rejected POST /api/events/" + eventId + "/registrations code=REGISTRATION_CLOSED");
    }

    @Test
    void cancellationLeavesALineWithRegistrationEventActorAndResult(CapturedOutput output) throws Exception {
        String registrationId = idOf(register("S-0001").andExpect(status().isCreated()));
        clock.advance(Duration.ofMinutes(5));

        cancel(registrationId, "S-0001").andExpect(status().isOk());

        assertThat(output.getOut()).contains("cancel registration=" + registrationId
                + " event=" + eventId + " actor=S-0001 result=CANCELLED");
    }

    @Test
    void logsHoldNoPasswordAndNoAuthorizationHeader(CapturedOutput output) throws Exception {
        String registrationId = idOf(register("S-0001").andExpect(status().isCreated()));
        cancel(registrationId, "S-0001").andExpect(status().isOk());
        clock.setTo(Instant.parse("2026-12-20T18:00:01Z"));
        register("S-0002").andExpect(status().isConflict());

        String basicToken = Base64.getEncoder()
                .encodeToString(("ORG-01:" + DEMO_PASSWORD).getBytes(StandardCharsets.UTF_8));
        // The three operations are logged at all, so the check below is not passed by an empty log.
        assertThat(output.getOut()).contains("register event=" + eventId);
        assertThat(output.getAll())
                .doesNotContain(DEMO_PASSWORD)
                .doesNotContain(basicToken)
                .doesNotContainIgnoringCase("authorization");
    }

    // --- API calls ----------------------------------------------------------------------------

    private ResultActions register(String studentId) throws Exception {
        return postJson("/api/events/" + eventId + "/registrations", "{\"studentId\": \"" + studentId + "\"}");
    }

    /** The owning student cancels. EVR-36 replaces the temporary parameters; only this method changes then. */
    private ResultActions cancel(String registrationId, String studentId) throws Exception {
        return mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                .param("actorId", studentId).param("role", "STUDENT").with(asOrganizer()));
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body).with(asOrganizer()));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
