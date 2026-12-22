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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-34 AC4 / SR-3, ADR-002 decision point 2: the unique constraint on (event_id, student_id)
 * (migration V3) is the database guard behind the service check. A second entry for the same
 * student and event that is written directly to the database, past the service, is rejected by
 * PostgreSQL, and the stored entry does not change. Integration test of an existing rule, not a TDD cycle.
 *
 * No class-level @Transactional: the stored entry has to be committed before the direct insert,
 * and after a rejected statement PostgreSQL aborts the transaction it ran in, so the check reads
 * the database in a new one. The class removes its own rows afterwards.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class UniqueEntryConstraintIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final String CONSTRAINT = "uq_registration_event_student";

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    private UUID eventId;

    @BeforeEach
    void createEvent() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Constraint evening", 5, 0, Instant.parse("2026-12-20T18:00:00Z"),
                Instant.parse("2026-12-21T18:00:00Z"), Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
    }

    @AfterEach
    void removeOwnData() {
        clock.setTo(NOW);
        // The state-change records reference the entries, so they are removed first.
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", eventId);
        jdbc.update("DELETE FROM registration WHERE event_id = ?", eventId);
        events.deleteById(eventId);
    }

    @Test
    void secondEntryWrittenDirectlyToTheDatabaseIsRejectedAndTheStoredEntryIsUnchanged() {
        Registration stored = registrationService.register(eventId, "S-0001");

        assertThatThrownBy(() -> insertEntryDirectly("S-0001", "WAITLISTED", null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().hasMessageContaining(CONSTRAINT);

        assertThat(entriesOfTheEvent()).isEqualTo(1);
        Registration afterwards = registrations.findById(stored.getId()).orElseThrow();
        assertThat(afterwards.getStudentId()).isEqualTo("S-0001");
        assertThat(afterwards.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(afterwards.getRequestedAt()).isEqualTo(stored.getRequestedAt());
    }

    @Test
    void secondEntryForAStudentWhoseEntryWasCancelledIsAlsoRejected() {
        // A5 (SR-3): no new registration after a cancellation. Rule kept after the client meeting of
        // 13 Dec (G13, not contradicted), so no longer an open assumption. The constraint holds for any status.
        Registration stored = registrationService.register(eventId, "S-0001");
        registrationService.cancel(stored.getId(), new Actor("S-0001", Actor.Role.STUDENT));

        assertThatThrownBy(() -> insertEntryDirectly("S-0001", "REGISTERED", "MAIN"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().hasMessageContaining(CONSTRAINT);

        assertThat(entriesOfTheEvent()).isEqualTo(1);
        assertThat(registrations.findById(stored.getId()).orElseThrow().getStatus())
                .isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void entryOfAnotherStudentWrittenDirectlyIsAccepted() {
        // Guard: the rejection above comes from the (event, student) pair, not from the insert itself.
        registrationService.register(eventId, "S-0001");

        insertEntryDirectly("S-0002", "REGISTERED", "MAIN");

        assertThat(entriesOfTheEvent()).isEqualTo(2);
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** Writes an entry past the service: no service check, no event lock, only the database rules. */
    private void insertEntryDirectly(String studentId, String status, String place) {
        jdbc.update("INSERT INTO registration (id, event_id, student_id, status, requested_at, place) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), eventId, studentId, status, Timestamp.from(NOW), place);
    }

    private long entriesOfTheEvent() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM registration WHERE event_id = ?", Long.class, eventId);
    }
}
