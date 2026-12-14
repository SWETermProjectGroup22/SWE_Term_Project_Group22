-- EVR-22 / SR-6: handling order of registration requests.
-- The waiting-list position is computed, not stored: entries are ordered by requested_at, then by
-- request_seq, which breaks ties between requests with the same request time (A9; ADR-002 decision
-- point 3; decision of 13 Dec on EVR-22). Assigned by the database when the row is inserted.
-- Migration numbers agreed on 13 Dec: V2 request_seq (EVR-22), V3 unique constraint (EVR-26),
-- V4 extra quota (EVR-27).

ALTER TABLE registration
    ADD COLUMN request_seq BIGINT GENERATED ALWAYS AS IDENTITY;
