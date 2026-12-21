package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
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

/**
 * EVR-28 / SR-13 for SR-16 (A22): a marked Waitlisted entry that takes a free extra place at once is a
 * promotion, so it adds WAITLISTED -> REGISTERED with the actor SYSTEM and the cause
 * "ROLE_HOLDER_MARKED by <organizer id>". SR-13 names the role-holder marking as one of the operations
 * that trigger a promotion. A marking that changes no state adds no record.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class StateChangeOnRoleHolderMarkingIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant MARKED_AT = NOW.plusSeconds(600);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    @BeforeEach
    void startClock() {
        clock.setTo(NOW);
    }

    /**
     * Main full, one extra place free: the marked entry becomes Registered in the extra place (SR-16).
     * ORG-02 is not the organizer of the event, so the cause must name the marking Organizer.
     */
    @Test
    void markingThatTakesAFreeExtraPlaceAddsOneSystemRecordWithTheMarkingAsCause() {
        UUID eventId = createEvent(1);
        registrationService.register(eventId, "S-0001");
        Registration waiting = registrationService.register(eventId, "S-0101");
        clock.setTo(MARKED_AT);

        Registration marked = registrationService.markRoleHolder(waiting.getId(), organizer("ORG-02"));

        assertThat(marked.getPlace()).isEqualTo(PlaceType.EXTRA);
        assertThat(recordsOf(waiting)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    assertThat(record.getChangedAt()).isEqualTo(MARKED_AT);
                    assertThat(record.getActorId()).isEqualTo(StateChange.SYSTEM);
                    assertThat(record.getCause()).isEqualTo("ROLE_HOLDER_MARKED by ORG-02");
                });
    }

    // --- guards: no state change, no record (pass at Red too) ------------------------------------

    /** Main and extra full: the marked entry stays Waitlisted (SR-16), so nothing is recorded. */
    @Test
    void markingThatLeavesTheEntryWaitlistedAddsNoRecord() {
        UUID eventId = createEvent(0);
        registrationService.register(eventId, "S-0001");
        Registration waiting = registrationService.register(eventId, "S-0101");
        long before = storedRecords();

        registrationService.markRoleHolder(waiting.getId(), organizer("ORG-01"));

        assertThat(storedRecords()).isEqualTo(before);
    }

    /** A marked Registered entry keeps its place (SR-16), so nothing is recorded. */
    @Test
    void markingARegisteredEntryAddsNoRecord() {
        UUID eventId = createEvent(1);
        Registration registered = registrationService.register(eventId, "S-0001");
        long before = storedRecords();

        registrationService.markRoleHolder(registered.getId(), organizer("ORG-01"));

        assertThat(storedRecords()).isEqualTo(before);
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** One main place and the given number of extra places. */
    private UUID createEvent(int extraCapacity) {
        return eventService.createEvent("Stage crew meeting", 1, extraCapacity,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
    }

    private static Actor organizer(String id) {
        return new Actor(id, Actor.Role.ORGANIZER);
    }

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
