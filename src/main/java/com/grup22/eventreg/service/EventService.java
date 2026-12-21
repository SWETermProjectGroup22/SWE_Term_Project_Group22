package com.grup22.eventreg.service;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
import com.grup22.eventreg.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Event operations. Validation rules (SR-1, SR-2, CR-1 extra quota) are added here test-first. */
@Service
@Transactional
public class EventService {

    private final EventRepository events;
    private final RegistrationRepository registrations;
    private final StateChangeRepository stateChanges;
    private final Clock clock;

    public EventService(EventRepository events, RegistrationRepository registrations,
                        StateChangeRepository stateChanges, Clock clock) {
        this.events = events;
        this.registrations = registrations;
        this.stateChanges = stateChanges;
        this.clock = clock;
    }

    public Event createEvent(String title, int capacity, int extraCapacity, Instant registrationDeadline,
                             Instant startTime, Instant endTime, String organizerId) {
        if (capacity <= 0) {
            throw new DomainException("CAPACITY_INVALID", "Capacity must be a positive integer: " + capacity);
        }
        // CR-1 / EVR-27 AC1: the extra quota may be 0 (client, 13 Dec) but not negative.
        if (extraCapacity < 0) {
            throw new DomainException("EXTRA_CAPACITY_INVALID",
                    "Extra capacity must be zero or a positive integer: " + extraCapacity);
        }
        checkRegistrationDeadline(registrationDeadline, startTime);
        if (!startTime.isBefore(endTime)) {
            throw new DomainException("START_NOT_BEFORE_END",
                    "Start time must be before the end time: " + startTime);
        }
        return events.save(new Event(title, capacity, extraCapacity, registrationDeadline,
                startTime, endTime, organizerId));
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
                .orElseThrow(() -> eventNotFound(eventId));
    }

    /**
     * SR-17 (EVR-30): opens the extra places of an event. An opening that cannot change anything is
     * rejected (Requirements Lead, 17 Dec). The event is read with the lock of ADR-002, so of two
     * simultaneous openings only the first one is accepted. The waiting entries are promoted in the same
     * transaction, so a later request cannot overtake them. The role is checked by the role table (SR-15);
     * the actor is only named in the cause of the promotions (SR-13).
     */
    public Event openExtraPlaces(UUID eventId, Actor actor) {
        Event event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> eventNotFound(eventId));
        if (event.getExtraCapacity() == 0) {
            throw new DomainException("NO_EXTRA_CAPACITY", "Event has no extra places: " + eventId);
        }
        if (event.isExtraPlacesOpened()) {
            throw new DomainException("EXTRA_PLACES_ALREADY_OPEN",
                    "Extra places are already opened: " + eventId);
        }
        event.openExtraPlaces();
        fillFreeExtraPlaces(event, actor);
        return event;
    }

    /**
     * SR-17: the free extra places go to the waiting entries in waiting-list order (SR-6), never more than
     * the extra quota (ADR-005 point 3). The caller holds the event lock, so the time of the records is read
     * after the lock (ADR-002 decision point 5).
     */
    private void fillFreeExtraPlaces(Event event, Actor actor) {
        Instant now = Instant.now(clock);
        long free = event.getExtraCapacity() - registrations.countByEventIdAndStatusAndPlace(
                event.getId(), RegistrationStatus.REGISTERED, PlaceType.EXTRA);
        Optional<Registration> next = registrations.findEarliestWaitlisted(event.getId());
        while (free > 0 && next.isPresent()) {
            Registration entry = next.get();
            RegistrationStatus waiting = entry.getStatus();
            entry.promote(PlaceType.EXTRA);
            // SR-13, A22: the system promotes; the cause names the opening and its Organizer.
            stateChanges.save(new StateChange(entry.getId(), waiting, entry.getStatus(), now,
                    StateChange.SYSTEM, "EXTRA_PLACES_OPENED by " + actor.id()));
            free--;
            next = registrations.findEarliestWaitlisted(event.getId());
        }
    }

    private static DomainException eventNotFound(UUID eventId) {
        return new DomainException("NOT_FOUND", "Event not found: " + eventId);
    }
}
