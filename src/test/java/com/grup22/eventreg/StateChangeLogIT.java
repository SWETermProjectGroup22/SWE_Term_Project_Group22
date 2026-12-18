package com.grup22.eventreg;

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
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-38 / SR-13 (A22): every change of an entry's state is recorded with the previous state, the new
 * state, the time from the clock and the actor; the cause is empty except for a promotion. A rejected
 * request records nothing.
 *
 * Cycle 1 (this class so far): a registration adds exactly one record, null -> REGISTERED or
 * null -> WAITLISTED, with the student as actor (the studentId of the request until EVR-36).
 * Cycle 2 adds cancellation and promotion, cycle 3 attendance.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class StateChangeLogIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;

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

    // --- guards: a rejected request records nothing (pass before and after the change) ------------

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
