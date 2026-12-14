package com.grup22.eventreg.api;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.service.RegistrationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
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

    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    public record RegisterRequest(@NotBlank String studentId) {
    }

    public record RegistrationResponse(UUID id, UUID eventId, String studentId,
                                       RegistrationStatus status, Instant requestedAt) {

        static RegistrationResponse from(Registration registration) {
            return new RegistrationResponse(registration.getId(), registration.getEventId(),
                    registration.getStudentId(), registration.getStatus(), registration.getRequestedAt());
        }
    }

    @PostMapping("/api/events/{eventId}/registrations")
    public ResponseEntity<RegistrationResponse> register(@PathVariable UUID eventId,
                                                         @Valid @RequestBody RegisterRequest request) {
        Registration registration = registrationService.register(eventId, request.studentId());
        return ResponseEntity.created(URI.create("/api/registrations/" + registration.getId()))
                .body(RegistrationResponse.from(registration));
    }

    @GetMapping("/api/events/{eventId}/registrations")
    public List<RegistrationResponse> list(@PathVariable UUID eventId) {
        return registrationService.listForEvent(eventId).stream()
                .map(RegistrationResponse::from)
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
        return RegistrationResponse.from(registrationService.cancel(registrationId, new Actor(actorId, role)));
    }
}
