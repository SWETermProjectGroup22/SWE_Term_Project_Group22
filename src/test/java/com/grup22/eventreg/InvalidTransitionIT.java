package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-41 / SR-11: a change of an entry's state that the state model does not allow is rejected with
 * an explicit error code, and the entry does not change.
 * Acceptance criteria: US-5 AC5 (cancelling a Cancelled entry is rejected); AC2 of EVR-41 (an
 * Attended or NoShow entry cannot be cancelled); allowed cancellations still work (US-5 AC1).
 * Decisions by the SR-11 owner (14 Dec, EVR-41): code INVALID_STATE_TRANSITION, HTTP 409;
 * SR-7 (who may cancel) is checked before SR-11.
 *
 * Entries in the states Waitlisted, Attended and NoShow are stored directly through the repository.
 * This was written before SR-6 (EVR-22) reached main; SR-10 (attendance) is still missing, so
 * Attended and NoShow entries cannot be created through the service yet.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class InvalidTransitionIT {

    private static final Instant TEST_START = Instant.parse("2026-12-10T09:00:00Z");
    private static final Actor OWNER = new Actor("S-0001", Actor.Role.STUDENT);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired MockMvc mvc;
    @Autowired EntityManager entityManager;

    private UUID eventId;

    @BeforeEach
    void createEvent() {
        clock.setTo(TEST_START);
        Event event = eventService.createEvent("Poetry evening", 10, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
    }

    @AfterEach
    void resetClock() {
        // The TestClock bean is shared by all tests: leave it as we found it (lesson of PR #9).
        clock.setTo(TEST_START);
    }

    // --- AC1, US-5 AC5: Cancelled -> Cancelled is not allowed ------------------------------------

    @Test
    void cancellingACancelledEntryIsRejectedAndTheEntryStaysCancelled() {
        Registration entry = registrationService.register(eventId, "S-0001");
        registrationService.cancel(entry.getId(), OWNER);

        assertThatThrownBy(() -> registrationService.cancel(entry.getId(), OWNER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(entry.getId())).isEqualTo(RegistrationStatus.CANCELLED);
    }

    // --- AC2: Attended and NoShow entries cannot be cancelled -----------------------------------

    @Test
    void cancellingAnAttendedEntryIsRejectedAndTheEntryDoesNotChange() {
        Registration entry = storeEntryWithStatus(RegistrationStatus.ATTENDED);

        assertThatThrownBy(() -> registrationService.cancel(entry.getId(), OWNER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(entry.getId())).isEqualTo(RegistrationStatus.ATTENDED);
    }

    @Test
    void cancellingANoShowEntryIsRejectedAndTheEntryDoesNotChange() {
        Registration entry = storeEntryWithStatus(RegistrationStatus.NO_SHOW);

        assertThatThrownBy(() -> registrationService.cancel(entry.getId(), OWNER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(entry.getId())).isEqualTo(RegistrationStatus.NO_SHOW);
    }

    // --- AC3, US-5 AC1: the allowed cancellations still work ------------------------------------

    @Test
    void registeredEntryCanBeCancelled() {
        Registration entry = registrationService.register(eventId, "S-0001");

        registrationService.cancel(entry.getId(), OWNER);

        assertThat(statusOf(entry.getId())).isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void waitlistedEntryCanBeCancelled() {
        Registration entry = storeEntryWithStatus(RegistrationStatus.WAITLISTED);

        registrationService.cancel(entry.getId(), OWNER);

        assertThat(statusOf(entry.getId())).isEqualTo(RegistrationStatus.CANCELLED);
    }

    // --- AC5: SR-7 is checked before SR-11 ------------------------------------------------------

    @Test
    void callerWhoMayNotCancelGetsForbiddenEvenForACancelledEntry() {
        Registration entry = registrationService.register(eventId, "S-0001");
        registrationService.cancel(entry.getId(), OWNER);

        assertThatThrownBy(() ->
                registrationService.cancel(entry.getId(), new Actor("S-0002", Actor.Role.STUDENT)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        assertThat(statusOf(entry.getId())).isEqualTo(RegistrationStatus.CANCELLED);
    }

    // --- API: the error code reaches the caller as 409 (SR-14 error contract) -------------------

    @Test
    void cancellingACancelledEntryThroughTheApiIsAConflict() throws Exception {
        Registration entry = registrationService.register(eventId, "S-0001");
        registrationService.cancel(entry.getId(), OWNER);

        mvc.perform(post("/api/registrations/" + entry.getId() + "/cancel")
                        .with(TestLogin.asStudent("S-0001"))
                        .param("actorId", "S-0001").param("role", "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(statusOf(entry.getId())).isEqualTo(RegistrationStatus.CANCELLED);
    }

    // --- helpers --------------------------------------------------------------------------------

    /** ADR-005 (EVR-27): an entry that holds a place has one; the event has no extra quota, so MAIN. */
    private Registration storeEntryWithStatus(RegistrationStatus status) {
        PlaceType place = status == RegistrationStatus.WAITLISTED ? null : PlaceType.MAIN;
        return registrations.save(new Registration(eventId, "S-0001", status, place, TEST_START));
    }

    /**
     * Reads the status as stored in the database: the test is @Transactional, so without flush and
     * clear findById would return the same managed object that cancel() changed (review PR #23).
     */
    private RegistrationStatus statusOf(UUID registrationId) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(registrationId).orElseThrow().getStatus();
    }
}
