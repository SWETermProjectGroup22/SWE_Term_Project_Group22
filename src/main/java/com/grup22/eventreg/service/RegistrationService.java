package com.grup22.eventreg.service;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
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
    private final RegistrationRepository registrations;
    private final Clock clock;

    public RegistrationService(EventService eventService, RegistrationRepository registrations, Clock clock) {
        this.eventService = eventService;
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

    public Registration cancel(UUID registrationId, Actor actor) {
        Registration registration = findRegistration(registrationId);
        checkCancelAuthority(registration, actor);
        registration.cancel();
        return registration;
    }

    /**
     * SR-16 (CR-1): an Organizer marks an entry as a role-holder. Any Organizer may mark, not only
     * the organizer of the event (direction team, same standing: 13 Dec, G17). A Student is
     * rejected with FORBIDDEN and the entry does not change (AC4). The role check comes before the
     * lookup, so a Student gets FORBIDDEN for any id and cannot learn which entries exist (review of PR #25).
     */
    public Registration markRoleHolder(UUID registrationId, Actor actor) {
        if (actor.role() != Actor.Role.ORGANIZER) {
            throw new DomainException("FORBIDDEN",
                    "Only an Organizer can mark a role-holder on registration " + registrationId);
        }
        Registration registration = findRegistration(registrationId);
        registration.markAsRoleHolder();
        return registration;
    }

    /** An unknown registration id is answered with NOT_FOUND (SR-14). */
    private Registration findRegistration(UUID registrationId) {
        return registrations.findById(registrationId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Registration not found: " + registrationId));
    }

    /** SR-7: only the owning student or an organizer of the event can cancel a registration. */
    private void checkCancelAuthority(Registration registration, Actor actor) {
        Event event = eventService.getEvent(registration.getEventId());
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
