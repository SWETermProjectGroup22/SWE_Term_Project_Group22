package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-51 / SR-10: attendance can be marked only for a Registered entry, only by an Organizer, and only
 * between the start time and the end time of the event (both instants included). The entry then becomes
 * Attended (or NoShow). Any other request is rejected with an error code and the entry does not change.
 * Source: UR-5; US-13 AC1-AC5 (Requirements Lead decisions of 13 Dec); CL-4 (17 Dec, client written
 * feedback H3): any Organizer may mark attendance, not only the organizer of the event.
 *
 * Acceptance criteria of EVR-51:
 * AC1 during the event (start and end included) a Registered entry becomes Attended or NoShow;
 * AC2 one second before the start and one second after the end the request is rejected, entry unchanged;
 * AC3 a Waitlisted, Cancelled, Attended or NoShow entry cannot be marked (SR-11), entry unchanged;
 * AC4 a Student gets 403 FORBIDDEN, entry unchanged; an Organizer of another event is allowed (CL-4);
 * AC5 no entry becomes NoShow without a request from an Organizer.
 *
 * Fixture: capacity 1, so S-0001 is Registered and S-0002 Waitlisted; S-0003 is Waitlisted and then
 * cancels, so a Cancelled entry exists without freeing a place (no promotion, also after EVR-49).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class AttendanceIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant END = Instant.parse("2026-12-21T21:00:00Z");
    /** EVR-38: the service takes the Organizer who marks (the endpoint takes it from the login). */
    private static final Actor ORGANIZER = new Actor("ORG-01", Actor.Role.ORGANIZER);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired MockMvc mvc;
    @Autowired EntityManager entityManager;

    private UUID eventId;
    private Registration registered;
    private Registration waitlisted;
    private Registration cancelled;

    @BeforeEach
    void createEventWithRegisteredWaitlistedAndCancelledEntries() {
        clock.setTo(NOW);
        Event event = eventService.createEvent("Film night", 1, 0,
                Instant.parse("2026-12-20T18:00:00Z"), START, END, "ORG-01");
        eventId = event.getId();
        registered = registrationService.register(eventId, "S-0001");
        waitlisted = registrationService.register(eventId, "S-0002");
        cancelled = registrationService.register(eventId, "S-0003");
        registrationService.cancel(cancelled.getId(), new Actor("S-0003", Actor.Role.STUDENT));
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- AC1: during the event, start and end instants included ---------------------------------

    @Test
    void registeredEntryMarkedAttendedAtTheStartInstantBecomesAttended() {
        clock.setTo(START);

        registrationService.markAttendance(registered.getId(), RegistrationStatus.ATTENDED, ORGANIZER);

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.ATTENDED);
    }

    @Test
    void registeredEntryMarkedNoShowAtTheEndInstantBecomesNoShow() {
        clock.setTo(END);

        registrationService.markAttendance(registered.getId(), RegistrationStatus.NO_SHOW, ORGANIZER);

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.NO_SHOW);
    }

    // --- AC2: outside the window the request is rejected -----------------------------------------

    @Test
    void markingOneSecondBeforeTheStartIsRejectedAndTheEntryStaysRegistered() {
        clock.setTo(START.minusSeconds(1));

        assertThatThrownBy(() -> registrationService.markAttendance(registered.getId(), RegistrationStatus.ATTENDED, ORGANIZER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("ATTENDANCE_CLOSED");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    @Test
    void markingOneSecondAfterTheEndIsRejectedAndTheEntryStaysRegistered() {
        clock.setTo(END.plusSeconds(1));

        assertThatThrownBy(() -> registrationService.markAttendance(registered.getId(), RegistrationStatus.NO_SHOW, ORGANIZER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("ATTENDANCE_CLOSED");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    // --- AC3: only a Registered entry can be marked (SR-11) --------------------------------------

    @Test
    void waitlistedEntryCannotBeMarkedAndStaysWaitlisted() {
        clock.setTo(START);

        assertThatThrownBy(() -> registrationService.markAttendance(waitlisted.getId(), RegistrationStatus.ATTENDED, ORGANIZER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    @Test
    void cancelledEntryCannotBeMarkedAndStaysCancelled() {
        clock.setTo(START);

        assertThatThrownBy(() -> registrationService.markAttendance(cancelled.getId(), RegistrationStatus.ATTENDED, ORGANIZER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(cancelled)).isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void attendedEntryCannotBeMarkedNoShowAndStaysAttended() {
        clock.setTo(START);
        registrationService.markAttendance(registered.getId(), RegistrationStatus.ATTENDED, ORGANIZER);

        assertThatThrownBy(() -> registrationService.markAttendance(registered.getId(), RegistrationStatus.NO_SHOW, ORGANIZER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.ATTENDED);
    }

    @Test
    void noShowEntryCannotBeMarkedAttendedAndStaysNoShow() {
        clock.setTo(START);
        registrationService.markAttendance(registered.getId(), RegistrationStatus.NO_SHOW, ORGANIZER);

        assertThatThrownBy(() -> registrationService.markAttendance(registered.getId(), RegistrationStatus.ATTENDED, ORGANIZER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.NO_SHOW);
    }

    // --- AC4: roles, through the API (SR-15, CL-4) -----------------------------------------------

    @Test
    void organizerOfAnotherEventCanMarkAttendanceThroughTheApi() throws Exception {
        clock.setTo(START.plus(Duration.ofHours(1)));

        mvc.perform(post("/api/registrations/{id}/attendance", registered.getId())
                        .with(TestLogin.asOrganizer("ORG-02"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ATTENDED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ATTENDED"));

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.ATTENDED);
    }

    @Test
    void studentIsForbiddenAndTheEntryStaysRegistered() throws Exception {
        clock.setTo(START.plus(Duration.ofHours(1)));

        mvc.perform(post("/api/registrations/{id}/attendance", registered.getId())
                        .with(TestLogin.asStudent("S-0001"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ATTENDED\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    // --- API contract (SR-14): error codes of SR-10 through the API ------------------------------

    @Test
    void markingOutsideTheEventTimeThroughTheApiIsAConflict() throws Exception {
        clock.setTo(START.minusSeconds(1));

        mvc.perform(post("/api/registrations/{id}/attendance", registered.getId())
                        .with(TestLogin.asOrganizer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ATTENDED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ATTENDANCE_CLOSED"));

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    @Test
    void resultOtherThanAttendedOrNoShowIsRejectedAsValidationError() throws Exception {
        clock.setTo(START);

        mvc.perform(post("/api/registrations/{id}/attendance", registered.getId())
                        .with(TestLogin.asOrganizer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    // --- AC5: nothing changes automatically ------------------------------------------------------

    /** Guard: passes before and after the change; it fails only if a NoShow is ever set automatically. */
    @Test
    void entryStaysRegisteredAfterTheEndWhenNobodyMarksIt() {
        clock.setTo(END.plus(Duration.ofDays(1)));

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registrationService.listForEvent(eventId))
                .noneMatch(r -> r.getStatus() == RegistrationStatus.NO_SHOW);
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** Reads the stored row, not the object in memory (review of PR #23). */
    private RegistrationStatus statusOf(Registration registration) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(registration.getId()).orElseThrow().getStatus();
    }
}
