package com.grup22.eventreg.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** An event with a fixed capacity. Validation rules (SR-1, SR-2) are added test-first. */
@Entity
@Table(name = "event")
public class Event {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private int capacity;

    /** CR-1 / EVR-27: places for role-holders outside the capacity (ADR-005). */
    @Column(name = "extra_capacity", nullable = false)
    private int extraCapacity;

    /** SR-17 / EVR-30: false until an Organizer opens the unused extra places; opening is one-way (H5). */
    @Column(name = "extra_places_opened", nullable = false)
    private boolean extraPlacesOpened;

    @Column(name = "registration_deadline", nullable = false)
    private Instant registrationDeadline;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @Column(name = "organizer_id", nullable = false)
    private String organizerId;

    protected Event() {
        // for JPA
    }

    public Event(String title, int capacity, int extraCapacity, Instant registrationDeadline,
                 Instant startTime, Instant endTime, String organizerId) {
        this.id = UUID.randomUUID();
        this.title = title;
        this.capacity = capacity;
        this.extraCapacity = extraCapacity;
        this.registrationDeadline = registrationDeadline;
        this.startTime = startTime;
        this.endTime = endTime;
        this.organizerId = organizerId;
    }

    /** SR-17: one-way, there is no closing (H5). The checks are in EventService. */
    public void openExtraPlaces() {
        this.extraPlacesOpened = true;
    }

    public UUID getId() { return id; }
    public String getTitle() { return title; }
    public int getCapacity() { return capacity; }
    public Instant getRegistrationDeadline() { return registrationDeadline; }
    public Instant getStartTime() { return startTime; }
    public Instant getEndTime() { return endTime; }
    public String getOrganizerId() { return organizerId; }
    public int getExtraCapacity() { return extraCapacity; }
    public boolean isExtraPlacesOpened() { return extraPlacesOpened; }
}
