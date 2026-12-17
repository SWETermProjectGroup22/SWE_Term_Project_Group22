package com.grup22.eventreg.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** SR-12 (EVR-50): read-only summary of an event for the organizer. */
@Service
@Transactional(readOnly = true)
public class EventSummaryService {

    /** Skeleton for the Red test: no event is read and nothing is counted yet. */
    public EventSummary summarize(UUID eventId) {
        return new EventSummary(eventId, 0, 0, 0, 0, 0);
    }
}
