-- EVR-28 / SR-16 (CR-1): an Organizer marks an entry as a role-holder.
-- Backward compatible: existing rows and inserts from older code get FALSE (needed for the
-- rollback rehearsal, NFR-5). V3 (EVR-26) and V4 (EVR-27) are reserved, see V2.

ALTER TABLE registration
    ADD COLUMN role_holder BOOLEAN NOT NULL DEFAULT FALSE;
