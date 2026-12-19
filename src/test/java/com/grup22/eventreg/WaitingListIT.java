package com.grup22.eventreg;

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
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * EVR-22 / SR-6: when an event is full, a valid request creates a Waitlisted entry with its
 * position in order of request time.
 * Acceptance criterion (US-4 AC1): given a full event, when a valid request arrives, then a
 * Waitlisted entry is created with its position in order of request time; requests with the same
 * request time keep the order in which they were handled (A9, ADR-002 decision point 3).
 * Decision of 13 Dec (Melisa + Yaren, on EVR-22): the position is computed, not stored.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class WaitingListIT {

    private static final Instant TEST_START = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired TestClock clock;

    private UUID eventId;

    @BeforeEach
    void createFullEventWithCapacityTwo() {
        clock.setTo(TEST_START);
        Event event = eventService.createEvent("Acoustic workshop", 2, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
        registrationService.register(eventId, "S-0001");
        registrationService.register(eventId, "S-0002");
    }

    @AfterEach
    void resetClock() {
        // The TestClock bean is shared by all tests: leave it as we found it (lesson of PR #9).
        clock.setTo(TEST_START);
    }

    @Test
    void requestWhenTheEventIsFullIsWaitlisted() {
        Registration third = registrationService.register(eventId, "S-0003");

        assertThat(third.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(registrationService.waitingListPosition(third.getId())).isEqualTo(1);
        assertThat(countWithStatus(RegistrationStatus.REGISTERED)).isEqualTo(2);
        assertThat(countWithStatus(RegistrationStatus.WAITLISTED)).isEqualTo(1);
    }

    @Test
    void waitlistedEntriesArePositionedInOrderOfRequestTime() {
        clock.advance(Duration.ofMinutes(1));
        Registration third = registrationService.register(eventId, "S-0003");
        clock.advance(Duration.ofMinutes(1));
        Registration fourth = registrationService.register(eventId, "S-0004");

        assertThat(fourth.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(registrationService.waitingListPosition(third.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(fourth.getId())).isEqualTo(2);
    }

    /**
     * Review of PR #20 (Gökçe): the request time decides the order, not the order in which the rows
     * were stored. The later request is handled first, so an order by request_seq alone would give
     * the opposite positions.
     */
    @Test
    void positionFollowsRequestTimeEvenWhenTheLaterRequestIsHandledFirst() {
        clock.setTo(TEST_START.plus(Duration.ofMinutes(5)));
        Registration laterRequest = registrationService.register(eventId, "S-0003");
        clock.setTo(TEST_START.plus(Duration.ofMinutes(1)));
        Registration earlierRequest = registrationService.register(eventId, "S-0004");

        assertThat(laterRequest.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(earlierRequest.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(registrationService.waitingListPosition(earlierRequest.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(laterRequest.getId())).isEqualTo(2);
    }

    @Test
    void requestsWithTheSameRequestTimeKeepTheOrderInWhichTheyWereHandled() {
        // The clock does not move: all three requests have the same request time (A9).
        Registration third = registrationService.register(eventId, "S-0003");
        Registration fourth = registrationService.register(eventId, "S-0004");
        Registration fifth = registrationService.register(eventId, "S-0005");

        assertThat(registrationService.waitingListPosition(third.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(fourth.getId())).isEqualTo(2);
        assertThat(registrationService.waitingListPosition(fifth.getId())).isEqualTo(3);
    }

    @Test
    void studentOnTheWaitingListCannotRequestAgain() {
        registrationService.register(eventId, "S-0003");

        DomainException error = catchThrowableOfType(DomainException.class,
                () -> registrationService.register(eventId, "S-0003"));

        // SR-3 for a Waitlisted entry (left open in EVR-12 for this card): rejected, nothing changes.
        assertThat(error).isNotNull();
        assertThat(error.getCode()).isEqualTo("DUPLICATE_REGISTRATION");
        assertThat(countWithStatus(RegistrationStatus.WAITLISTED)).isEqualTo(1);
    }

    private long countWithStatus(RegistrationStatus status) {
        return registrationService.listForEvent(eventId).stream()
                .filter(r -> r.getStatus() == status)
                .count();
    }
}
