-- EVR-10: tables for the first increment.
-- No business-rule constraints here (capacity, deadline, duplicates): those rules are
-- added test-first by their owners (SR-1 to SR-8); database guards are decided in ADR-002.

CREATE TABLE event (
    id                    UUID                     PRIMARY KEY,
    title                 VARCHAR(200)             NOT NULL,
    capacity              INTEGER                  NOT NULL,
    registration_deadline TIMESTAMP WITH TIME ZONE NOT NULL,
    start_time            TIMESTAMP WITH TIME ZONE NOT NULL,
    end_time              TIMESTAMP WITH TIME ZONE NOT NULL,
    organizer_id          VARCHAR(64)              NOT NULL
);

CREATE TABLE registration (
    id           UUID                     PRIMARY KEY,
    event_id     UUID                     NOT NULL REFERENCES event (id),
    student_id   VARCHAR(64)              NOT NULL,
    status       VARCHAR(20)              NOT NULL,
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_registration_event ON registration (event_id);
