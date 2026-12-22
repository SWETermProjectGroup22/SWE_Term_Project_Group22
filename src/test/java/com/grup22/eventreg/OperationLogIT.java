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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static com.grup22.eventreg.TestLogin.DEMO_PASSWORD;
import static com.grup22.eventreg.TestLogin.asOrganizer;
import static com.grup22.eventreg.TestLogin.asStudent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-53 AC1 (log check): a registration, a rejected registration and a cancellation each leave one
 * log line that names the operation, the event and the result (or the error code). The logs hold no
 * password, no Authorization header and no student id (personal data; review of PR #62, point 1): a
 * line is traced to the entry by the registration id.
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
    @MockitoSpyBean RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    private String eventId;

    @BeforeEach
    void createEvent() throws Exception {
        clock.setTo(NOW);
        eventId = idOf(postJson("/api/events", """
                {"title": "Log check night", "capacity": 2, "extraCapacity": 0,
                 "registrationDeadline": "2026-12-20T18:00:00Z",
                 "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z"}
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
    void registrationLeavesALineWithRegistrationEventAndResult(CapturedOutput output) throws Exception {
        String registrationId = idOf(register("S-0001").andExpect(status().isCreated()));

        assertThat(output.getOut()).contains(registerLine(registrationId));
    }

    @Test
    void rejectedRegistrationLeavesALineWithPathAndErrorCode(CapturedOutput output) throws Exception {
        clock.setTo(Instant.parse("2026-12-20T18:00:01Z")); // one second after the deadline (SR-5)

        register("S-0001").andExpect(status().isConflict());

        // INFO: a rejection by a business rule is expected behaviour, not a problem of the system.
        assertThat(output.getOut()).containsPattern("INFO.*" + rejectedLine("REGISTRATION_CLOSED"));
    }

    /**
     * The service check normally stops a repeated request first. Here it is made to miss the stored
     * entry, so the insert really violates the unique constraint of V3 (ADR-002 decision point 2).
     */
    @Test
    void duplicateRejectedByTheConstraintLeavesALineAndNoStudentId(CapturedOutput output) throws Exception {
        register("S-0001").andExpect(status().isCreated());
        doReturn(false).when(registrations).existsByEventIdAndStudentId(UUID.fromString(eventId), "S-0001");

        register("S-0001").andExpect(status().isConflict());

        assertSoftly(softly -> {
            softly.assertThat(output.getOut()).containsPattern("INFO.*" + rejectedLine("DUPLICATE_REGISTRATION"));
            softly.assertThat(output.getAll()).doesNotContain("S-0001");
        });
    }

    @Test
    void cancellationLeavesALineWithRegistrationEventAndResult(CapturedOutput output) throws Exception {
        String registrationId = idOf(register("S-0001").andExpect(status().isCreated()));
        clock.advance(Duration.ofMinutes(5));

        cancel(registrationId, "S-0001").andExpect(status().isOk());

        assertThat(output.getOut()).contains(cancelLine(registrationId));
    }

    @Test
    void logsHoldNoPasswordNoAuthorizationHeaderAndNoStudentId(CapturedOutput output) throws Exception {
        String registrationId = idOf(register("S-0001").andExpect(status().isCreated()));
        cancel(registrationId, "S-0001").andExpect(status().isOk());
        clock.setTo(Instant.parse("2026-12-20T18:00:01Z"));
        register("S-0002").andExpect(status().isConflict());

        // The three operations are logged at all, so the check below is not passed by an empty log.
        assertThat(output.getOut())
                .contains(registerLine(registrationId))
                .contains(cancelLine(registrationId))
                .contains(rejectedLine("REGISTRATION_CLOSED"));
        assertThat(output.getAll())
                .doesNotContain(DEMO_PASSWORD)
                .doesNotContain(basicToken("ORG-01"))
                .doesNotContain(basicToken("S-0001"))
                .doesNotContain(basicToken("S-0002"))
                .doesNotContainIgnoringCase("authorization")
                .doesNotContain("S-0001")
                .doesNotContain("S-0002");
    }

    /** The value a client sends in the Authorization header for this user. */
    private static String basicToken(String userId) {
        return Base64.getEncoder().encodeToString((userId + ":" + DEMO_PASSWORD).getBytes(StandardCharsets.UTF_8));
    }

    // --- expected log lines -------------------------------------------------------------------

    private String registerLine(String registrationId) {
        return "register registration=" + registrationId + " event=" + eventId + " result=REGISTERED";
    }

    private String cancelLine(String registrationId) {
        return "cancel registration=" + registrationId + " event=" + eventId + " result=CANCELLED";
    }

    private String rejectedLine(String code) {
        return "rejected POST /api/events/" + eventId + "/registrations code=" + code;
    }

    // --- API calls ----------------------------------------------------------------------------

    private ResultActions register(String studentId) throws Exception {
        return mvc.perform(post("/api/events/" + eventId + "/registrations").with(asStudent(studentId)));
    }

    /** The owning student cancels. */
    private ResultActions cancel(String registrationId, String studentId) throws Exception {
        return mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                .with(asStudent(studentId)));
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body).with(asOrganizer()));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
