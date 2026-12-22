package com.grup22.eventreg;

import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import jakarta.persistence.EntityManager;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-31 part 1 / SR-16 (CR-1): an Organizer marks an entry as a role-holder through the API, and the
 * entry responses show the place type and the role-holder mark. The marking rule itself is on main
 * (EVR-28, PR #25, MarkRoleHolderIT); this card adds the endpoint and the response fields.
 *
 * Acceptance criteria (EVR-31 AC2, split 21 Dec):
 * AC2a an Organizer marks an entry: 200, the response shows roleHolder true, the stored entry is marked;
 * AC2b a Student gets 403 FORBIDDEN and the entry is not marked (SR-15, SR-16);
 * AC2c an unknown registration id gives 404 NOT_FOUND (SR-14);
 * AC2d entry responses show place (MAIN / EXTRA, ADR-005) and roleHolder; a Waitlisted entry shows
 *      place null (ADR-005, 17 Dec amendment).
 * Endpoint name proposed to the Requirements Lead (EVR-28 owner) on 21 Dec:
 * POST /api/registrations/{registrationId}/role-holder, Organizer only, no body.
 *
 * Fixture: capacity 1, extra quota 0, so S-0001 is Registered in a main place and S-0002 Waitlisted.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class RoleHolderApiIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired MockMvc mvc;
    @Autowired EntityManager entityManager;

    private UUID eventId;
    private Registration registered;
    private Registration waitlisted;

    @BeforeEach
    void createEventWithOneRegisteredAndOneWaitlistedEntry() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Board games evening", 1, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        registered = registrationService.register(eventId, "S-0001");
        waitlisted = registrationService.register(eventId, "S-0002");
    }

    /** The TestClock bean is shared by all test classes (review of PR #33). */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- AC2a: an Organizer marks through the API ----------------------------------------------

    @Test
    void organizerMarksAnEntryAsRoleHolderThroughTheApi() throws Exception {
        mvc.perform(post("/api/registrations/{id}/role-holder", waitlisted.getId())
                        .with(TestLogin.asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(waitlisted.getId().toString()))
                .andExpect(jsonPath("$.roleHolder").value(true));

        assertThat(storedRoleHolder(waitlisted)).isTrue();
    }

    // --- AC2b: a Student is forbidden ----------------------------------------------------------

    /** Guard: passes before the endpoint exists too (anything not listed is denied, EVR-35). */
    @Test
    void studentIsForbiddenAndTheEntryIsNotMarked() throws Exception {
        mvc.perform(post("/api/registrations/{id}/role-holder", waitlisted.getId())
                        .with(TestLogin.asStudent("S-0002")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(storedRoleHolder(waitlisted)).isFalse();
    }

    // --- AC2c: unknown id ------------------------------------------------------------------------

    @Test
    void unknownRegistrationIdIsNotFound() throws Exception {
        mvc.perform(post("/api/registrations/{id}/role-holder", UUID.randomUUID())
                        .with(TestLogin.asOrganizer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    // --- AC2d: place and role-holder mark in the entry responses ---------------------------------

    @Test
    void registerResponseShowsMainPlaceAndNoRoleHolderMark() throws Exception {
        UUID otherEvent = eventService.createEvent("Quiz night", 5, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();

        mvc.perform(post("/api/events/{id}/registrations", otherEvent)
                        .with(TestLogin.asStudent("S-0001"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"S-0001\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REGISTERED"))
                .andExpect(jsonPath("$.place").value("MAIN"))
                .andExpect(jsonPath("$.roleHolder").value(false));
    }

    @Test
    void waitlistedEntryShowsNoPlaceInTheList() throws Exception {
        mvc.perform(get("/api/events/{id}/registrations", eventId)
                        .with(TestLogin.asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].studentId").value("S-0001"))
                .andExpect(jsonPath("$[0].place").value("MAIN"))
                .andExpect(jsonPath("$[1].studentId").value("S-0002"))
                .andExpect(jsonPath("$[1].status").value("WAITLISTED"))
                .andExpect(jsonPath("$[1].place", nullValue()))
                .andExpect(jsonPath("$[1].roleHolder").value(false));
    }

    private boolean storedRoleHolder(Registration entry) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(entry.getId()).orElseThrow().isRoleHolder();
    }
}
