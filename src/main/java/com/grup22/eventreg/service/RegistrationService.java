package com.grup22.eventreg.service;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Registration operations without business rules. The rules are added here test-first:
 * SR-3, SR-4, SR-5, SR-6 in register(); SR-7, SR-8 in cancel().
 */
@Service
@Transactional
public class RegistrationService {

    private final EventService eventService;
    private final EventRepository events;
    private final RegistrationRepository registrations;
    private final Clock clock;

    public RegistrationService(EventService eventService, EventRepository events,
                               RegistrationRepository registrations, Clock clock) {
        this.eventService = eventService;
        this.events = events;
        this.registrations = registrations;
        this.clock = clock;
    }

    public Registration register(UUID eventId, String studentId) {
        Event event = eventService.getEvent(eventId); // unknown event -> NOT_FOUND
        Instant now = Instant.now(clock);
        if (now.isAfter(event.getRegistrationDeadline())) {
            throw new DomainException("REGISTRATION_CLOSED",
                    "Registration deadline has passed for event " + eventId);
        }
        if (registrations.existsByEventIdAndStudentId(eventId, studentId)) {
            throw new DomainException("DUPLICATE_REGISTRATION",
                    "Student already has an entry for event " + eventId);
        }
        long registered = registrations.countByEventIdAndStatus(eventId, RegistrationStatus.REGISTERED);
        // SR-4: never more Registered entries than capacity. SR-6: a request for a full event is waitlisted.
        RegistrationStatus status = registered >= event.getCapacity()
                ? RegistrationStatus.WAITLISTED
                : RegistrationStatus.REGISTERED;
        return registrations.save(new Registration(eventId, studentId, status, now));
    }

    /**
     * SR-7, SR-11, then SR-8 in one transaction. ADR-002 decision point 1: read only the event id,
     * lock the event, then load the entry and check it, so two cancellations of entries of the same
     * event are handled one after another and cannot promote more entries than places were freed.
     */
    public Registration cancel(UUID registrationId, Actor actor) {
        UUID eventId = registrations.findEventIdById(registrationId)
                .orElseThrow(() -> registrationNotFound(registrationId));
        Event event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Event not found: " + eventId));
        Registration registration = registrations.findById(registrationId)
                .orElseThrow(() -> registrationNotFound(registrationId));
        checkCancelAuthority(event, registration, actor);
        boolean freesAPlace = registration.getStatus() == RegistrationStatus.REGISTERED;
        registration.cancel();
        // SR-8: a cancelled Registered entry frees a place for the earliest Waitlisted entry.
        // A cancelled Waitlisted entry frees no place: nobody is promoted.
        if (freesAPlace) {
            registrations.findEarliestWaitlisted(eventId).ifPresent(Registration::promote);
        }
        return registration;
    }

    private static DomainException registrationNotFound(UUID registrationId) {
        return new DomainException("NOT_FOUND", "Registration not found: " + registrationId);
    }

    /** SR-7: only the owning student or an organizer of the event can cancel a registration. */
    private void checkCancelAuthority(Event event, Registration registration, Actor actor) {
        boolean owner = actor.id().equals(registration.getStudentId());
        boolean organizerOfEvent = actor.role() == Actor.Role.ORGANIZER
                && actor.id().equals(event.getOrganizerId());
        if (!owner && !organizerOfEvent) {
            throw new DomainException("FORBIDDEN",
                    "Only the owning student or an organizer of the event can cancel registration "
                            + registration.getId());
        }
    }

    /**
     * SR-6: position of a Waitlisted entry on its event's waiting list (1 = next in line).
     * Computed from (requested_at, request_seq), not stored (decision of 13 Dec on EVR-22), so the
     * entries behind a cancelled or promoted one move up without renumbering (A10).
     */
    @Transactional(readOnly = true)
    public int waitingListPosition(UUID registrationId) {
        return registrations.waitingListPosition(registrationId);
    }

    @Transactional(readOnly = true)
    public List<Registration> listForEvent(UUID eventId) {
        eventService.getEvent(eventId);
        return registrations.findByEventIdOrderByRequestedAtAsc(eventId);
    }
}
