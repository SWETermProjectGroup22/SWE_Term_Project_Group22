package com.grup22.eventreg.service;

import java.util.UUID;

/**
 * SR-12: the capacity of an event and the number of its entries by state (Cancelled is not counted).
 * CR-1: the extra quota is shown apart from the capacity, and the Registered entries are also split
 * into main and extra places (ADR-005); registered is the sum of both. SR-17 (EVR-64): the summary also
 * shows whether the extra places of the event are opened.
 */
public record EventSummary(UUID eventId, int capacity, int extraCapacity, boolean extraPlacesOpened,
                           long registered,
                           long registeredMain, long registeredExtra, long waitlisted,
                           long attended, long noShow) {
}
