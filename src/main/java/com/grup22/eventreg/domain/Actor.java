package com.grup22.eventreg.domain;

/**
 * The caller of an operation: an id and a role. Services take the actor as a parameter and do not
 * read any security context, so rules such as SR-7 stay testable without HTTP.
 * How the API identifies the caller is decided by EVR-19 (ADR-003).
 */
public record Actor(String id, Role role) {

    public enum Role {
        ORGANIZER,
        STUDENT
    }
}
