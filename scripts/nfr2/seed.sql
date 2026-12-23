-- Stored before every run: 20 events (their 2,000 synthetic entries are registered through the API by
-- load.js, MODE=preload), one warm-up event and the target events. Ids are fixed, so the load script knows them.
CREATE FUNCTION add_event(id text, cap int) RETURNS void LANGUAGE sql AS $$
  INSERT INTO event (id, title, capacity, registration_deadline, start_time, end_time, organizer_id)
  VALUES (id::uuid, 'NFR-2 event', cap, now() + interval '5 days', now() + interval '7 days',
          now() + interval '7 days 3 hours', 'ORG-01') $$;
CREATE FUNCTION add_entries(ev text, students text, first int, last int, cap int) RETURNS void LANGUAGE sql AS $$
  WITH e AS (INSERT INTO registration (id, event_id, student_id, status, requested_at, place)
    SELECT CASE WHEN students = 'cancel' THEN ('00000000-0000-0000-0003-' || lpad(n::text, 12, '0'))::uuid
                ELSE gen_random_uuid() END,
           ev::uuid, CASE WHEN students = 'cancel' THEN 'S-' || (10000 + n) ELSE 'SEED-' || n END,
           CASE WHEN n - first < cap THEN 'REGISTERED' ELSE 'WAITLISTED' END,
           now() - interval '1 day' + n * interval '1 second',
           CASE WHEN n - first < cap THEN 'MAIN' END
    FROM generate_series(first, last) n RETURNING id, status, student_id, requested_at)
  INSERT INTO state_change (id, registration_id, new_status, changed_at, actor_id)
  SELECT gen_random_uuid(), id, status, requested_at, student_id FROM e $$;
SELECT add_event('00000000-0000-0000-0001-' || lpad(n::text, 12, '0'), 50) FROM generate_series(1, 20) n;
SELECT add_event('00000000-0000-0000-0002-' || lpad(n::text, 12, '0'), 50) FROM generate_series(0, 9) n; -- targets
SELECT add_event('00000000-0000-0000-0009-000000000000', 50); -- warm-up
SELECT add_event('00000000-0000-0000-0004-000000000000', 50); -- case (c): full, 50 waiting
SELECT add_entries('00000000-0000-0000-0004-000000000000', 'cancel', 0, 99, 50);
ANALYZE;
