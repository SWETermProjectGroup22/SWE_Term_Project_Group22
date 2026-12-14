-- EVR-26 Part B / SR-3, ADR-002 Decision point 2: at most one entry per student and event.
-- All statuses count, including CANCELLED, because a cancelled student may not register again
-- (A5, Requirements Lead decision of 9 Dec; not contradicted by the client on 13 Dec, G13).
-- The service check and the event lock (EVR-26 Part A) normally stop a repeated request first;
-- this constraint is the database guard. A violation is answered as 409 DUPLICATE_REGISTRATION
-- (GlobalExceptionHandler). Migration numbers agreed on 13 Dec: V3 here, V4 extra quota (EVR-27).

ALTER TABLE registration
    ADD CONSTRAINT uq_registration_event_student UNIQUE (event_id, student_id);
