package com.grup22.eventreg.service;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationRepository.StatusCount;
import com.grup22.eventreg.domain.RegistrationStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * SR-12 (EVR-50): read-only summary of an event for the organizer. All counts come from one query, so
 * an entry that changes its state at the same moment is never counted twice or left out.
 */
@Service
@Transactional(readOnly = true)
public class EventSummaryService {

    private final EventService eventService;
    private final RegistrationRepository registrations;

    public EventSummaryService(EventService eventService, RegistrationRepository registrations) {
        this.eventService = eventService;
        this.registrations = registrations;
    }

    /** An unknown event is rejected with NOT_FOUND (SR-14). */
    public EventSummary summarize(UUID eventId) {
        Event event = eventService.getEvent(eventId);
        Map<RegistrationStatus, Long> entries = new EnumMap<>(RegistrationStatus.class);
        for (StatusCount count : registrations.countByStatus(eventId)) {
            entries.put(count.getStatus(), count.getEntries());
        }
        return new EventSummary(event.getId(), event.getCapacity(), 0,
                entries.getOrDefault(RegistrationStatus.REGISTERED, 0L), 0, 0,
                entries.getOrDefault(RegistrationStatus.WAITLISTED, 0L),
                entries.getOrDefault(RegistrationStatus.ATTENDED, 0L),
                entries.getOrDefault(RegistrationStatus.NO_SHOW, 0L));
    }
}
