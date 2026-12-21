package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.service.RegistrationService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-15, part A: create an event, register, list and cancel through the REST API.
 *
 * The class is not @Transactional on purpose: every request commits its own transaction, so the list
 * is read from the database and not from objects of an earlier request. The test deletes its own data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class EventRegistrationFlowIT {

    /** Before the registration deadline of the event. */
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired RegistrationService registrationService;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    private String eventId;

    @BeforeEach
    void createEventWithTwoPlaces() throws Exception {
        clock.setTo(NOW);
        eventId = idOf(postJson("/api/events", """
                {"title": "Board game night", "capacity": 2, "extraCapacity": 0,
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
        // SR-13 (EVR-38): the state-change records reference the entries, so they are removed first.
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", id);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(id));
        events.deleteById(id);
    }

    /** AC1 (UR-2; order of request time as used by SR-6). */
    @Test
    void registeredStudentsAreListedInOrderOfRequestTime() throws Exception {
        // The later request is sent first, so the order cannot come from the order of insertion.
        clock.setTo(NOW.plus(Duration.ofMinutes(5)));
        register("S-0002");
        clock.setTo(NOW);
        register("S-0001");

        list()
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].studentId").value("S-0001"))
                .andExpect(jsonPath("$[0].status").value("REGISTERED"))
                .andExpect(jsonPath("$[0].requestedAt").value("2026-12-10T09:00:00Z"))
                .andExpect(jsonPath("$[1].studentId").value("S-0002"))
                .andExpect(jsonPath("$[1].status").value("REGISTERED"))
                .andExpect(jsonPath("$[1].requestedAt").value("2026-12-10T09:05:00Z"));
    }

    /** AC2 (UR-3, SR-7: the owning student cancels). */
    @Test
    void cancelledEntryStaysInTheListAndTheOtherEntryDoesNotChange() throws Exception {
        String first = register("S-0001");
        clock.advance(Duration.ofMinutes(5));
        String second = register("S-0002");

        cancel(first, "S-0001");

        list()
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(first))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[1].id").value(second))
                .andExpect(jsonPath("$[1].studentId").value("S-0002"))
                .andExpect(jsonPath("$[1].requestedAt").value("2026-12-10T09:05:00Z"))
                .andExpect(jsonPath("$[1].status").value("REGISTERED"));
    }

    /**
     * AC3 (SR-4, SR-6): a request for a full event is waitlisted through the API and the place count
     * does not change.
     * Replaced in EVR-22 (SR-6): the original AC3 expected 409 EVENT_FULL for this request and then let
     * S-0003 register again after a cancellation. With SR-6 the request is waitlisted, and a second
     * request by S-0003 is a duplicate (SR-3). The freed place going to S-0003 is checked again by the
     * SR-8 cycle (promotion), split from EVR-22 to EVR-49 on 14 Dec.
     */
    @Test
    void requestForAFullEventIsWaitlisted() throws Exception {
        register("S-0001");
        clock.advance(Duration.ofMinutes(5));
        register("S-0002");
        clock.advance(Duration.ofMinutes(5));

        requestRegistration("S-0003")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.studentId").value("S-0003"))
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.position").value(1));

        list()
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].status").value("REGISTERED"))
                .andExpect(jsonPath("$[1].status").value("REGISTERED"))
                .andExpect(jsonPath("$[2].studentId").value("S-0003"))
                .andExpect(jsonPath("$[2].status").value("WAITLISTED"))
                .andExpect(jsonPath("$[2].position").value(1));
    }

    /**
     * EVR-22, US-8 AC1 (SR-6): the response to a request states Registered, or Waitlisted with the
     * position, so the student knows the outcome at once. A Registered entry has no position.
     * Decision of 13 Dec (EVR-22): the API returns the computed position for Waitlisted entries.
     */
    @Test
    void waitlistedRequestsAreToldTheirPositionInOrderOfRequestTime() throws Exception {
        register("S-0001");
        register("S-0002");
        clock.advance(Duration.ofMinutes(1));

        requestRegistration("S-0003")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.position").value(1));
        clock.advance(Duration.ofMinutes(1));
        requestRegistration("S-0004")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.position").value(2));

        list()
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].position").doesNotExist())
                .andExpect(jsonPath("$[1].position").doesNotExist())
                .andExpect(jsonPath("$[2].studentId").value("S-0003"))
                .andExpect(jsonPath("$[2].position").value(1))
                .andExpect(jsonPath("$[3].studentId").value("S-0004"))
                .andExpect(jsonPath("$[3].position").value(2));
    }

    /**
     * Review of PR #20 (Gökçe), SR-6 with A10: when a Waitlisted entry is cancelled, the entries behind
     * it move up one place; the cancelled entry has no position. Checked through the API and in the
     * stored data.
     */
    @Test
    void entriesBehindACancelledWaitlistedEntryMoveUp() throws Exception {
        register("S-0001");
        register("S-0002");
        clock.advance(Duration.ofMinutes(1));
        String third = idOf(requestRegistration("S-0003").andExpect(jsonPath("$.position").value(1)));
        clock.advance(Duration.ofMinutes(1));
        String fourth = idOf(requestRegistration("S-0004").andExpect(jsonPath("$.position").value(2)));
        clock.advance(Duration.ofMinutes(1));
        String fifth = idOf(requestRegistration("S-0005").andExpect(jsonPath("$.position").value(3)));

        cancel(third, "S-0003");

        list()
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[2].id").value(third))
                .andExpect(jsonPath("$[2].status").value("CANCELLED"))
                .andExpect(jsonPath("$[2].position").doesNotExist())
                .andExpect(jsonPath("$[3].id").value(fourth))
                .andExpect(jsonPath("$[3].status").value("WAITLISTED"))
                .andExpect(jsonPath("$[3].position").value(1))
                .andExpect(jsonPath("$[4].id").value(fifth))
                .andExpect(jsonPath("$[4].status").value("WAITLISTED"))
                .andExpect(jsonPath("$[4].position").value(2));

        // Stored state: the cancelled row is kept, the Registered entries are untouched.
        UUID id = UUID.fromString(eventId);
        assertThat(registrations.findById(UUID.fromString(third)).orElseThrow().getStatus())
                .isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(registrations.countByEventIdAndStatus(id, RegistrationStatus.REGISTERED)).isEqualTo(2);
        assertThat(registrations.countByEventIdAndStatus(id, RegistrationStatus.WAITLISTED)).isEqualTo(2);
        assertThat(registrations.waitingListPosition(UUID.fromString(fourth))).isEqualTo(1);
        assertThat(registrations.waitingListPosition(UUID.fromString(fifth))).isEqualTo(2);
    }

    // --- SR-18: order of the whole list and unknown event ------------------------------------

    /**
     * SR-18 (v1.40, CR-1): entries that are not Waitlisted come first in request-time order, then the
     * Waitlisted entries in waiting-list order. The list is not filtered here, so the test also shows
     * that a role-holder promoted from the waiting list is listed with the other non-Waitlisted entries,
     * before an unmarked entry that was requested earlier and is still waiting. In request-time order
     * alone, S-0003 would come before S-0004.
     */
    @Test
    void entriesThatAreNotWaitlistedComeFirstAndThePromotedRoleHolderIsListedBeforeAnEarlierWaitingEntry()
            throws Exception {
        String first = register("S-0001");
        String second = register("S-0002");
        clock.advance(Duration.ofMinutes(1));
        String unmarkedEarlier = idOf(requestRegistration("S-0003").andExpect(jsonPath("$.status").value("WAITLISTED")));
        clock.advance(Duration.ofMinutes(1));
        String markedLater = idOf(requestRegistration("S-0004").andExpect(jsonPath("$.status").value("WAITLISTED")));
        // Set-up only: the mark through the API (POST /api/registrations/{id}/role-holder) comes with PR #58.
        registrationService.markRoleHolder(UUID.fromString(markedLater), new Actor("ORG-01", Actor.Role.ORGANIZER));

        cancel(first, "S-0001"); // SR-8 promotes the role-holder S-0004, not S-0003

        list()
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].id").value(first))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[1].id").value(second))
                .andExpect(jsonPath("$[1].status").value("REGISTERED"))
                .andExpect(jsonPath("$[2].id").value(markedLater))
                .andExpect(jsonPath("$[2].status").value("REGISTERED"))
                .andExpect(jsonPath("$[2].requestedAt").value("2026-12-10T09:02:00Z"))
                .andExpect(jsonPath("$[2].position").doesNotExist())
                .andExpect(jsonPath("$[3].id").value(unmarkedEarlier))
                .andExpect(jsonPath("$[3].status").value("WAITLISTED"))
                .andExpect(jsonPath("$[3].requestedAt").value("2026-12-10T09:01:00Z"))
                .andExpect(jsonPath("$[3].position").value(1));

        // Stored state agrees with the list: two places taken, one entry still waiting.
        UUID id = UUID.fromString(eventId);
        assertThat(registrations.countByEventIdAndStatus(id, RegistrationStatus.REGISTERED)).isEqualTo(2);
        assertThat(registrations.countByEventIdAndStatus(id, RegistrationStatus.WAITLISTED)).isEqualTo(1);
        assertThat(registrations.findById(UUID.fromString(unmarkedEarlier)).orElseThrow().getStatus())
                .isEqualTo(RegistrationStatus.WAITLISTED);
    }

    /** SR-18 with SR-14: the list of an unknown event is rejected with NOT_FOUND and changes nothing. */
    @Test
    void listOfAnUnknownEventIsNotFoundAndChangesNothing() throws Exception {
        register("S-0001");
        long registrationsBefore = registrations.count();
        long eventsBefore = events.count();

        mvc.perform(get("/api/events/" + UUID.randomUUID() + "/registrations").with(asOrganizer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(registrations.count()).isEqualTo(registrationsBefore);
        assertThat(events.count()).isEqualTo(eventsBefore);
        list().andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].studentId").value("S-0001"))
                .andExpect(jsonPath("$[0].status").value("REGISTERED"));
    }

    // --- API calls ----------------------------------------------------------------------------

    private String register(String studentId) throws Exception {
        return idOf(requestRegistration(studentId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.studentId").value(studentId))
                .andExpect(jsonPath("$.status").value("REGISTERED")));
    }

    private ResultActions requestRegistration(String studentId) throws Exception {
        return postJson("/api/events/" + eventId + "/registrations", "{\"studentId\": \"" + studentId + "\"}");
    }

    /** The owning student cancels. EVR-36 replaces the temporary parameters; only this method changes then. */
    private void cancel(String registrationId, String studentId) throws Exception {
        mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                        .param("actorId", studentId).param("role", "STUDENT").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(registrationId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    private ResultActions list() throws Exception {
        return mvc.perform(get("/api/events/" + eventId + "/registrations").with(asOrganizer())).andExpect(status().isOk());
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body).with(asOrganizer()));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
