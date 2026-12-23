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
 * EVR-30 / SR-17 (CR-1 4/4), cycle 3: when the extra places are opened, the free extra places are
 * filled from the waiting list in SR-6 order.
 * Source: client meeting #2 (13 Dec, G6); SR-17 in the acceptance criteria of EVR-30.
 *
 * Tested in other classes: role-holders first on the waiting list (RoleHolderWaitingOrderIT), the
 * state-change records of these promotions (SR-13, StateChangeOnOpeningIT) and C3-C5 (CancelByPlaceTypeIT).
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class FillExtraPlacesOnOpeningIT {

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
    void createEventWithFullMainPlaces() {
        clock.setTo(NOW);
        eventId = newEventWithFullMainPlaces("Leadership workshop");
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- filling on opening --------------------------------------------------------------------

    /**
     * Two free extra places, three waiting entries: the two earliest request times get the places.
     * The entry handled first has the latest request time, so handling order would give another result.
     */
    @Test
    void openingGivesTheFreeExtraPlacesToTheEarliestWaitingEntries() {
        UUID third = registerAt(eventId, "S-0101", 3);
        UUID first = registerAt(eventId, "S-0102", 1);
        UUID second = registerAt(eventId, "S-0103", 2);

        eventService.openExtraPlaces(eventId, ORGANIZER);

        assertStored(first, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(second, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(third, RegistrationStatus.WAITLISTED, null);
        assertThat(registrations.waitingListPosition(third)).isEqualTo(1);
        assertCounts(eventId, CAPACITY, EXTRA_CAPACITY, 1);
    }

    /** Fewer waiting entries than free extra places: the rest stays free for a later request (R3). */
    @Test
    void extraPlaceLeftAfterTheWaitingListIsEmptyGoesToALaterRequest() {
        UUID waiting = registerAt(eventId, "S-0101", 1);

        eventService.openExtraPlaces(eventId, ORGANIZER);

        assertStored(waiting, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertCounts(eventId, CAPACITY, 1, 0);

        UUID later = registerAt(eventId, "S-0102", 2);

        assertStored(later, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertCounts(eventId, CAPACITY, EXTRA_CAPACITY, 0);
    }

    /** A request after the opening does not overtake the entries that were already waiting. */
    @Test
    void laterRequestDoesNotOvertakeTheWaitingList() {
        UUID first = registerAt(eventId, "S-0101", 1);
        UUID second = registerAt(eventId, "S-0102", 2);

        eventService.openExtraPlaces(eventId, ORGANIZER);
        UUID later = registerAt(eventId, "S-0103", 3);

        assertStored(first, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(second, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(later, RegistrationStatus.WAITLISTED, null);
        assertCounts(eventId, CAPACITY, EXTRA_CAPACITY, 1);
    }

    /**
     * Boundary: one of the two extra places is already used, so only one entry is promoted. The used
     * place is stored directly, because taking it by marking a role-holder (SR-16, EVR-28) is not here yet.
     */
    @Test
    void openingFillsOnlyTheExtraPlacesThatAreStillFree() {
        UUID inExtraPlace = registrations.save(new Registration(eventId, "S-0201",
                RegistrationStatus.REGISTERED, PlaceType.EXTRA, NOW)).getId();
        UUID first = registerAt(eventId, "S-0101", 1);
        UUID second = registerAt(eventId, "S-0102", 2);

        eventService.openExtraPlaces(eventId, ORGANIZER);

        assertStored(inExtraPlace, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(first, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(second, RegistrationStatus.WAITLISTED, null);
        assertCounts(eventId, CAPACITY, EXTRA_CAPACITY, 1);
    }

    // --- guards: pass at Red too ---------------------------------------------------------------

    @Test
    void openingWithoutWaitingEntriesLeavesTheExtraPlacesFree() {
        eventService.openExtraPlaces(eventId, ORGANIZER);

        assertCounts(eventId, CAPACITY, 0, 0);
    }

    /** Only the waiting list of the opened event is used. */
    @Test
    void waitingEntryOfAnotherEventStaysWaitlisted() {
        UUID otherEvent = newEventWithFullMainPlaces("Poetry evening");
        UUID waitingElsewhere = registerAt(otherEvent, "S-0101", 1);

        eventService.openExtraPlaces(eventId, ORGANIZER);

        assertStored(waitingElsewhere, RegistrationStatus.WAITLISTED, null);
        assertCounts(otherEvent, CAPACITY, 0, 1);
    }

    // --- helpers -------------------------------------------------------------------------------

    private UUID newEventWithFullMainPlaces(String title) {
        UUID event = eventService.createEvent(title, CAPACITY, EXTRA_CAPACITY,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        for (int i = 1; i <= CAPACITY; i++) {
            registrationService.register(event, "S-000" + i);
        }
        return event;
    }

    private UUID registerAt(UUID event, String studentId, int minutesLater) {
        clock.setTo(NOW.plusSeconds(60L * minutesLater));
        return registrationService.register(event, studentId).getId();
    }

    /** Flush and clear, so the entry is read from the database. */
    private void assertStored(UUID registrationId, RegistrationStatus status, PlaceType place) {
        entityManager.flush();
        entityManager.clear();
        Registration entry = registrations.findById(registrationId).orElseThrow();
        assertThat(entry.getStatus()).isEqualTo(status);
        assertThat(entry.getPlace()).isEqualTo(place);
    }

    private void assertCounts(UUID event, long main, long extra, long waitlisted) {
        assertThat(registrations.countByEventIdAndStatusAndPlace(
                event, RegistrationStatus.REGISTERED, PlaceType.MAIN)).isEqualTo(main);
        assertThat(registrations.countByEventIdAndStatusAndPlace(
                event, RegistrationStatus.REGISTERED, PlaceType.EXTRA)).isEqualTo(extra);
        assertThat(registrations.countByEventIdAndStatus(
                event, RegistrationStatus.WAITLISTED)).isEqualTo(waitlisted);
    }
}
