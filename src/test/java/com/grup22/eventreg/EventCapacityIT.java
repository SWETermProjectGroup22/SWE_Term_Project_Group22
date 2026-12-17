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
 * EVR-20 / SR-1: Reject an event whose capacity is not a positive integer.
 * Acceptance criterion (US-1 AC1): given a capacity that is not a positive integer, when the
 * organizer creates the event, then it is rejected and nothing is stored.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class EventCapacityIT {

    private static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");
    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant END = Instant.parse("2026-12-21T21:00:00Z");

    @Autowired EventService eventService;
    @Autowired EventRepository eventRepository;

    @Test
    void rejectsAnEventWithZeroCapacity() {
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithCapacity(0))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("CAPACITY_INVALID");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void rejectsAnEventWithNegativeCapacity() {
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEventWithCapacity(-1))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("CAPACITY_INVALID");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void acceptsAnEventWithCapacityOne() {
        long eventsBefore = eventRepository.count();

        Event created = createEventWithCapacity(1);

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        assertThat(eventService.getEvent(created.getId()).getCapacity()).isEqualTo(1);
    }

    private Event createEventWithCapacity(int capacity) {
        return eventService.createEvent("Board game evening", capacity, 0, DEADLINE, START, END, "ORG-01");
    }
}
