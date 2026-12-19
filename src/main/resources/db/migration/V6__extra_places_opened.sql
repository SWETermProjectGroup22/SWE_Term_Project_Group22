-- EVR-30 / CR-1 (4/4), SR-17: whether an Organizer has opened the unused extra places of an event.
-- V5 is role_holder (EVR-28, PR #25) and has to be merged first.
--
-- Extra places are not opened when an event is created (decision table rule R4). The DEFAULT also
-- keeps the rollback to v0.1.0 possible (NFR-5, like V4): v0.1.0 leaves this column out of its INSERTs.

ALTER TABLE event
    ADD COLUMN extra_places_opened BOOLEAN NOT NULL DEFAULT FALSE;
