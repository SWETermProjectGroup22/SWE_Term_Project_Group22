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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Registration operations without business rules. The rules are added here test-first:
 * SR-3, SR-4, SR-5, SR-6 in register(); SR-7, SR-8, SR-9 in cancel().
 */
@Service
@Transactional
public class RegistrationService {

    /** SR-9: a Student can cancel a Registered entry until this long before the event start (client, 13 Dec, CL-1). */
    static final Duration CANCELLATION_LIMIT_BEFORE_START = Duration.ofHours(3);

    private final EventService eventService;
    private final EventRepository events;
    private final RegistrationRepository registrations;
    private final StateChangeRepository stateChanges;
    private final Clock clock;

    public RegistrationService(EventService eventService, EventRepository events,
                               RegistrationRepository registrations, StateChangeRepository stateChanges,
                               Clock clock) {
        this.eventService = eventService;
        this.events = events;
        this.registrations = registrations;
        this.stateChanges = stateChanges;
        this.clock = clock;
    }

    public Registration register(UUID eventId, String studentId) {
        // ADR-002 Decision point 4: the request is "received" before it waits for the lock (SR-5, A8).
        Instant now = Instant.now(clock);
        // ADR-002 Decision point 1: lock the event row, so concurrent requests are handled one by one (SR-4, NFR-1).
        Event event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Event not found: " + eventId));
        if (now.isAfter(event.getRegistrationDeadline())) {
            throw new DomainException("REGISTRATION_CLOSED",
                    "Registration deadline has passed for event " + eventId);
        }
        if (registrations.existsByEventIdAndStudentId(eventId, studentId)) {
            throw new DomainException("DUPLICATE_REGISTRATION",
                    "Student already has an entry for event " + eventId);
        }
        // SR-4 (ADR-005 point 3): never more Registered entries in main places than the capacity.
        long inMainPlaces = registrations.countByEventIdAndStatusAndPlace(
                eventId, RegistrationStatus.REGISTERED, PlaceType.MAIN);
        if (inMainPlaces < event.getCapacity()) {
            // Decision table R1: a free main place is taken as a main place.
            return recordNewEntry(registrations.save(new Registration(eventId, studentId,
                    RegistrationStatus.REGISTERED, PlaceType.MAIN, now)), studentId);
        }
        // Decision table R3 (SR-17): after the extra places are opened, a free extra place is taken.
        // ADR-005 point 3: never more Registered entries in extra places than the extra quota.
        if (event.isExtraPlacesOpened()) {
            long inExtraPlaces = registrations.countByEventIdAndStatusAndPlace(
                    eventId, RegistrationStatus.REGISTERED, PlaceType.EXTRA);
            if (inExtraPlaces < event.getExtraCapacity()) {
                return recordNewEntry(registrations.save(new Registration(eventId, studentId,
                        RegistrationStatus.REGISTERED, PlaceType.EXTRA, now)), studentId);
            }
        }
        // SR-6: a request for a full event is waitlisted. R4: an unmarked student does not take an extra
        // place while the extra places are not opened; R5: no extra place is free.
        return recordNewEntry(registrations.save(new Registration(eventId, studentId,
                RegistrationStatus.WAITLISTED, null, now)), studentId);
    }

    /**
     * SR-13 (EVR-38): a new entry gets one record, no previous state, in the same transaction. The actor
     * is the student of the request until EVR-36 takes it from the login. Rejected requests throw before
     * this point, so they record nothing.
     */
    private Registration recordNewEntry(Registration entry, String actorId) {
        recordChange(entry, null, entry.getRequestedAt(), actorId, null);
        return entry;
    }

    /**
     * SR-7, SR-11, SR-9, then SR-8 in one transaction. ADR-002 decision point 1: read only the event id,
     * lock the event, then load the entry and check it, so two cancellations of entries of the same
     * event are handled one after another and cannot promote more entries than places were freed.
     */
    public Registration cancel(UUID registrationId, Actor actor) {
        // ADR-002 Decision point 4, as for a registration: the request is "received" before it waits
        // for the lock (SR-9; Requirements Lead on EVR-43, 20 Dec).
        Instant receivedAt = Instant.now(clock);
        UUID eventId = registrations.findEventIdById(registrationId)
                .orElseThrow(() -> registrationNotFound(registrationId));
        Event event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Event not found: " + eventId));
        Registration registration = findRegistration(registrationId);
        // Order decided by the SR-9 owner (14 Dec): SR-7 (who) -> SR-11 (state) -> SR-9 (time).
        checkCancelAuthority(registration, actor);
        registration.checkCanChangeTo(RegistrationStatus.CANCELLED);
        checkCancellationTimeLimit(registration, event, actor, receivedAt);
        RegistrationStatus previous = registration.getStatus();
        boolean freesAPlace = previous == RegistrationStatus.REGISTERED;
        registration.cancel();
        // SR-13 (EVR-38), ADR-002 decision point 5: the change is recorded at the time it is made,
        // after the lock; receivedAt (SR-9) is read before the lock, so the two can differ.
        Instant changedAt = Instant.now(clock);
        // SR-13 (EVR-38): the caller is the actor of the cancellation; the cause is empty.
        recordChange(registration, previous, changedAt, actor.id(), null);
        // SR-8: a cancelled Registered entry frees a place for the earliest Waitlisted entry.
        // A cancelled Waitlisted entry frees no place: nobody is promoted.
        if (freesAPlace) {
            // ADR-005 point 4: read the place only after the state check; the promoted entry takes
            // the place the cancelled entry freed, if the decision table lets it take that place (C1-C6).
            PlaceType freedPlace = registration.getPlace();
            registrations.findEarliestWaitlisted(eventId)
                    .filter(next -> canTakeFreedPlace(next, freedPlace, event))
                    .ifPresent(next -> {
                        RegistrationStatus waiting = next.getStatus();
                        next.promote(freedPlace);
                        // SR-13, A22: the system promotes; the cause names the cancellation and its actor.
                        recordChange(next, waiting, changedAt, StateChange.SYSTEM, "CANCELLATION by " + actor.id());
                    });
        }
        return registration;
    }

    /**
     * Decision table (CR-1), section 2: a freed main place goes to the first waiting entry (C1, C2). A freed
     * extra place goes to a role-holder (C3) or, after the opening (SR-17), to any entry (C4); otherwise it
     * stays free (C5). Role-holders are first on the waiting list (SR-6), so if the first entry is unmarked,
     * no role-holder is waiting.
     */
    private static boolean canTakeFreedPlace(Registration next, PlaceType freedPlace, Event event) {
        return freedPlace == PlaceType.MAIN || next.isRoleHolder() || event.isExtraPlacesOpened();
    }

    /**
     * SR-13 (EVR-38): one record per change of an entry's state, saved in the same transaction as the
     * change; previous is null for a new entry. The new state is read from the entry after the change.
     */
    private void recordChange(Registration entry, RegistrationStatus previous, Instant changedAt,
                              String actorId, String cause) {
        stateChanges.save(new StateChange(entry.getId(), previous, entry.getStatus(), changedAt, actorId, cause));
    }

    /**
     * SR-16 (CR-1): an Organizer marks an entry as a role-holder. Any Organizer may mark, not only
     * the organizer of the event (direction team, same standing: 13 Dec, G17). A Student is
     * rejected with FORBIDDEN and the entry does not change (AC4). The role check comes before the
     * lookup, so a Student gets FORBIDDEN for any id and cannot learn which entries exist (review of PR #25).
     * AC1 (decision table R2): a marked Waitlisted entry takes a free extra place at once; with no free
     * extra place it stays Waitlisted (AC2). ADR-002: the event is locked before the entry is loaded, so
     * markings at the same time cannot fill more extra places than the extra quota.
     */
    public Registration markRoleHolder(UUID registrationId, Actor actor) {
        if (actor.role() != Actor.Role.ORGANIZER) {
            throw new DomainException("FORBIDDEN",
                    "Only an Organizer can mark a role-holder on registration " + registrationId);
        }
        UUID eventId = registrations.findEventIdById(registrationId)
                .orElseThrow(() -> registrationNotFound(registrationId));
        Event event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Event not found: " + eventId));
        Registration registration = findRegistration(registrationId);
        registration.markAsRoleHolder();
        if (registration.getStatus() == RegistrationStatus.WAITLISTED && hasFreeExtraPlace(event)) {
            RegistrationStatus waiting = registration.getStatus();
            registration.promote(PlaceType.EXTRA);
            // SR-13, A22: the system promotes; the cause names the marking and its Organizer. The time is
            // read after the event lock (ADR-002 decision point 5).
            recordChange(registration, waiting, Instant.now(clock), StateChange.SYSTEM,
                    "ROLE_HOLDER_MARKED by " + actor.id());
        }
        return registration;
    }

    /** ADR-005 point 3: never more Registered entries in extra places than the extra quota. */
    private boolean hasFreeExtraPlace(Event event) {
        return registrations.countByEventIdAndStatusAndPlace(
                event.getId(), RegistrationStatus.REGISTERED, PlaceType.EXTRA) < event.getExtraCapacity();
    }

    /** An unknown registration id is answered with NOT_FOUND (SR-14). */
    private Registration findRegistration(UUID registrationId) {
        return registrations.findById(registrationId)
                .orElseThrow(() -> registrationNotFound(registrationId));
    }

    private static DomainException registrationNotFound(UUID registrationId) {
        return new DomainException("NOT_FOUND", "Registration not found: " + registrationId);
    }

    /** SR-7 as changed by CR-2 (EVR-48): only the owning student or an Organizer (any Organizer, not only the event's) can cancel a registration. */
    private void checkCancelAuthority(Registration registration, Actor actor) {
        boolean owner = actor.id().equals(registration.getStudentId());
        boolean organizer = actor.role() == Actor.Role.ORGANIZER;
        if (!owner && !organizer) {
            throw new DomainException("FORBIDDEN",
                    "Only the owning student or an Organizer can cancel registration "
                            + registration.getId());
        }
    }

    /**
     * SR-9: a cancellation received after its limit is rejected; a request at exactly the limit is
     * accepted. A Student can cancel a Registered entry until 3 hours before the start (CL-1). For an
     * Organizer (A20) and for a Waitlisted entry (A23) the limit is the event start (CR-3, client,
     * 17 Dec). Confirmed by the client on 18 Dec: A25 (an Organizer cannot cancel after the start) and
     * A26 (a Student can cancel a Waitlisted entry in the last 3 hours).
     * {@code receivedAt} is the instant the request was received, read before the event lock (EVR-48).
     */
    private void checkCancellationTimeLimit(Registration registration, Event event, Actor actor, Instant receivedAt) {
        boolean untilTheStart = actor.role() == Actor.Role.ORGANIZER
                || registration.getStatus() == RegistrationStatus.WAITLISTED;
        Instant limit = untilTheStart
                ? event.getStartTime()
                : event.getStartTime().minus(CANCELLATION_LIMIT_BEFORE_START);
        if (receivedAt.isAfter(limit)) {
            throw new DomainException("CANCELLATION_CLOSED",
                    "Cancellation is closed for event " + event.getId()
                            + ": cancellations were accepted until " + limit + " (UTC)");
        }
    }

    /**
     * SR-10 (EVR-51): an Organizer marks a Registered entry Attended or NoShow, only between the start
     * and the end of the event (both instants included, US-13 AC1). Any Organizer may mark (CL-4); the
     * role is checked by the role table (SR-15). Order of checks: result value, SR-11 (state), SR-10 (time).
     * ADR-002 decision point 1: only the event id is read before the event lock, so the entry is loaded
     * after the lock and two markings of the same entry cannot both see it as Registered.
     * SR-13 (EVR-38): the Organizer who marks is the actor of the state-change record; the cause is empty.
     * SR-11 lets only a Registered entry reach ATTENDED or NO_SHOW, so the previous state is REGISTERED.
     */
    public Registration markAttendance(UUID registrationId, RegistrationStatus result, Actor actor) {
        if (result != RegistrationStatus.ATTENDED && result != RegistrationStatus.NO_SHOW) {
            throw new DomainException("VALIDATION_ERROR",
                    "Attendance result must be ATTENDED or NO_SHOW, not " + result);
        }
        UUID eventId = registrations.findEventIdById(registrationId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Registration not found: " + registrationId));
        Event event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Event not found: " + eventId));
        Registration registration = registrations.findById(registrationId)
                .orElseThrow(() -> new DomainException("NOT_FOUND", "Registration not found: " + registrationId));
        registration.checkCanChangeTo(result);
        Instant now = Instant.now(clock);
        if (now.isBefore(event.getStartTime()) || now.isAfter(event.getEndTime())) {
            throw new DomainException("ATTENDANCE_CLOSED",
                    "Attendance for event " + eventId + " can only be marked between its start and its end");
        }
        registration.markAttendance(result);
        recordChange(registration, RegistrationStatus.REGISTERED, now, actor.id(), null);
        return registration;
    }

    /**
     * SR-6: position of a Waitlisted entry on its event's waiting list (1 = next in line).
     * Computed from (role_holder, requested_at, request_seq), not stored (decision of 13 Dec on EVR-22;
     * role-holders first since CR-1, EVR-29), so the
     * entries behind a cancelled or promoted one move up without renumbering (A10).
     */
    @Transactional(readOnly = true)
    public int waitingListPosition(UUID registrationId) {
        return registrations.waitingListPosition(registrationId);
    }

    @Transactional(readOnly = true)
    public List<Registration> listForEvent(UUID eventId) {
        eventService.getEvent(eventId);
        return registrations.findByEventIdInListOrder(eventId);
    }
}
