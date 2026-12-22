package com.grup22.eventreg.domain;

import com.grup22.eventreg.error.DomainException;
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
 * Allowed state changes: {@link RegistrationStatus#canChangeTo} (SR-11). Who may cancel: RegistrationService (SR-7).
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

    /**
     * ADR-005: MAIN or EXTRA for an entry that holds a place (Registered, Attended, NoShow; a
     * cancelled entry keeps the place it freed); null for a Waitlisted entry.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "place")
    private PlaceType place;

    protected Registration() {
        // for JPA
    }

    public Registration(UUID eventId, String studentId, RegistrationStatus status, PlaceType place,
                        Instant requestedAt) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.studentId = studentId;
        this.status = status;
        this.place = place;
        this.requestedAt = requestedAt;
    }

    /**
     * Marks the entry as cancelled. SR-11: only a Registered or Waitlisted entry can be cancelled;
     * the check is here, so every path that cancels an entry goes through it. Who may cancel (SR-7)
     * is checked by the service before this method is called.
     */
    public void cancel() {
        checkCanChangeTo(RegistrationStatus.CANCELLED);
        this.status = RegistrationStatus.CANCELLED;
    }

    /**
     * SR-10: records the attendance result (ATTENDED or NO_SHOW). SR-11: only a Registered entry can
     * change to these states; the time window and the role are checked by the service and the role table.
     */
    public void markAttendance(RegistrationStatus result) {
        checkCanChangeTo(result);
        this.status = result;
    }

    /**
     * SR-11: rejects a change that the state model does not allow, without changing the entry.
     * Public so that a service can check the state before its own rules (e.g. SR-9 after SR-11).
     */
    public void checkCanChangeTo(RegistrationStatus next) {
        if (!status.canChangeTo(next)) {
            throw new DomainException("INVALID_STATE_TRANSITION",
                    "Entry " + id + " cannot change from " + status + " to " + next);
        }
    }

    /**
     * SR-8: a Waitlisted entry takes the place freed by a cancelled Registered entry.
     * SR-11: only a Waitlisted entry can be promoted.
     * ADR-005 point 4: the promoted entry gets the type of the freed place.
     */
    public void promote(PlaceType freedPlace) {
        checkCanChangeTo(RegistrationStatus.REGISTERED);
        this.status = RegistrationStatus.REGISTERED;
        this.place = freedPlace;
    }

    public UUID getId() { return id; }
    public UUID getEventId() { return eventId; }
    public String getStudentId() { return studentId; }
    public RegistrationStatus getStatus() { return status; }
    public Instant getRequestedAt() { return requestedAt; }
    public boolean isRoleHolder() { return roleHolder; }

    /**
     * SR-16: marks the entry as a role-holder. The status does not change here: a Registered entry keeps
     * its place (AC3); the service gives a Waitlisted entry a free extra place with promote() (AC1).
     */
    public void markAsRoleHolder() {
        this.roleHolder = true;
    }

    public PlaceType getPlace() { return place; }
}
