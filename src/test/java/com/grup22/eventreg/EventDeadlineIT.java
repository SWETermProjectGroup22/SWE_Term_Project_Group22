package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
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
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class EventDeadlineIT {

    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant END = Instant.parse("2026-12-21T21:00:00Z");

    @Autowired EventService eventService;
    @Autowired EventRepository eventRepository;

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

    private Event createEventWithDeadline(Instant deadline) {
        return eventService.createEvent("Acoustic night", 50, deadline, START, END, "ORG-01");
    }
}
