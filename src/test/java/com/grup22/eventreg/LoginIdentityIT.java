package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static com.grup22.eventreg.TestLogin.asStudent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-36 / SR-15, SR-7 (ADR-003 decision point 2): the caller is the logged-in user. An id or a role in
 * the request body or in the query parameters is ignored.
 *
 * Start of every test: an event of ORG-01 with one place; S-0001 is Registered and S-0002 is first on
 * the waiting list. This data is created through the services, so it does not depend on the request
 * format that this card changes. The class is not @Transactional: every request commits, as on a
 * deploy, and the test deletes its own data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class LoginIdentityIT {

    /** Before the registration deadline and more than 3 hours before the start (SR-5, SR-9). */
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");
    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant END = Instant.parse("2026-12-21T21:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    private final List<UUID> ownEvents = new ArrayList<>();
    private UUID eventId;
    private UUID registeredEntry; // S-0001
    private UUID waitingEntry;    // S-0002

    @BeforeEach
    void eventWithOneRegisteredAndOneWaitingEntry() {
        clock.setTo(NOW);
        eventId = newEvent();
        registeredEntry = registrationService.register(eventId, "S-0001").getId();
        clock.advance(Duration.ofMinutes(1));
        waitingEntry = registrationService.register(eventId, "S-0002").getId();
        assertNothingChanged();
    }

    /** The clock and the database are shared by all test classes. */
    @AfterEach
    void deleteOwnDataAndResetClock() {
        clock.setTo(NOW);
        for (UUID id : ownEvents) {
            jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", id);
            jdbc.update("DELETE FROM registration WHERE event_id = ?", id);
            jdbc.update("DELETE FROM event WHERE id = ?", id);
        }
    }

    // --- register: the student is the logged-in user -------------------------------------------

    @Test
    void registrationBelongsToTheLoggedInStudentEvenIfTheBodyHoldsAnotherId() throws Exception {
        UUID otherEvent = newEvent();

        mvc.perform(json(post("/api/events/" + otherEvent + "/registrations"), "{\"studentId\": \"S-0002\"}")
                        .with(asStudent("S-0001")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.studentId").value("S-0001"));

        assertOnlyEntryBelongsTo("S-0001", otherEvent);
    }

    @Test
    void registrationNeedsNoIdInTheRequest() throws Exception {
        UUID otherEvent = newEvent();

        mvc.perform(post("/api/events/" + otherEvent + "/registrations").with(asStudent("S-0001")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.studentId").value("S-0001"));

        assertOnlyEntryBelongsTo("S-0001", otherEvent);
    }

    // --- create event: the organizer is the logged-in user -------------------------------------

    @Test
    void eventBelongsToTheLoggedInOrganizerEvenIfTheBodyHoldsAnotherId() throws Exception {
        UUID created = createEventAs("ORG-02", "\"organizerId\": \"ORG-01\",");

        assertThat(events.findById(created).orElseThrow().getOrganizerId()).isEqualTo("ORG-02");
    }

    @Test
    void creatingAnEventNeedsNoOrganizerIdInTheRequest() throws Exception {
        UUID created = createEventAs("ORG-01", "");

        assertThat(events.findById(created).orElseThrow().getOrganizerId()).isEqualTo("ORG-01");
    }

    // --- cancel: the caller is the logged-in user (SR-7) ---------------------------------------

    /** The gap found in the review of PR #22 (Risk Register R20): a student claims to be the organizer. */
    @Test
    void studentWhoClaimsToBeTheOrganizerInTheParametersCannotCancelAnotherStudentsEntry() throws Exception {
        mvc.perform(cancel(registeredEntry).param("actorId", "ORG-01").param("role", "ORGANIZER")
                        .with(asStudent("S-0003")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertNothingChanged();
    }

    /** Demo scenario "unauthorised cancel". */
    @Test
    void studentCannotCancelTheEntryOfAnotherStudent() throws Exception {
        mvc.perform(cancel(registeredEntry).with(asStudent("S-0002")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertNothingChanged();
    }

    @Test
    void studentCancelsTheirOwnEntryAndIsRecordedAsTheActor() throws Exception {
        mvc.perform(cancel(registeredEntry).with(asStudent("S-0001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(registeredEntry.toString()))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertCancelledBy("S-0001");
    }

    /** CR-2: any Organizer may cancel, here one who is not the organizer of the event. */
    @Test
    void anotherOrganizerCancelsAnEntryAndIsRecordedAsTheActor() throws Exception {
        mvc.perform(cancel(registeredEntry).with(asOrganizer("ORG-02")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertCancelledBy("ORG-02");
    }

    // --- cancel: error cases of the form spec "Cancel registration with promotion" (SR-14) -----

    @Test
    void cancellingAnUnknownRegistrationIsNotFound() throws Exception {
        mvc.perform(cancel(UUID.randomUUID()).with(asStudent("S-0001")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertNothingChanged();
    }

    /** Guard: the behaviour exists before EVR-36, but no test covered it for the cancel endpoint. */
    @Test
    void cancellingWithAnInvalidIdIsAValidationError() throws Exception {
        mvc.perform(post("/api/registrations/not-a-uuid/cancel").with(asStudent("S-0001")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Invalid value for registrationId"));

        assertNothingChanged();
    }

    /** Guard, as above: nobody is promoted either. */
    @Test
    void cancellingWithoutALoginIsUnauthenticated() throws Exception {
        mvc.perform(cancel(registeredEntry))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertNothingChanged();
    }

    // --- stored state --------------------------------------------------------------------------

    /** S-0001 is Registered, S-0002 is Waitlisted, and only their two registrations are recorded (SR-13). */
    private void assertNothingChanged() {
        assertThat(registrations.findByEventIdOrderByRequestedAtAsc(eventId))
                .extracting(Registration::getId, Registration::getStudentId, Registration::getStatus)
                .containsExactly(tuple(registeredEntry, "S-0001", RegistrationStatus.REGISTERED),
                        tuple(waitingEntry, "S-0002", RegistrationStatus.WAITLISTED));
        assertThat(stateChanges.findByRegistrationId(registeredEntry)).hasSize(1);
        assertThat(stateChanges.findByRegistrationId(waitingEntry)).hasSize(1);
    }

    /** The entry of S-0001 is Cancelled with the caller as actor (SR-13), and S-0002 is promoted (SR-8). */
    private void assertCancelledBy(String actorId) {
        assertThat(registrations.findByEventIdOrderByRequestedAtAsc(eventId))
                .extracting(Registration::getId, Registration::getStatus)
                .containsExactly(tuple(registeredEntry, RegistrationStatus.CANCELLED),
                        tuple(waitingEntry, RegistrationStatus.REGISTERED));
        assertThat(stateChanges.findByRegistrationId(registeredEntry))
                .extracting(StateChange::getNewStatus, StateChange::getActorId)
                .containsExactlyInAnyOrder(tuple(RegistrationStatus.REGISTERED, "S-0001"),
                        tuple(RegistrationStatus.CANCELLED, actorId));
    }

    /** One entry, stored for this student and recorded with this student as the actor (SR-13). */
    private void assertOnlyEntryBelongsTo(String studentId, UUID event) {
        List<Registration> entries = registrations.findByEventIdOrderByRequestedAtAsc(event);
        assertThat(entries).extracting(Registration::getStudentId, Registration::getStatus)
                .containsExactly(tuple(studentId, RegistrationStatus.REGISTERED));
        assertThat(stateChanges.findByRegistrationId(entries.getFirst().getId()))
                .extracting(StateChange::getActorId).containsExactly(studentId);
    }

    // --- set-up and API calls ------------------------------------------------------------------

    private UUID newEvent() {
        Event event = eventService.createEvent("Login identity night", 1, 0, DEADLINE, START, END, "ORG-01");
        ownEvents.add(event.getId());
        return event.getId();
    }

    /** Creates an event through the API; organizerField is an extra line of the body or empty. */
    private UUID createEventAs(String organizerId, String organizerField) throws Exception {
        ResultActions result = mvc.perform(json(post("/api/events"), """
                {"title": "Login identity night", "capacity": 1, "extraCapacity": 0, %s
                 "registrationDeadline": "2026-12-20T18:00:00Z",
                 "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z"}
                """.formatted(organizerField)).with(asOrganizer(organizerId)));
        result.andExpect(status().isCreated());
        UUID created = UUID.fromString(JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id"));
        ownEvents.add(created); // before the next check, so the event is deleted even if that check fails
        result.andExpect(jsonPath("$.organizerId").value(organizerId));
        return created;
    }

    private static MockHttpServletRequestBuilder cancel(UUID registrationId) {
        return post("/api/registrations/" + registrationId + "/cancel");
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
