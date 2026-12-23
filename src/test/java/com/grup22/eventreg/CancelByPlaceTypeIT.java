package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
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
 * EVR-30 / SR-8, SR-17 (CR-1 4/4), cycle 4: who gets the place that a cancellation frees, by place type.
 * Source: Decision Table - Place assignment (CR-1), section 2, rules C2 to C6 (client meeting #2, 13 Dec,
 * G3 to G6). C1 is covered by RoleHolderWaitingOrderIT.
 *
 * Every event starts with one main place and one extra place, both taken: the extra place by a marked
 * role-holder (SR-16, R2), so the extra places do not have to be opened for it.
 *
 * EVR-78: C3, C4 and C5 also check the state-change records of the promotion (SR-13, A22).
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class CancelByPlaceTypeIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Actor ORGANIZER = new Actor("ORG-01", Actor.Role.ORGANIZER);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;

    private UUID eventId;
    private UUID inMainPlace;
    private UUID inExtraPlace;

    @BeforeEach
    void createEventWithMainAndExtraPlaceTaken() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Leadership workshop", 1, 1,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        inMainPlace = registrationService.register(eventId, "S-0001").getId();
        inExtraPlace = registrationService.register(eventId, "S-0002").getId();
        registrationService.markRoleHolder(inExtraPlace, ORGANIZER);
        assertStored(inExtraPlace, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- C5: extra place freed, no role-holder waiting, extra places not opened --------------------

    /** C5: the freed extra place stays free; the unmarked entry keeps waiting. */
    @Test
    void freedExtraPlaceStaysFreeWhenTheExtraPlacesAreNotOpened() {
        UUID waiting = registerAt("S-0101", 1);

        cancel(inExtraPlace);

        assertStored(inExtraPlace, RegistrationStatus.CANCELLED, PlaceType.EXTRA);
        assertStored(waiting, RegistrationStatus.WAITLISTED, null);
        assertThat(registrations.waitingListPosition(waiting)).isEqualTo(1);
        assertCounts(1, 0, 1);
        assertThat(promotionsOf(waiting)).isEmpty();
    }

    /** C5, then R2: the place that stayed free is still there for an entry that is marked afterwards. */
    @Test
    void extraPlaceThatStayedFreeGoesToAnEntryMarkedAfterwards() {
        UUID unmarked = registerAt("S-0101", 1);
        UUID markedLater = registerAt("S-0102", 2);

        cancel(inExtraPlace);
        registrationService.markRoleHolder(markedLater, ORGANIZER);

        assertStored(markedLater, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(unmarked, RegistrationStatus.WAITLISTED, null);
        assertCounts(1, 1, 1);
    }

    // --- guards: expected to pass at Red too --------------------------------------------------------

    /** C3: a waiting role-holder gets the freed extra place without an opening, before an earlier unmarked entry. */
    @Test
    void freedExtraPlaceGoesToTheWaitingRoleHolderWithoutAnOpening() {
        UUID unmarked = registerAt("S-0101", 1);
        UUID roleHolder = registerAt("S-0102", 2);
        registrationService.markRoleHolder(roleHolder, ORGANIZER);
        assertStored(roleHolder, RegistrationStatus.WAITLISTED, null);

        cancel(inExtraPlace);

        assertStored(roleHolder, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(unmarked, RegistrationStatus.WAITLISTED, null);
        assertCounts(1, 1, 1);
        assertPromotedByTheCancellation(roleHolder);
        assertThat(promotionsOf(unmarked)).isEmpty();
    }

    /** C4: after the opening, the first waiting entry gets the freed extra place, also when it is unmarked. */
    @Test
    void freedExtraPlaceGoesToTheFirstWaitingEntryAfterTheOpening() {
        UUID first = registerAt("S-0101", 1);
        UUID second = registerAt("S-0102", 2);
        eventService.openExtraPlaces(eventId, ORGANIZER);
        assertStored(first, RegistrationStatus.WAITLISTED, null);

        cancel(inExtraPlace);

        assertStored(first, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        assertStored(second, RegistrationStatus.WAITLISTED, null);
        assertCounts(1, 1, 1);
        assertPromotedByTheCancellation(first);
        assertThat(promotionsOf(second)).isEmpty();
    }

    /** C2: a freed main place goes to an unmarked entry, although the extra places are not opened. */
    @Test
    void freedMainPlaceGoesToTheFirstWaitingEntryWithoutAnOpening() {
        UUID waiting = registerAt("S-0101", 1);

        cancel(inMainPlace);

        assertStored(waiting, RegistrationStatus.REGISTERED, PlaceType.MAIN);
        assertCounts(1, 1, 0);
    }

    /** C6: nobody is waiting, so the freed extra place stays free. */
    @Test
    void freedExtraPlaceStaysFreeWhenNobodyIsWaiting() {
        cancel(inExtraPlace);

        assertStored(inExtraPlace, RegistrationStatus.CANCELLED, PlaceType.EXTRA);
        assertCounts(1, 0, 0);
    }

    // --- helpers -------------------------------------------------------------------------------------

    private UUID registerAt(String studentId, int minutesLater) {
        clock.setTo(NOW.plusSeconds(60L * minutesLater));
        UUID id = registrationService.register(eventId, studentId).getId();
        assertStored(id, RegistrationStatus.WAITLISTED, null);
        return id;
    }

    private void cancel(UUID registrationId) {
        registrationService.cancel(registrationId, ORGANIZER);
    }

    /** Flush and clear, so the entry is read from the database. */
    private void assertStored(UUID registrationId, RegistrationStatus status, PlaceType place) {
        entityManager.flush();
        entityManager.clear();
        Registration entry = registrations.findById(registrationId).orElseThrow();
        assertThat(entry.getStatus()).isEqualTo(status);
        assertThat(entry.getPlace()).isEqualTo(place);
    }

    /** SR-13, A22: one promotion record, made by the system, with the cancellation and its actor as the cause. */
    private void assertPromotedByTheCancellation(UUID registrationId) {
        assertThat(promotionsOf(registrationId)).singleElement().satisfies(record -> {
            assertThat(record.getActorId()).isEqualTo(StateChange.SYSTEM);
            assertThat(record.getCause()).isEqualTo("CANCELLATION by ORG-01");
        });
    }

    /** The records of a change from Waitlisted to Registered (the first record of an entry has no previous state). */
    private List<StateChange> promotionsOf(UUID registrationId) {
        return stateChanges.findByRegistrationId(registrationId).stream()
                .filter(record -> record.getPreviousStatus() == RegistrationStatus.WAITLISTED
                        && record.getNewStatus() == RegistrationStatus.REGISTERED)
                .toList();
    }

    private void assertCounts(long main, long extra, long waitlisted) {
        entityManager.flush();
        assertThat(registrations.countByEventIdAndStatusAndPlace(
                eventId, RegistrationStatus.REGISTERED, PlaceType.MAIN)).isEqualTo(main);
        assertThat(registrations.countByEventIdAndStatusAndPlace(
                eventId, RegistrationStatus.REGISTERED, PlaceType.EXTRA)).isEqualTo(extra);
        assertThat(registrations.countByEventIdAndStatus(
                eventId, RegistrationStatus.WAITLISTED)).isEqualTo(waitlisted);
    }
}
