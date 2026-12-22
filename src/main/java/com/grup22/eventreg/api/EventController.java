package com.grup22.eventreg.api;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.EventSummary;
import com.grup22.eventreg.service.EventSummaryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/** EVR-11: REST endpoints for events (C1). Business rules stay in EventService. */
@RestController
@RequestMapping("/api/events")
public class EventController {

    private final EventService eventService;
    private final EventSummaryService eventSummaryService;

    public EventController(EventService eventService, EventSummaryService eventSummaryService) {
        this.eventService = eventService;
        this.eventSummaryService = eventSummaryService;
    }

    /**
     * Required fields match the NOT NULL columns of the event table (SR-14: rejected before any change).
     * extraCapacity is required and has no default (EVR-27 AC4, client 13 Dec): a missing value is a
     * VALIDATION_ERROR, a negative one EXTRA_CAPACITY_INVALID (checked in EventService).
     * The organizer is not a field: it is the logged-in user (EVR-36, ADR-003 decision point 2).
     */
    public record CreateEventRequest(@NotBlank String title, @NotNull Integer capacity,
                                     @NotNull Integer extraCapacity,
                                     @NotNull Instant registrationDeadline, @NotNull Instant startTime,
                                     @NotNull Instant endTime) {
    }

    public record EventResponse(UUID id, String title, int capacity, int extraCapacity,
                                boolean extraPlacesOpened, Instant registrationDeadline,
                                Instant startTime, Instant endTime, String organizerId) {

        static EventResponse from(Event event) {
            return new EventResponse(event.getId(), event.getTitle(), event.getCapacity(),
                    event.getExtraCapacity(), event.isExtraPlacesOpened(), event.getRegistrationDeadline(),
                    event.getStartTime(), event.getEndTime(), event.getOrganizerId());
        }
    }

    @PostMapping
    public ResponseEntity<EventResponse> create(@Valid @RequestBody CreateEventRequest request,
                                                Authentication authentication) {
        Event event = eventService.createEvent(request.title(), request.capacity(), request.extraCapacity(),
                request.registrationDeadline(), request.startTime(), request.endTime(),
                CurrentActor.from(authentication).id());
        return ResponseEntity.created(URI.create("/api/events/" + event.getId()))
                .body(EventResponse.from(event));
    }

    @GetMapping("/{eventId}")
    public EventResponse get(@PathVariable UUID eventId) {
        return EventResponse.from(eventService.getEvent(eventId));
    }

    /**
     * SR-17 (EVR-30): Organizer only, see the role table in SecurityConfig. SR-13: the Organizer who is
     * logged in is named in the cause of the promotions (ADR-003 decision point 2).
     */
    @PostMapping("/{eventId}/extra-places/open")
    public EventResponse openExtraPlaces(@PathVariable UUID eventId, Authentication authentication) {
        return EventResponse.from(eventService.openExtraPlaces(eventId, CurrentActor.from(authentication)));
    }

    /** SR-12 (EVR-50): Organizer only, see the role table in SecurityConfig. */
    @GetMapping("/{eventId}/summary")
    public EventSummary summary(@PathVariable UUID eventId) {
        return eventSummaryService.summarize(eventId);
    }
}
