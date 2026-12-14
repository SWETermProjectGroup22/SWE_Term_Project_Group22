package com.grup22.eventreg.domain;

/** Lifecycle states of a registration entry. ATTENDED and NO_SHOW are used from SR-10 on. */
public enum RegistrationStatus {
    REGISTERED,
    WAITLISTED,
    CANCELLED,
    ATTENDED,
    NO_SHOW;

    /**
     * SR-11: whether the state model allows an entry in this state to change to {@code next}.
     * Allowed: Waitlisted -> Registered (promotion, SR-8); Waitlisted or Registered -> Cancelled;
     * Registered -> Attended or NoShow (SR-10). Cancelled, Attended and NoShow are final.
     */
    public boolean canChangeTo(RegistrationStatus next) {
        return switch (this) {
            case WAITLISTED -> next == REGISTERED || next == CANCELLED;
            case REGISTERED -> next == CANCELLED || next == ATTENDED || next == NO_SHOW;
            case CANCELLED, ATTENDED, NO_SHOW -> false;
        };
    }
}
