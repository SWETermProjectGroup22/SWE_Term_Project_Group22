package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-29 / SR-6 changed by CR-1 (CR-1 part 3 of 4): on the waiting list, entries marked as
 * role-holders come first; each group keeps request-time order.
 * Original criterion (EVR-22): Waitlisted entries in request-time order.
 * Approved change: role-holders first, each group in request-time order (client meeting #2,
 * 13 Dec, G5; Requirement Change Log CR-1).
 * AC1: an unmarked earlier entry and a marked later entry are listed marked first.
 * AC2: two marked entries keep request-time order between them.
 * Cycle 2: a promotion after a cancellation (SR-8) takes the same order, so the next promoted entry is
 * always the one listed first (decision table rules C1 and C2 for a freed main place).
 * Cycle 3 (review of PR #38): the event's registration list shows the Waitlisted entries in the same
 * order, so "listed first" holds for the list as well as for the position.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class RoleHolderWaitingOrderIT {

    private static final Instant TEST_START = Instant.parse("2026-12-10T09:00:00Z");
    private static final Actor ORGANIZER = new Actor("ORG-01", Actor.Role.ORGANIZER);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired TestClock clock;

    private UUID eventId;
    private Registration first;

    @BeforeEach
    void createFullEventWithCapacityTwo() {
        clock.setTo(TEST_START);
        Event event = eventService.createEvent("Acoustic workshop", 2, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
        first = registrationService.register(eventId, "S-0001");
        registrationService.register(eventId, "S-0002");
    }

    @AfterEach
    void resetClock() {
        // The TestClock bean is shared by all tests: leave it as we found it (lesson of PR #9).
        clock.setTo(TEST_START);
    }

    /** AC1: the marked entry requested later is first; the unmarked entry requested earlier moves to second. */
    @Test
    void aMarkedLaterEntryIsListedBeforeAnUnmarkedEarlierEntry() {
        clock.advance(Duration.ofMinutes(1));
        Registration unmarkedEarlier = registrationService.register(eventId, "S-0003");
        clock.advance(Duration.ofMinutes(1));
        Registration markedLater = registrationService.register(eventId, "S-0004");

        registrationService.markRoleHolder(markedLater.getId(), ORGANIZER);

        assertThat(registrationService.waitingListPosition(markedLater.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(unmarkedEarlier.getId())).isEqualTo(2);
        // The order changes, the entries do not: both stay on the waiting list.
        assertThat(unmarkedEarlier.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(markedLater.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    /** AC2: two marked entries keep request-time order between them, and both come before the unmarked one. */
    @Test
    void twoMarkedEntriesKeepRequestTimeOrderBetweenThem() {
        clock.advance(Duration.ofMinutes(1));
        Registration unmarked = registrationService.register(eventId, "S-0003");
        clock.advance(Duration.ofMinutes(1));
        Registration markedFirst = registrationService.register(eventId, "S-0004");
        clock.advance(Duration.ofMinutes(1));
        Registration markedSecond = registrationService.register(eventId, "S-0005");

        // Marked in the opposite order of their requests: the request time decides, not the marking time.
        registrationService.markRoleHolder(markedSecond.getId(), ORGANIZER);
        registrationService.markRoleHolder(markedFirst.getId(), ORGANIZER);

        assertThat(registrationService.waitingListPosition(markedFirst.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(markedSecond.getId())).isEqualTo(2);
        assertThat(registrationService.waitingListPosition(unmarked.getId())).isEqualTo(3);
    }

    // --- Cycle 2: the promotion (SR-8) takes the same order ----------------------------------------

    /** C1: a freed main place goes to the role-holder, although the unmarked entry was requested earlier. */
    @Test
    void cancellationPromotesAMarkedLaterEntryBeforeAnUnmarkedEarlierEntry() {
        clock.advance(Duration.ofMinutes(1));
        Registration unmarkedEarlier = registrationService.register(eventId, "S-0003");
        clock.advance(Duration.ofMinutes(1));
        Registration markedLater = registrationService.register(eventId, "S-0004");
        registrationService.markRoleHolder(markedLater.getId(), ORGANIZER);

        registrationService.cancel(first.getId(), ORGANIZER);

        assertThat(markedLater.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(unmarkedEarlier.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(registrationService.waitingListPosition(unmarkedEarlier.getId())).isEqualTo(1);
    }

    /** Between two role-holders the request time decides, not the marking time. */
    @Test
    void cancellationPromotesTheEarlierRequestedOfTwoMarkedEntries() {
        clock.advance(Duration.ofMinutes(1));
        Registration unmarked = registrationService.register(eventId, "S-0003");
        clock.advance(Duration.ofMinutes(1));
        Registration markedFirst = registrationService.register(eventId, "S-0004");
        clock.advance(Duration.ofMinutes(1));
        Registration markedSecond = registrationService.register(eventId, "S-0005");
        registrationService.markRoleHolder(markedSecond.getId(), ORGANIZER);
        registrationService.markRoleHolder(markedFirst.getId(), ORGANIZER);

        registrationService.cancel(first.getId(), ORGANIZER);

        assertThat(markedFirst.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(markedSecond.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(unmarked.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(registrationService.waitingListPosition(markedSecond.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(unmarked.getId())).isEqualTo(2);
    }

    // --- Cycle 3: the registration list (GET /api/events/{eventId}/registrations) takes the same order -

    /** AC1 on the list: the marked entry requested later is listed before the unmarked entry requested earlier. */
    @Test
    void theRegistrationListShowsAMarkedLaterEntryBeforeAnUnmarkedEarlierEntry() {
        clock.advance(Duration.ofMinutes(1));
        Registration unmarkedEarlier = registrationService.register(eventId, "S-0003");
        clock.advance(Duration.ofMinutes(1));
        Registration markedLater = registrationService.register(eventId, "S-0004");
        registrationService.markRoleHolder(markedLater.getId(), ORGANIZER);

        assertThat(waitlistedInListOrder())
                .containsExactly(markedLater.getId(), unmarkedEarlier.getId());
    }

    /** AC2 on the list: two marked entries keep request-time order between them, before the unmarked one. */
    @Test
    void theRegistrationListKeepsRequestTimeOrderBetweenTwoMarkedEntries() {
        clock.advance(Duration.ofMinutes(1));
        Registration unmarked = registrationService.register(eventId, "S-0003");
        clock.advance(Duration.ofMinutes(1));
        Registration markedFirst = registrationService.register(eventId, "S-0004");
        clock.advance(Duration.ofMinutes(1));
        Registration markedSecond = registrationService.register(eventId, "S-0005");
        registrationService.markRoleHolder(markedSecond.getId(), ORGANIZER);
        registrationService.markRoleHolder(markedFirst.getId(), ORGANIZER);

        assertThat(waitlistedInListOrder())
                .containsExactly(markedFirst.getId(), markedSecond.getId(), unmarked.getId());
    }

    /** The Waitlisted entries of the event's registration list, in the order the list returns them. */
    private List<UUID> waitlistedInListOrder() {
        return registrationService.listForEvent(eventId).stream()
                .filter(r -> r.getStatus() == RegistrationStatus.WAITLISTED)
                .map(Registration::getId)
                .toList();
    }
}
