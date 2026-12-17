package com.grup22.eventreg.service;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Event operations. Validation rules (SR-1, SR-2) are added here test-first. */
@Service
@Transactional
public class EventService {

    private final EventRepository events;
    private final Clock clock;

    public EventService(EventRepository events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    public Event createEvent(String title, int capacity, Instant registrationDeadline,
                             Instant startTime, Instant endTime, String organizerId) {
        if (capacity <= 0) {
            throw new DomainException("CAPACITY_INVALID", "Capacity must be a positive integer: " + capacity);
        }
        checkRegistrationDeadline(registrationDeadline, startTime);
        if (!startTime.isBefore(endTime)) {
            throw new DomainException("START_NOT_BEFORE_END",
                    "Start time must be before the end time: " + startTime);
        }
        return events.save(new Event(title, capacity, registrationDeadline, startTime, endTime, organizerId));
    }

    /** EVR-27 skeleton (Red): the extra quota is accepted but not checked or stored yet. */
    public Event createEvent(String title, int capacity, int extraCapacity, Instant registrationDeadline,
                             Instant startTime, Instant endTime, String organizerId) {
        return createEvent(title, capacity, registrationDeadline, startTime, endTime, organizerId);
    }

    /** SR-2: the deadline is before the start time and later than the time of creation. */
    private void checkRegistrationDeadline(Instant registrationDeadline, Instant startTime) {
        if (!registrationDeadline.isBefore(startTime)) {
            throw new DomainException("DEADLINE_NOT_BEFORE_START",
                    "Registration deadline must be before the start time: " + registrationDeadline);
        }
        if (!registrationDeadline.isAfter(clock.instant())) {
            throw new DomainException("DEADLINE_IN_PAST",
                    "Registration deadline must be later than the time of creation: " + registrationDeadline);
        }
    }

    @Transactional(readOnly = true)
    public Event getEvent(UUID eventId) {
        return events.findById(eventId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Event not found: " + eventId));
    }
}
