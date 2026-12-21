package com.grup22.eventreg.service;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationRepository.EntryCount;
import com.grup22.eventreg.domain.RegistrationStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * SR-12 (EVR-50): read-only summary of an event for the organizer. All counts come from one query, so
 * an entry that changes its state at the same moment is never counted twice or left out.
 */
@Service
public class EventSummaryService {

    private final EventService eventService;
    private final RegistrationRepository registrations;

    public EventSummaryService(EventService eventService, RegistrationRepository registrations) {
        this.eventService = eventService;
        this.registrations = registrations;
    }

    /**
     * An unknown event is rejected with NOT_FOUND (SR-14). The event and the counts are read by two
     * queries; REPEATABLE READ makes both read the same snapshot on PostgreSQL, so the opened flag and
     * the counts always come from the same moment (EVR-64, review of PR #40 point 4).
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EventSummary summarize(UUID eventId) {
        Event event = eventService.getEvent(eventId);
        Map<RegistrationStatus, Long> entries = new EnumMap<>(RegistrationStatus.class);
        Map<PlaceType, Long> registered = new EnumMap<>(PlaceType.class);
        for (EntryCount count : registrations.countByStatusAndPlace(eventId)) {
            entries.merge(count.getStatus(), count.getEntries(), Long::sum);
            if (count.getStatus() == RegistrationStatus.REGISTERED) {
                // A Registered entry always has a place (ADR-005, CHECK in V4).
                registered.put(count.getPlace(), count.getEntries());
            }
        }
        return new EventSummary(event.getId(), event.getCapacity(), event.getExtraCapacity(),
                event.isExtraPlacesOpened(),
                entries.getOrDefault(RegistrationStatus.REGISTERED, 0L),
                registered.getOrDefault(PlaceType.MAIN, 0L),
                registered.getOrDefault(PlaceType.EXTRA, 0L),
                entries.getOrDefault(RegistrationStatus.WAITLISTED, 0L),
                entries.getOrDefault(RegistrationStatus.ATTENDED, 0L),
                entries.getOrDefault(RegistrationStatus.NO_SHOW, 0L));
    }
}
