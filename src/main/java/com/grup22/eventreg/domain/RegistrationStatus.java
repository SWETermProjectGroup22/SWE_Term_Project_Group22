package com.grup22.eventreg.domain;

/** Lifecycle states of a registration entry. ATTENDED and NO_SHOW are used from SR-10 on. */
public enum RegistrationStatus {
    REGISTERED,
    WAITLISTED,
    CANCELLED,
    ATTENDED,
    NO_SHOW
}
