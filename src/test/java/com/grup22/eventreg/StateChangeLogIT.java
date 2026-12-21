package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-38 / SR-13 (A22): every change of an entry's state is recorded with the previous state, the new
 * state, the time from the clock and the actor; the cause is empty except for a promotion. A rejected
 * request records nothing.
 *
 * Cycle 1: a registration adds exactly one record, null -> REGISTERED or
 * null -> WAITLISTED, with the student as actor (the studentId of the request until EVR-36).
 * Cycle 2: a cancellation adds REGISTERED -> CANCELLED with the caller as actor (the actor of the request
 * until EVR-36); a promotion adds WAITLISTED -> REGISTERED with actor SYSTEM and the cause
 * "CANCELLATION by <actor id>".
 * Cycle 3: marking attendance adds REGISTERED -> ATTENDED or NO_SHOW with the marking Organizer as actor.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class StateChangeLogIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");
    /** Between the start (21 Dec 18:00) and the end (21:00) of the event: attendance may be marked. */
    private static final Instant DURING_EVENT = Instant.parse("2026-12-21T19:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;
    @Autowired MockMvc mvc;

    private UUID eventId;

    @BeforeEach
    void createEventWithOnePlace() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Chess evening", 1, 0, DEADLINE,
                Instant.parse("2026-12-21T18:00:00Z"), Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- cycle 1: registration --------------------------------------------------------------------

    @Test
    void registrationThatGetsAPlaceAddsOneRecordWithTheStudentAsActor() {
        Registration entry = registrationService.register(eventId, "S-0001");

        assertThat(recordsOf(entry)).singleElement().satisfies(record -> {
            assertThat(record.getPreviousStatus()).isNull();
            assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.REGISTERED);
            assertThat(record.getChangedAt()).isEqualTo(NOW);
            assertThat(record.getActorId()).isEqualTo("S-0001");
            assertThat(record.getCause()).isNull();
        });
    }

    @Test
    void registrationOnAFullEventAddsOneWaitlistedRecord() {
        registrationService.register(eventId, "S-0001");
        Instant later = NOW.plusSeconds(60);
        clock.setTo(later);

        Registration entry = registrationService.register(eventId, "S-0002");

        assertThat(recordsOf(entry)).singleElement().satisfies(record -> {
            assertThat(record.getPreviousStatus()).isNull();
            assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
            assertThat(record.getChangedAt()).isEqualTo(later);
            assertThat(record.getActorId()).isEqualTo("S-0002");
            assertThat(record.getCause()).isNull();
        });
    }

    /** V1 accepts ids up to 64 characters (student_id, organizer_id); the record must store such an id whole. */
    @Test
    void registrationWithASixtyFourCharacterIdRecordsTheWholeIdAsActor() {
        String longId = "S-" + "0".repeat(62);

        Registration entry = registrationService.register(eventId, longId);

        assertThat(recordsOf(entry)).singleElement()
                .satisfies(record -> assertThat(record.getActorId()).isEqualTo(longId));
    }

    // --- cycle 2: cancellation and promotion ------------------------------------------------------

    @Test
    void studentCancellingARegisteredEntryAddsOneRecordWithTheStudentAsActor() {
        Registration entry = registrationService.register(eventId, "S-0001");
        Instant later = NOW.plusSeconds(60);
        clock.setTo(later);

        registrationService.cancel(entry.getId(), new Actor("S-0001", Actor.Role.STUDENT));

        assertThat(recordsOf(entry)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.CANCELLED);
                    assertThat(record.getChangedAt()).isEqualTo(later);
                    assertThat(record.getActorId()).isEqualTo("S-0001");
                    assertThat(record.getCause()).isNull();
                });
    }

    @Test
    void organizerCancellingAnEntryAddsOneRecordWithTheOrganizerAsActor() {
        Registration entry = registrationService.register(eventId, "S-0001");

        registrationService.cancel(entry.getId(), new Actor("ORG-01", Actor.Role.ORGANIZER));

        assertThat(recordsOf(entry)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.CANCELLED);
                    assertThat(record.getActorId()).isEqualTo("ORG-01");
                    assertThat(record.getCause()).isNull();
                });
    }

    /** Cancelling a Waitlisted entry frees no place: one record for that entry, no promotion of another one. */
    @Test
    void cancellingAWaitlistedEntryAddsOneRecordAndNoPromotionRecord() {
        registrationService.register(eventId, "S-0001");
        Registration waiting = registrationService.register(eventId, "S-0002");
        Registration otherWaiting = registrationService.register(eventId, "S-0003");
        long before = storedRecords();
        Instant later = NOW.plusSeconds(60);
        clock.setTo(later);

        registrationService.cancel(waiting.getId(), new Actor("S-0002", Actor.Role.STUDENT));

        assertThat(storedRecords()).isEqualTo(before + 1);
        assertThat(recordsOf(waiting)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.CANCELLED);
                    assertThat(record.getChangedAt()).isEqualTo(later);
                    assertThat(record.getActorId()).isEqualTo("S-0002");
                    assertThat(record.getCause()).isNull();
                });
        assertThat(recordsOf(otherWaiting)).filteredOn(record -> record.getPreviousStatus() != null).isEmpty();
    }

    @Test
    void promotionAddsARecordWithActorSystemAndTheCancellationAsCause() {
        Registration first = registrationService.register(eventId, "S-0001");
        Registration waiting = registrationService.register(eventId, "S-0002");
        Instant later = NOW.plusSeconds(120);
        clock.setTo(later);

        registrationService.cancel(first.getId(), new Actor("S-0001", Actor.Role.STUDENT));

        assertThat(recordsOf(waiting)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    assertThat(record.getChangedAt()).isEqualTo(later);
                    assertThat(record.getActorId()).isEqualTo(StateChange.SYSTEM);
                    assertThat(record.getCause()).isEqualTo("CANCELLATION by S-0001");
                });
    }

    // --- cycle 3: attendance ----------------------------------------------------------------------

    @Test
    void markingAttendedAddsOneRecordWithTheMarkingOrganizerAsActor() {
        Registration entry = registrationService.register(eventId, "S-0001");
        clock.setTo(DURING_EVENT);

        // Any Organizer may mark (CL-4): ORG-02 is not the organizer of the event and is the actor.
        registrationService.markAttendance(entry.getId(), RegistrationStatus.ATTENDED,
                new Actor("ORG-02", Actor.Role.ORGANIZER));

        assertThat(recordsOf(entry)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.ATTENDED);
                    assertThat(record.getChangedAt()).isEqualTo(DURING_EVENT);
                    assertThat(record.getActorId()).isEqualTo("ORG-02");
                    assertThat(record.getCause()).isNull();
                });
    }

    @Test
    void markingNoShowAddsOneRecordWithTheMarkingOrganizerAsActor() {
        Registration entry = registrationService.register(eventId, "S-0001");
        clock.setTo(DURING_EVENT);

        registrationService.markAttendance(entry.getId(), RegistrationStatus.NO_SHOW,
                new Actor("ORG-01", Actor.Role.ORGANIZER));

        assertThat(recordsOf(entry)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.NO_SHOW);
                    assertThat(record.getActorId()).isEqualTo("ORG-01");
                    assertThat(record.getCause()).isNull();
                });
    }

    /**
     * ADR-003 decision point 2: the attendance endpoint takes the actor from the login, not from the
     * request. ORG-02 logs in and marks; the record names ORG-02 (asked by Gökçe on PR #46).
     */
    @Test
    void attendanceMarkedThroughTheApiRecordsTheLoggedInOrganizerAsActor() throws Exception {
        Registration entry = registrationService.register(eventId, "S-0001");
        clock.setTo(DURING_EVENT);

        mvc.perform(post("/api/registrations/{id}/attendance", entry.getId())
                        .with(TestLogin.asOrganizer("ORG-02"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ATTENDED\"}"))
                .andExpect(status().isOk());

        assertThat(recordsOf(entry)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.ATTENDED);
                    assertThat(record.getActorId()).isEqualTo("ORG-02");
                });
    }

    // --- guards: a rejected request records nothing (pass before and after the change) ------------

    @Test
    void markingAttendanceBeforeTheStartAddsNoRecord() {
        Registration entry = registrationService.register(eventId, "S-0001");
        long before = storedRecords();

        assertThatThrownBy(() -> registrationService.markAttendance(entry.getId(), RegistrationStatus.ATTENDED,
                new Actor("ORG-01", Actor.Role.ORGANIZER)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("ATTENDANCE_CLOSED");

        assertThat(storedRecords()).isEqualTo(before);
    }

    @Test
    void cancellationByAnotherStudentAddsNoRecord() {
        Registration entry = registrationService.register(eventId, "S-0001");
        long before = storedRecords();

        assertThatThrownBy(() -> registrationService.cancel(entry.getId(),
                new Actor("S-0002", Actor.Role.STUDENT)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        assertThat(storedRecords()).isEqualTo(before);
    }

    @Test
    void duplicateRegistrationAddsNoRecord() {
        registrationService.register(eventId, "S-0001");
        long before = storedRecords();

        assertThatThrownBy(() -> registrationService.register(eventId, "S-0001"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("DUPLICATE_REGISTRATION");

        assertThat(storedRecords()).isEqualTo(before);
    }

    @Test
    void registrationAfterTheDeadlineAddsNoRecord() {
        clock.setTo(DEADLINE.plusSeconds(1));
        long before = storedRecords();

        assertThatThrownBy(() -> registrationService.register(eventId, "S-0001"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("REGISTRATION_CLOSED");

        assertThat(storedRecords()).isEqualTo(before);
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** Reads the stored rows, not objects in memory. */
    private List<StateChange> recordsOf(Registration entry) {
        entityManager.flush();
        entityManager.clear();
        return stateChanges.findByRegistrationId(entry.getId());
    }

    private long storedRecords() {
        entityManager.flush();
        entityManager.clear();
        return stateChanges.count();
    }
}
