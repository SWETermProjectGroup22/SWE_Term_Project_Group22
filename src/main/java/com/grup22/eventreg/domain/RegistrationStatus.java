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
     * Skeleton for the Red test of EVR-41: allows every change, the rule is added test-first.
     */
    public boolean canChangeTo(RegistrationStatus next) {
        return true;
    }
}
