package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-38 / SR-13, AC "same transaction": a state-change record is written in the transaction of the
 * change, so when the change is rolled back no record remains. Each operation runs in a transaction
 * that is marked rollback-only after the service call; the counts are read after it ended.
 *
 * No class-level @Transactional: the setup has to be committed, and the rolled-back transaction must
 * end before the database is read. The class removes its own rows afterwards.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class StateChangeRollbackIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant DURING_EVENT = Instant.parse("2026-12-21T19:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;

    private UUID eventId;

    @BeforeEach
    void createEventWithOneMainAndOneExtraPlace() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Rollback evening", 1, 1, Instant.parse("2026-12-20T18:00:00Z"),
                Instant.parse("2026-12-21T18:00:00Z"), Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
    }

    @AfterEach
    void removeOwnData() {
        clock.setTo(NOW);
        // The state-change records reference the entries, so they are removed first.
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", eventId);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(eventId));
        events.deleteById(eventId);
    }

    @Test
    void rolledBackRegistrationLeavesNoRecord() {
        // All records are counted: a record left behind would not be found through a rolled-back entry.
        long before = allRecords();

        rolledBack(() -> registrationService.register(eventId, "S-0001"));

        assertThat(entriesOfTheEvent()).isZero();
        assertThat(allRecords()).isEqualTo(before);
    }

    @Test
    void rolledBackCancellationWithPromotionLeavesNoRecord() {
        Registration first = registrationService.register(eventId, "S-0001");
        Registration waiting = registrationService.register(eventId, "S-0002");
        long before = recordsOfTheEvent();

        rolledBack(() -> registrationService.cancel(first.getId(), new Actor("S-0001", Actor.Role.STUDENT)));

        assertThat(statusOf(first)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waiting)).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(recordsOfTheEvent()).isEqualTo(before);
    }

    /** SR-17 (EVR-30): the opening, the promotion from the waiting list and its record are one transaction. */
    @Test
    void rolledBackOpeningOfTheExtraPlacesPromotesNobodyAndLeavesNoRecord() {
        Registration first = registrationService.register(eventId, "S-0001");
        Registration waiting = registrationService.register(eventId, "S-0002");
        assertThat(statusOf(waiting)).isEqualTo(RegistrationStatus.WAITLISTED);
        long before = recordsOfTheEvent();

        rolledBack(() -> {
            eventService.openExtraPlaces(eventId, new Actor("ORG-01", Actor.Role.ORGANIZER));
            // Without this check the test would also pass if the opening promoted nobody.
            assertThat(statusOf(waiting)).isEqualTo(RegistrationStatus.REGISTERED);
        });

        assertThat(eventService.getEvent(eventId).isExtraPlacesOpened()).isFalse();
        assertThat(statusOf(first)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waiting)).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(recordsOfTheEvent()).isEqualTo(before);
    }

    @Test
    void rolledBackAttendanceMarkingLeavesNoRecord() {
        Registration entry = registrationService.register(eventId, "S-0001");
        long before = recordsOfTheEvent();
        clock.setTo(DURING_EVENT);

        rolledBack(() -> registrationService.markAttendance(entry.getId(), RegistrationStatus.ATTENDED,
                new Actor("ORG-01", Actor.Role.ORGANIZER)));

        assertThat(statusOf(entry)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(recordsOfTheEvent()).isEqualTo(before);
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** Runs the operation in a transaction that is rolled back after the operation succeeded. */
    private void rolledBack(Runnable operation) {
        transaction.executeWithoutResult(status -> {
            operation.run();
            status.setRollbackOnly();
        });
    }

    private long entriesOfTheEvent() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM registration WHERE event_id = ?", Long.class, eventId);
    }

    private long allRecords() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM state_change", Long.class);
    }

    private long recordsOfTheEvent() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM state_change WHERE registration_id IN "
                + "(SELECT id FROM registration WHERE event_id = ?)", Long.class, eventId);
    }

    private RegistrationStatus statusOf(Registration entry) {
        return registrations.findById(entry.getId()).orElseThrow().getStatus();
    }
}
