package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-30 / SR-17 (CR-1 4/4), cycle 2: a later request from an unmarked student takes a free extra
 * place after the extra places are opened (decision table R3).
 * Source: client meeting #2 (13 Dec, G6); "Decision Table - Place assignment (CR-1)", rules R1, R3-R5.
 *
 * Not in this cycle: filling the free extra places from the waiting list when they are opened, and
 * C1-C6. No entry is waiting here when the extra places are opened.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class RegisterInOpenedExtraPlacesIT {

    private static final Actor ORGANIZER = new Actor("ORG-01", Actor.Role.ORGANIZER);
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final int CAPACITY = 2;
    private static final int EXTRA_CAPACITY = 2;

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;

    private UUID eventId;

    @BeforeEach
    void createEventWithTwoMainAndTwoExtraPlaces() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Leadership workshop", CAPACITY, EXTRA_CAPACITY,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- R3 ------------------------------------------------------------------------------------

    /** R3: no main place is free, the extra places are opened and one is free. */
    @Test
    void unmarkedRequestTakesAFreeExtraPlaceAfterOpening() {
        fillMainPlaces();
        eventService.openExtraPlaces(eventId, ORGANIZER);

        UUID entry = registrationService.register(eventId, "S-0101").getId();

        assertStored(entry, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertThat(stored(entry).isRoleHolder()).isFalse();
        assertCounts(CAPACITY, 1, 0);
    }

    /** Boundary R3 / R5: the last extra place is taken, the next request is waitlisted. */
    @Test
    void requestAfterTheLastExtraPlaceIsWaitlisted() {
        fillMainPlaces();
        eventService.openExtraPlaces(eventId, ORGANIZER);

        registrationService.register(eventId, "S-0101");
        UUID last = registrationService.register(eventId, "S-0102").getId();
        UUID next = registrationService.register(eventId, "S-0103").getId();

        assertStored(last, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(next, RegistrationStatus.WAITLISTED, null);
        assertCounts(CAPACITY, EXTRA_CAPACITY, 1);
    }

    // --- guards: pass at Red too ---------------------------------------------------------------

    /** R4: a free extra place is not given to an unmarked student while the extra places are not opened. */
    @Test
    void unmarkedRequestIsWaitlistedWhileTheExtraPlacesAreNotOpened() {
        fillMainPlaces();

        UUID entry = registrationService.register(eventId, "S-0101").getId();

        assertStored(entry, RegistrationStatus.WAITLISTED, null);
        assertCounts(CAPACITY, 0, 1);
    }

    /** R1: a free main place is taken first, also when the extra places are opened. */
    @Test
    void freeMainPlaceIsTakenBeforeAnOpenedExtraPlace() {
        registrationService.register(eventId, "S-0001");
        eventService.openExtraPlaces(eventId, ORGANIZER);

        UUID lastMain = registrationService.register(eventId, "S-0002").getId();

        assertStored(lastMain, RegistrationStatus.REGISTERED, PlaceType.MAIN);
        assertCounts(CAPACITY, 0, 0);
    }

    // --- helpers -------------------------------------------------------------------------------

    private void fillMainPlaces() {
        for (int i = 1; i <= CAPACITY; i++) {
            registrationService.register(eventId, "S-000" + i);
        }
    }

    /** Flush and clear, so the entry is read from the database. */
    private Registration stored(UUID registrationId) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(registrationId).orElseThrow();
    }

    private void assertStored(UUID registrationId, RegistrationStatus status, PlaceType place) {
        Registration entry = stored(registrationId);
        assertThat(entry.getStatus()).isEqualTo(status);
        assertThat(entry.getPlace()).isEqualTo(place);
    }

    private void assertCounts(long main, long extra, long waitlisted) {
        assertThat(registrations.countByEventIdAndStatusAndPlace(
                eventId, RegistrationStatus.REGISTERED, PlaceType.MAIN)).isEqualTo(main);
        assertThat(registrations.countByEventIdAndStatusAndPlace(
                eventId, RegistrationStatus.REGISTERED, PlaceType.EXTRA)).isEqualTo(extra);
        assertThat(registrations.countByEventIdAndStatus(
                eventId, RegistrationStatus.WAITLISTED)).isEqualTo(waitlisted);
    }
}
