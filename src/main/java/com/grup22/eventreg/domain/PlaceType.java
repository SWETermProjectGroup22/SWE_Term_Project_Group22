package com.grup22.eventreg.domain;

/**
 * ADR-005: the type of place a Registered entry holds. MAIN places count against the capacity,
 * EXTRA places against the extra quota of CR-1 (decision table R1-R5, C1-C6).
 */
public enum PlaceType {
    MAIN,
    EXTRA
}
