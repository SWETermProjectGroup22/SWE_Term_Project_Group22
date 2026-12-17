package com.grup22.eventreg.service;

import java.util.UUID;

/** SR-12: the capacity of an event and the number of its entries by state (Cancelled is not counted). */
public record EventSummary(UUID eventId, int capacity, long registered, long waitlisted,
                           long attended, long noShow) {
}
