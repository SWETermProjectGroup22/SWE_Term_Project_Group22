-- EVR-27 / CR-1 (1/4), ADR-005: extra quota on events and the place type of an entry.
-- Migration order agreed on 13 Dec: V3 unique constraint (EVR-26), V4 here, V5 role_holder (EVR-28).
--
-- Rollback to v0.1.0 (NFR-5): v0.1.0 does not know these columns and leaves them out of its INSERTs.
-- Both columns therefore have a DEFAULT, so v0.1.0 can still create events and entries on a database
-- migrated to V4 (promise in the review of PR #37, 16 Dec). Before CR-1 every place was a main place,
-- so MAIN is the right value for the rows v0.1.0 writes. Because of that default, the database does
-- not require a Waitlisted entry to have no place (ADR-005 amendment of 17 Dec): the application
-- stores NULL for Waitlisted entries and reads the place only of entries that hold one.

ALTER TABLE event
    ADD COLUMN extra_capacity INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_event_extra_capacity CHECK (extra_capacity >= 0);

-- Existing Registered, Attended and NoShow rows get MAIN from the default (backward compatible,
-- ADR-005 decision point 1). Existing Waitlisted and Cancelled rows also get MAIN; this is harmless,
-- see above.
ALTER TABLE registration
    ADD COLUMN place VARCHAR(5) DEFAULT 'MAIN',
    ADD CONSTRAINT chk_registration_place CHECK (place IN ('MAIN', 'EXTRA')),
    ADD CONSTRAINT chk_registration_place_held
        CHECK (status NOT IN ('REGISTERED', 'ATTENDED', 'NO_SHOW') OR place IS NOT NULL);

-- New Waitlisted entries are stored with NULL by the application, so the existing ones match them.
UPDATE registration SET place = NULL WHERE status = 'WAITLISTED';
