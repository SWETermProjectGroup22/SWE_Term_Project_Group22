package com.grup22.eventreg.api;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.service.RegistrationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** EVR-11: REST endpoints for registration (C2), listing and cancellation (C3). Rules stay in RegistrationService. */
@RestController
public class RegistrationController {

    private static final Logger log = LoggerFactory.getLogger(RegistrationController.class);

    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    public record RegisterRequest(@NotBlank String studentId) {
    }

    /**
     * {@code position} is the place on the waiting list (1 = next in line) for a Waitlisted entry and
     * null for any other status (US-8 AC1; decision of 13 Dec on EVR-22: computed, not stored).
     * EVR-31 (SR-16, CR-1): {@code place} is the type of place the entry holds (MAIN or EXTRA,
     * ADR-005) and null for a Waitlisted entry, which holds no place (ADR-005, 17 Dec amendment);
     * {@code roleHolder} is the mark set by an Organizer (SR-16).
     */
    public record RegistrationResponse(UUID id, UUID eventId, String studentId,
                                       RegistrationStatus status, Instant requestedAt, Integer position,
                                       PlaceType place, boolean roleHolder) {

        static RegistrationResponse from(Registration registration, Integer position) {
            PlaceType place = registration.getStatus() == RegistrationStatus.WAITLISTED
                    ? null
                    : registration.getPlace();
            return new RegistrationResponse(registration.getId(), registration.getEventId(),
                    registration.getStudentId(), registration.getStatus(), registration.getRequestedAt(),
                    position, place, registration.isRoleHolder());
        }
    }

    @PostMapping("/api/events/{eventId}/registrations")
    public ResponseEntity<RegistrationResponse> register(@PathVariable UUID eventId,
                                                         @Valid @RequestBody RegisterRequest request) {
        Registration registration = registrationService.register(eventId, request.studentId());
        // EVR-53 (AC1): logged after the service returned, i.e. after its transaction committed.
        // The registration id traces the line to the entry; the student id is personal data and is not logged.
        log.info("register registration={} event={} result={}",
                registration.getId(), eventId, registration.getStatus());
        return ResponseEntity.created(URI.create("/api/registrations/" + registration.getId()))
                .body(toResponse(registration));
    }

    @GetMapping("/api/events/{eventId}/registrations")
    public List<RegistrationResponse> list(@PathVariable UUID eventId) {
        return registrationService.listForEvent(eventId).stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Cancelling changes the entry's status; the row is never deleted, so this is a POST, not a DELETE.
     * SR-7 (EVR-21): the service checks who the caller is.
     * TODO EVR-36 (before the 22 Dec code freeze): the caller's identity (actorId, role) still comes
     * from temporary query parameters. EVR-35 only checks that the caller is logged in with a role that
     * may cancel, so a logged-in student can still send another actorId or role=ORGANIZER here.
     * ADR-003 point 2: take the actor from the login instead; this must not reach the demo.
     */
    @PostMapping("/api/registrations/{registrationId}/cancel")
    public RegistrationResponse cancel(@PathVariable UUID registrationId,
                                       @RequestParam String actorId,
                                       @RequestParam Actor.Role role) {
        Registration registration = registrationService.cancel(registrationId, new Actor(actorId, role));
        // EVR-53 (AC1): logged after the service returned, i.e. after its transaction committed.
        // The actor is not logged (personal data); the state-change record holds it (SR-13).
        log.info("cancel registration={} event={} result={}",
                registrationId, registration.getEventId(), registration.getStatus());
        return toResponse(registration);
    }

    /**
     * SR-16 (EVR-31): an Organizer marks an entry as a role-holder. The rule stays in the service
     * (EVR-28); the Organizer is taken from the login (ADR-003 decision point 2).
     */
    @PostMapping("/api/registrations/{registrationId}/role-holder")
    public RegistrationResponse markRoleHolder(@PathVariable UUID registrationId,
                                               Authentication authentication) {
        return toResponse(registrationService.markRoleHolder(registrationId,
                CurrentActor.from(authentication)));
    }

    /** SR-10: the attendance result, ATTENDED or NO_SHOW. */
    public record AttendanceRequest(@NotNull RegistrationStatus status) {
    }

    /**
     * SR-10 (EVR-51): an Organizer marks a Registered entry Attended or NoShow. SR-13 (EVR-38): the
     * Organizer who is logged in is the actor of the state-change record (ADR-003 decision point 2).
     */
    @PostMapping("/api/registrations/{registrationId}/attendance")
    public RegistrationResponse markAttendance(@PathVariable UUID registrationId,
                                               @Valid @RequestBody AttendanceRequest request,
                                               Authentication authentication) {
        return toResponse(registrationService.markAttendance(registrationId, request.status(),
                CurrentActor.from(authentication)));
    }

    private RegistrationResponse toResponse(Registration registration) {
        Integer position = registration.getStatus() == RegistrationStatus.WAITLISTED
                ? registrationService.waitingListPosition(registration.getId())
                : null;
        return RegistrationResponse.from(registration, position);
    }
}
