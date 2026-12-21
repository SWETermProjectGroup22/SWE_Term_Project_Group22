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
 * SR-13 (EVR-38): one recorded change of an entry's state. The previous state is null for a new entry.
 * An automatic promotion has the actor {@link #SYSTEM} and a cause (A22); the cause is null otherwise.
 * Only synthetic ids are stored.
 */
@Entity
@Table(name = "state_change")
public class StateChange {

    /** Actor of a change the system makes by itself, e.g. a promotion (A22). */
    public static final String SYSTEM = "SYSTEM";

    @Id
    private UUID id;

    @Column(name = "registration_id", nullable = false)
    private UUID registrationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status")
    private RegistrationStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", nullable = false)
    private RegistrationStatus newStatus;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    @Column(name = "actor_id", nullable = false)
    private String actorId;

    @Column(name = "cause")
    private String cause;

    protected StateChange() {
        // for JPA
    }

    public StateChange(UUID registrationId, RegistrationStatus previousStatus, RegistrationStatus newStatus,
                       Instant changedAt, String actorId, String cause) {
        this.id = UUID.randomUUID();
        this.registrationId = registrationId;
        this.previousStatus = previousStatus;
        this.newStatus = newStatus;
        this.changedAt = changedAt;
        this.actorId = actorId;
        this.cause = cause;
    }

    public UUID getId() { return id; }
    public UUID getRegistrationId() { return registrationId; }
    public RegistrationStatus getPreviousStatus() { return previousStatus; }
    public RegistrationStatus getNewStatus() { return newStatus; }
    public Instant getChangedAt() { return changedAt; }
    public String getActorId() { return actorId; }
    public String getCause() { return cause; }
}
