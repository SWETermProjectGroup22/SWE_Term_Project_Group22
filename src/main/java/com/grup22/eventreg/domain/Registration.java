package com.grup22.eventreg.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A student's entry for an event. Rows are never deleted: cancelling changes the status.
 * Which transitions are allowed (SR-11) and who may cancel (SR-7) are added test-first.
 */
@Entity
@Table(name = "registration")
public class Registration {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "student_id", nullable = false)
    private String studentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RegistrationStatus status;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    /** SR-16 (CR-1): set by an Organizer; false for every new entry. */
    @Column(name = "role_holder", nullable = false)
    private boolean roleHolder;

    protected Registration() {
        // for JPA
    }

    public Registration(UUID eventId, String studentId, RegistrationStatus status, Instant requestedAt) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.studentId = studentId;
        this.status = status;
        this.requestedAt = requestedAt;
    }

    /** Marks the entry as cancelled. No rule checks yet (SR-7, SR-9, SR-11 add them). */
    public void cancel() {
        this.status = RegistrationStatus.CANCELLED;
    }

    public UUID getId() { return id; }
    public UUID getEventId() { return eventId; }
    public String getStudentId() { return studentId; }
    public RegistrationStatus getStatus() { return status; }
    public Instant getRequestedAt() { return requestedAt; }
    public boolean isRoleHolder() { return roleHolder; }

    /**
     * SR-16: marks the entry as a role-holder. The status does not change: a Registered entry keeps
     * its place (AC3). Taking a free extra place (AC1) is added with the extra quota (EVR-27).
     */
    public void markAsRoleHolder() {
        this.roleHolder = true;
    }
}
