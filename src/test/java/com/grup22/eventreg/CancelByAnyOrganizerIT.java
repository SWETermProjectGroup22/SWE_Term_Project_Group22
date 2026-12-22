package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-48 / SR-7 changed by CR-2: any Organizer can cancel a registration, not only the organizer of
 * the event (Change Log CR-2, client meeting #2, 13 Dec, G17: the direction team has the same standing).
 * Original criterion (EVR-21, US-5 AC3): the organizer of another event is rejected with FORBIDDEN.
 * AC1: ORG-02, who does not organize the event, cancels before the 3-hour limit: the entry is
 * Cancelled and the earliest Waitlisted entry is promoted (SR-8).
 * AC2: ORG-02 cancels in the last 3 hours before the start: accepted, because the limit for an
 * Organizer is the event start (SR-9 as changed by CR-3, EVR-63); the Waitlisted entry is promoted.
 * Guard: after the start ORG-02 is still rejected, now by SR-9 (CANCELLATION_CLOSED), not by SR-7.
 * AC3 (another student, the organizer's id with the Student role) is unchanged: CancelAuthorityIT.
 *
 * The event has capacity 1 and is organized by ORG-01, so S-0002 is Waitlisted.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class CancelByAnyOrganizerIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");

    private static final Actor ORGANIZER_OF_ANOTHER_EVENT = new Actor("ORG-02", Actor.Role.ORGANIZER);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired TestClock clock;

    private UUID eventId;
    private Registration registered;
    private Registration waitlisted;

    @BeforeEach
    void createFullEventOfOrg01WithOneRegisteredAndOneWaitlistedEntry() {
        clock.setTo(NOW);
        Event event = eventService.createEvent("Film night", 1, 0,
                Instant.parse("2026-12-20T18:00:00Z"), START, Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
        registered = registrationService.register(eventId, "S-0001");
        waitlisted = registrationService.register(eventId, "S-0002");
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    @Test
    void organizerOfAnotherEventCancelsBeforeTheLimitAndTheWaitlistedEntryIsPromoted() {
        clock.setTo(START.minus(Duration.ofHours(4)));

        assertThatCode(() -> registrationService.cancel(registered.getId(), ORGANIZER_OF_ANOTHER_EVENT))
                .doesNotThrowAnyException();

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    @Test
    void organizerOfAnotherEventCancelsInTheLastThreeHoursAndTheWaitlistedEntryIsPromoted() {
        clock.setTo(START.minus(Duration.ofHours(1)));

        assertThatCode(() -> registrationService.cancel(registered.getId(), ORGANIZER_OF_ANOTHER_EVENT))
                .doesNotThrowAnyException();

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    @Test
    void organizerOfAnotherEventAfterTheStartIsRejectedByTheTimeLimit() {
        clock.setTo(START.plusSeconds(1));

        assertThatThrownBy(() -> registrationService.cancel(registered.getId(), ORGANIZER_OF_ANOTHER_EVENT))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("CANCELLATION_CLOSED");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    private RegistrationStatus statusOf(Registration entry) {
        return registrationService.listForEvent(eventId).stream()
                .filter(r -> r.getId().equals(entry.getId()))
                .findFirst().orElseThrow()
                .getStatus();
    }
}
