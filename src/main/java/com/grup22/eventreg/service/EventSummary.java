package com.grup22.eventreg.service;

import java.util.UUID;

/**
 * SR-12: the capacity of an event and the number of its entries by state (Cancelled is not counted).
 * CR-1: the extra quota is shown apart from the capacity, and the Registered entries are also split
 * into main and extra places (ADR-005); registered is the sum of both.
 */
public record EventSummary(UUID eventId, int capacity, int extraCapacity, long registered,
                           long registeredMain, long registeredExtra, long waitlisted,
                           long attended, long noShow) {
}
