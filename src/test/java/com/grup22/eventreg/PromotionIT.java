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
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-49 / SR-8: when a Registered entry is cancelled, the system shall promote the earliest
 * eligible Waitlisted entry in the same transaction.
 * Acceptance criteria (US-4 AC2):
 * 1. Given a full event with a non-empty waiting list, when a Registered entry is cancelled, then the
 *    earliest Waitlisted entry (requested_at, then request_seq) becomes Registered in the same
 *    transaction, and the positions of the remaining Waitlisted entries move up by one.
 * 2. Given a full event with an empty waiting list, when a Registered entry is cancelled, then nobody
 *    is promoted and the Registered count decreases by one.
 * 3. Given a Waitlisted entry, when it is cancelled, then nobody is promoted and the entries behind it
 *    move up by one.
 * Card split reason (ADR-002 decision point 2): a second cancel of the same entry is rejected (SR-11),
 * so it cannot promote a second entry.
 * The events here have no extra places and no role-holders, so "eligible" means Waitlisted. Role-holders
 * first (CR-1) is tested in RoleHolderWaitingOrderIT, a freed extra place in CancelByPlaceTypeIT.
 * All cancellations happen days before the event start, so the SR-9 time limit (EVR-23, A23) does not
 * apply in these tests.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class PromotionIT {

    private static final Instant TEST_START = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired EntityManager entityManager;
    @Autowired TestClock clock;

    private UUID eventId;
    private Registration first;
    private Registration second;

    @BeforeEach
    void createFullEventWithCapacityTwo() {
        clock.setTo(TEST_START);
        Event event = eventService.createEvent("Photography walk", 2, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
        first = registrationService.register(eventId, "S-0001");
        second = registrationService.register(eventId, "S-0002");
    }

    @AfterEach
    void resetClock() {
        // The TestClock bean is shared by all tests: leave it as we found it (lesson of PR #9).
        clock.setTo(TEST_START);
    }

    // --- AC1: cancelling a Registered entry promotes the earliest Waitlisted entry ----------------

    @Test
    void cancellingARegisteredEntryPromotesTheEarliestWaitlistedEntry() {
        Registration third = registerOneMinuteLater("S-0003");
        Registration fourth = registerOneMinuteLater("S-0004");
        Registration fifth = registerOneMinuteLater("S-0005");

        registrationService.cancel(first.getId(), student("S-0001"));

        assertThat(statusOf(first.getId())).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(third.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(2);
        assertThat(countWithStatus(RegistrationStatus.WAITLISTED)).isEqualTo(2);
        // The remaining Waitlisted entries move up by one.
        assertThat(registrationService.waitingListPosition(fourth.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(fifth.getId())).isEqualTo(2);
    }

    /**
     * ADR-005 point 4 (EVR-27 on main): the promoted entry takes the place the cancelled entry freed.
     * This event has no extra places, so that is always a main place and the main places stay full.
     */
    @Test
    void promotedEntryTakesTheMainPlaceThatWasFreed() {
        Registration third = registerOneMinuteLater("S-0003");

        registrationService.cancel(first.getId(), student("S-0001"));

        assertThat(placeOf(third.getId())).isEqualTo(PlaceType.MAIN);
        assertThat(registrations.countByEventIdAndStatusAndPlace(
                eventId, RegistrationStatus.REGISTERED, PlaceType.MAIN)).isEqualTo(2);
    }

    @Test
    void organizerCancellationAlsoPromotesTheEarliestWaitlistedEntry() {
        Registration third = registerOneMinuteLater("S-0003");

        registrationService.cancel(second.getId(), new Actor("ORG-01", Actor.Role.ORGANIZER));

        assertThat(statusOf(second.getId())).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(third.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(2);
    }

    /** "Earliest" is the earliest request time, not the entry stored first (same order as SR-6). */
    @Test
    void earliestRequestTimeIsPromotedEvenWhenItWasHandledLater() {
        clock.setTo(TEST_START.plus(Duration.ofMinutes(5)));
        Registration laterRequest = registrationService.register(eventId, "S-0003");
        clock.setTo(TEST_START.plus(Duration.ofMinutes(1)));
        Registration earlierRequest = registrationService.register(eventId, "S-0004");

        registrationService.cancel(first.getId(), student("S-0001"));

        assertThat(statusOf(earlierRequest.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(laterRequest.getId())).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    /** Same request time: the entry handled first is promoted (request_seq, A9). */
    @Test
    void withTheSameRequestTimeTheEntryHandledFirstIsPromoted() {
        // The clock does not move: both requests have the same request time.
        Registration handledFirst = registrationService.register(eventId, "S-0003");
        Registration handledSecond = registrationService.register(eventId, "S-0004");

        registrationService.cancel(first.getId(), student("S-0001"));

        assertThat(statusOf(handledFirst.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(handledSecond.getId())).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    // --- Card split reason: a second cancel of the same entry cannot promote again ----------------

    @Test
    void secondCancelOfTheSameEntryIsRejectedAndPromotesNobodyElse() {
        Registration third = registerOneMinuteLater("S-0003");
        Registration fourth = registerOneMinuteLater("S-0004");
        registrationService.cancel(first.getId(), student("S-0001"));

        assertThatThrownBy(() -> registrationService.cancel(first.getId(), student("S-0001")))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(third.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(fourth.getId())).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(2);
    }

    /** SR-7 + SR-14: a rejected cancellation changes nothing, so nobody is promoted (review of PR #36). */
    @Test
    void cancelByAnotherStudentIsRejectedAndPromotesNobody() {
        Registration third = registerOneMinuteLater("S-0003");

        assertThatThrownBy(() -> registrationService.cancel(first.getId(), student("S-0002")))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        assertThat(statusOf(first.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(third.getId())).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(2);
        assertThat(countWithStatus(RegistrationStatus.WAITLISTED)).isEqualTo(1);
    }

    // --- AC2: empty waiting list -------------------------------------------------------------------

    @Test
    void cancellingWithAnEmptyWaitingListPromotesNobody() {
        registrationService.cancel(first.getId(), student("S-0001"));

        assertThat(statusOf(first.getId())).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(second.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(1);
        assertThat(countWithStatus(RegistrationStatus.WAITLISTED)).isZero();

        // The freed place can be used: the next request takes it as a main place (review of PR #36).
        Registration next = registerOneMinuteLater("S-0003");
        assertThat(statusOf(next.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(placeOf(next.getId())).isEqualTo(PlaceType.MAIN);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(2);
    }

    // --- AC3: cancelling a Waitlisted entry ----------------------------------------------------------

    @Test
    void cancellingAWaitlistedEntryPromotesNobodyAndTheEntriesBehindItMoveUp() {
        Registration third = registerOneMinuteLater("S-0003");
        Registration fourth = registerOneMinuteLater("S-0004");
        Registration fifth = registerOneMinuteLater("S-0005");

        registrationService.cancel(third.getId(), student("S-0003"));

        assertThat(statusOf(third.getId())).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(first.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(second.getId())).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(fourth.getId())).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(2);
        assertThat(registrationService.waitingListPosition(fourth.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(fifth.getId())).isEqualTo(2);
    }

    // --- helpers ---------------------------------------------------------------------------------------

    private Registration registerOneMinuteLater(String studentId) {
        clock.advance(Duration.ofMinutes(1));
        return registrationService.register(eventId, studentId);
    }

    private static Actor student(String id) {
        return new Actor(id, Actor.Role.STUDENT);
    }

    /** Reads the stored row, not the object in memory (review of PR #23). */
    private RegistrationStatus statusOf(UUID registrationId) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(registrationId).orElseThrow().getStatus();
    }

    private PlaceType placeOf(UUID registrationId) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(registrationId).orElseThrow().getPlace();
    }

    private long countWithStatus(RegistrationStatus status) {
        entityManager.flush();
        entityManager.clear();
        return registrationService.listForEvent(eventId).stream()
                .filter(r -> r.getStatus() == status)
                .count();
    }
}
