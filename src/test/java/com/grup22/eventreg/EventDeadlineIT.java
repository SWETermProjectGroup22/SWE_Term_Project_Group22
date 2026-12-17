package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-14 / SR-2: Reject an event whose registration deadline is not before its start time.
 * Acceptance criterion (US-6 AC1): given a deadline that is not before the start time, when the
 * event is created, then it is rejected and no event is stored.
 * <p>
 * SR-2b (second part of SR-2; domain rule, Requirements Lead, 9 Dec; Ambiguity Log A3): the
 * deadline must be later than the time of creation. Acceptance criterion (US-6 AC3): given a
 * registration deadline that is not later than the time of creation, when the organizer creates
 * the event, then it is rejected and nothing is stored.
 * <p>
 * SR-2c (domain rule, Requirements Lead, 11 Dec; Ambiguity Log A18): the start time must be
 * before the end time. Given a start time that is not before the end time, when the organizer
 * creates the event, then it is rejected with START_NOT_BEFORE_END and nothing is stored.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class EventDeadlineIT {

    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant END = Instant.parse("2026-12-21T21:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired EventService eventService;
    @Autowired EventRepository eventRepository;
    @Autowired TestClock clock;

    /** Every test starts from the same instant, whatever other test classes did to the shared TestClock. */
    @BeforeEach
    void setClockToNow() {
        clock.setTo(NOW);
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    @Test
    void rejectsAnEventWhoseDeadlineEqualsTheStartTime() {
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithDeadline(START))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("DEADLINE_NOT_BEFORE_START");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void rejectsAnEventWhoseDeadlineIsAfterTheStartTime() {
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithDeadline(START.plusSeconds(3600)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("DEADLINE_NOT_BEFORE_START");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void acceptsAnEventWhoseDeadlineIsOneSecondBeforeTheStartTime() {
        long eventsBefore = eventRepository.count();

        Event created = createEventWithDeadline(START.minusSeconds(1));

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        assertThat(eventService.getEvent(created.getId()).getRegistrationDeadline())
                .isEqualTo(START.minusSeconds(1));
    }

    @Test
    void rejectsAnEventWhoseDeadlineIsTheTimeOfCreation() {
        clock.setTo(NOW);
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithDeadline(NOW))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("DEADLINE_IN_PAST");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void rejectsAnEventWhoseDeadlineIsBeforeTheTimeOfCreation() {
        clock.setTo(NOW);
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithDeadline(NOW.minusSeconds(1)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("DEADLINE_IN_PAST");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void acceptsAnEventWhoseDeadlineIsOneSecondAfterTheTimeOfCreation() {
        clock.setTo(NOW);
        long eventsBefore = eventRepository.count();

        Event created = createEventWithDeadline(NOW.plusSeconds(1));

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        assertThat(eventService.getEvent(created.getId()).getRegistrationDeadline())
                .isEqualTo(NOW.plusSeconds(1));
    }

    @Test
    void rejectsAnEventWhoseStartTimeEqualsTheEndTime() {
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithTimes(START, START))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("START_NOT_BEFORE_END");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void rejectsAnEventWhoseStartTimeIsAfterTheEndTime() {
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithTimes(START, START.minusSeconds(3600)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("START_NOT_BEFORE_END");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void acceptsAnEventWhoseEndTimeIsOneSecondAfterTheStartTime() {
        long eventsBefore = eventRepository.count();

        Event created = createEventWithTimes(START, START.plusSeconds(1));

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        assertThat(eventService.getEvent(created.getId()).getEndTime()).isEqualTo(START.plusSeconds(1));
    }

    private Event createEventWithDeadline(Instant deadline) {
        return eventService.createEvent("Acoustic night", 50, 0, deadline, START, END, "ORG-01");
    }

    /** SR-2c: a valid deadline (one hour before the start), so only the start and end times are under test. */
    private Event createEventWithTimes(Instant start, Instant end) {
        return eventService.createEvent("Acoustic night", 50, 0, start.minusSeconds(3600), start, end, "ORG-01");
    }
}
