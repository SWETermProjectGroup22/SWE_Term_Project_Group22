package com.grup22.eventreg.api;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.service.EventService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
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

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    /** Required fields match the NOT NULL columns of the event table (SR-14: rejected before any change). */
    public record CreateEventRequest(@NotBlank String title, @NotNull Integer capacity,
                                     @NotNull Instant registrationDeadline, @NotNull Instant startTime,
                                     @NotNull Instant endTime, @NotBlank String organizerId) {
    }

    public record EventResponse(UUID id, String title, int capacity, Instant registrationDeadline,
                                Instant startTime, Instant endTime, String organizerId) {

        static EventResponse from(Event event) {
            return new EventResponse(event.getId(), event.getTitle(), event.getCapacity(),
                    event.getRegistrationDeadline(), event.getStartTime(), event.getEndTime(),
                    event.getOrganizerId());
        }
    }

    @PostMapping
    public ResponseEntity<EventResponse> create(@Valid @RequestBody CreateEventRequest request) {
        Event event = eventService.createEvent(request.title(), request.capacity(),
                request.registrationDeadline(), request.startTime(), request.endTime(),
                request.organizerId());
        return ResponseEntity.created(URI.create("/api/events/" + event.getId()))
                .body(EventResponse.from(event));
    }

    @GetMapping("/{eventId}")
    public EventResponse get(@PathVariable UUID eventId) {
        return EventResponse.from(eventService.getEvent(eventId));
    }
}
