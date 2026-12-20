-- EVR-38 / SR-13 (A22): every change of an entry's state is recorded with the previous state, the new
-- state, the time and the actor. An automatic promotion has the actor SYSTEM and a cause naming the
-- triggering operation and its actor; the cause is empty for every other change.
-- Number: V5 is role_holder (EVR-28, PR #25) and V6 is extra_places_opened (EVR-30, PR #45), so this is V7.
--
-- actor_id is VARCHAR(64) like student_id and organizer_id in V1, so every accepted id fits (review of #46).
--
-- Rollback to v0.1.0 (NFR-5): a new table that v0.1.0 does not know; it neither reads nor writes it.

CREATE TABLE state_change (
    id              UUID         PRIMARY KEY,
    registration_id UUID         NOT NULL REFERENCES registration (id),
    previous_status VARCHAR(20),
    new_status      VARCHAR(20)  NOT NULL,
    changed_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    actor_id        VARCHAR(64)  NOT NULL,
    cause           VARCHAR(200)
);

CREATE INDEX idx_state_change_registration ON state_change (registration_id);
