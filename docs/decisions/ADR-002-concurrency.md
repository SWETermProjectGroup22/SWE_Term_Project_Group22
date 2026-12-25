# ADR-002: Concurrency control for capacity, duplicates, waiting list and promotion

**Status:** Accepted (13 Dec 2026). Proposed 10 Dec 2026 (Melisa). Option A decided by the whole team
(Yaren, Melisa, Egehan, Gökçe, Ege) at Flow Review #1 on 13 Dec 2026, section 14 of the Confluence
page "2026-12-13 Flow Review #1".

**Jira:** EVR-17. **Related requirements:** SR-3, SR-4, SR-5, SR-6, SR-8, SR-9, SR-11, SR-13, NFR-1, NFR-2; A5, A8, A9.

## Context

The foundation (EVR-10) and the first TDD cycles check the rules in the service layer with
"read, then write":

- SR-3 (`register`): `existsByEventIdAndStudentId`, then `save`.
- SR-4 (`register`): `countByEventIdAndStatus(REGISTERED)`, then `save`.
- SR-6 (planned): the waiting-list position follows request order (`requested_at`).
- SR-8 (planned): cancelling a Registered entry promotes the earliest Waitlisted entry in the same
  transaction.

The schema (`V1`) has no unique constraint on `registration (event_id, student_id)`, no lock and
no version column. Under PostgreSQL's default isolation (READ COMMITTED), two transactions running at
the same time can both read "one free place" or "no entry yet" and both insert. Possible results:

- more Registered entries than the capacity (breaks SR-4 and NFR-1: 100 concurrent requests on a
  10-place event must give exactly 10 Registered);
- two entries for the same student and event (breaks SR-3, e.g. a double click);
- a cancellation and a new registration both taking the freed place, or two cancellations
  promoting the same Waitlisted entry (breaks SR-8);
- two requests with the same `requested_at` and no defined waiting-list order (SR-6).

The rules themselves are already specified; this ADR decides only **how they stay true when
requests run concurrently**.

## Options

### A: Pessimistic lock on the event row

Every operation that changes the entries of an event (`register`, `cancel` with promotion, later
attendance) first reads the event with `SELECT … FOR UPDATE`
(`@Lock(LockModeType.PESSIMISTIC_WRITE)` on an `EventRepository` method). Requests for the same
event run one after another; requests for different events do not wait for each other.

- + All rules (SR-3, SR-4, SR-6, SR-8) stay in the service, as they are now, and become safe at
  once: the count, the duplicate check, the position and the promotion all happen while the lock
  is held.
- + No retry logic; the caller gets a normal answer (`REGISTERED`, `WAITLISTED`, `EVENT_FULL`).
- + Simple to explain and to test.
- − Requests for one popular event are serialised. With an MVP load (one club, tens to hundreds of
  requests) this is acceptable, but it must be checked in the NFR-2 measurement (p95 < 300 ms).
- − It works only if every code path that changes entries takes the lock first. A path that
  forgets it is a defect; tests must cover it.

### B: Database constraints only

The database enforces the rules: a unique constraint on `(event_id, student_id)` for SR-3; for SR-4
a counter column `registered_count` on `event` with `CHECK (registered_count <= capacity)`,
changed with an atomic `UPDATE … SET registered_count = registered_count + 1`.

- + The database guarantees the rule even if the service code has a bug.
- + No waiting on locks.
- − SR-4 needs a counter that must always match the entries (another source of defects), or a
  trigger.
- − SR-6 and SR-8 (pick the earliest Waitlisted entry and promote it) cannot be expressed as a
  simple constraint; they still need a lock or a retry.
- − A constraint violation arrives as a `DataIntegrityViolationException` that must be translated
  into the SR-14 error contract.

### C: Optimistic locking (`@Version`)

Add a `version` column to `event` and increase it on every change of its entries; a transaction
that read an old version fails at commit and is retried.

- + No locks held while the request is processed.
- − Under the NFR-1 workload (100 requests on one event) most transactions conflict, so the service
  needs a retry loop; many retries make response times unpredictable (NFR-2).
- − Retry logic is more code and more test cases than A.

## Proposed decision (for team approval)

**A, plus a unique constraint as a safety net for SR-3.**

1. `register` and `cancel` read the event with a pessimistic write lock before they check or change
   any entry of that event. Promotion (SR-8) happens inside the same transaction, while the lock is
   held.
   **`cancel` decides only on state read after the lock.** `cancel` receives only a
   `registrationId`, so it must find out which event to lock first. It reads only the `eventId` of
   the entry (e.g. a query that returns the event id, not the managed entity), locks the event, and
   then loads the registration **from the database** (a fresh query or `refresh`, not an object
   already held in the persistence context) and **checks its state** before it changes anything.
   An entry that is no longer Registered or Waitlisted (e.g. already Cancelled by a concurrent
   request) is rejected as an invalid transition (SR-11, US-5 AC5), and nobody is promoted.
   Without this, two concurrent cancellations of the same Registered entry can both see
   REGISTERED, and each promotes a Waitlisted entry: capacity + 1 Registered (breaks SR-4 and
   SR-8) although both took the lock (review of PR #11, 12 Dec).
2. A Flyway migration adds `UNIQUE (event_id, student_id)` on `registration`. Because a cancelled
   student may not register again (SR-3, decision of 9 Dec), all statuses count, so a plain unique
   constraint matches the rule. If it is violated anyway, the error is translated to
   `DUPLICATE_REGISTRATION`.
   This rests on working assumption **A5** (Requirements Lead decision of 9 Dec, to be confirmed
   with the client on 13 Dec). If the client allows a cancelled student to register again, the
   change goes through the Requirement Change Log and the constraint becomes a partial unique index
   (`WHERE status <> 'CANCELLED'`).
3. Waiting-list order (SR-6): order by `requested_at`, then by a database sequence column
   (`request_seq`) as a tie-breaker, so two requests at the same instant still have a defined order.
   With the lock in place, the sequence also follows the real order in which requests were handled.
   When this ADR is accepted, it settles **A9** (equal request times) in the Ambiguity and
   Assumption Log.
4. **The instant a request is received (SR-5, A8).** `register` reads the clock **before** it waits
   for the lock, and uses that one instant both for the deadline check and as `requested_at`. Time
   spent waiting for the lock therefore does not count against the student: a request received
   before or exactly at the deadline (A8) is not rejected because another request held the lock.
5. **The instants used by `cancel` (SR-9, SR-13), added 20 Dec.** `cancel` reads the clock **before**
   it waits for the lock and uses that instant for the SR-9 limit, so time spent waiting for the lock
   does not count against the caller (same reason as point 4). The time of the SR-13 records of a
   cancellation and its promotion is read **after** the lock, so these records follow the order in
   which the changes were made. Proposed by the Domain Lead, approved by the Requirements Lead
   (Egehan).
6. **Reads that need one snapshot (SR-12), added 24 Dec.** Reads that combine the event row with
   counts of its entries (the organizer summary, SR-12) run in one read-only REPEATABLE READ
   transaction, so both come from the same snapshot (review of PR #40, point 4; EVR-64). Not covered
   by a test: `EventSummaryIT` runs inside one test transaction, which `summarize` joins, so
   REPEATABLE READ is not applied there. Agreed with the Domain Lead (Melisa) on 21 Dec.

Reason: A keeps every rule in one place (the service), which the team already tests with TDD,
and it protects SR-4, SR-6 and SR-8 with one mechanism. B alone cannot cover promotion, and C adds
retries that make NFR-1 and NFR-2 harder to meet. The unique constraint costs one line and guards
the rule that matters most if a code path forgets the lock.

## Consequences

- New migration `V2__…` (constraint, `request_seq`); `V1` is not edited.
- `EventRepository` gets a locking read method; `RegistrationService.register` and `cancel` use it.
  `RegistrationRepository` gets a read of the event id of an entry, used by `cancel` before the lock.
- **Order of work:** promotion (SR-8, EVR-22) relies on the state check of SR-11 (Yaren) to reject
  a second cancellation of the same entry. If promotion is merged before the SR-11 check is in
  `cancel`, the double-cancel defect above is possible on `main`; so SR-11 goes first, or EVR-22
  adds the state check itself and SR-11 extends it.
- The concurrency card (EVR-26) also covers two concurrent cancellations of the same Registered
  entry with two Waitlisted entries: exactly one is promoted, the second cancellation is rejected
  (SR-11), and Registered never exceeds the capacity.
- The NFR-1 test runs 100 requests in parallel threads against Testcontainers PostgreSQL. It cannot
  use the class-level `@Transactional` rollback of the other tests (each thread needs its own
  committed transaction), so it cleans up its own data.
- The concurrency card (EVR-26: SR-4 concurrent part + NFR-1, with Gökçe) is written test-first: the
  parallel test is Red on the current code (overbooking), then Green with the lock.
- NFR-2 (p95 < 300 ms) is measured with the lock in place; if the threshold is missed, this ADR is
  revisited. The workload and environment for that measurement (in particular many concurrent
  requests for one event, the case the lock serialises) are agreed with the NFR-2 owner (Gökçe)
  before the measurement, so the revisit rule can actually be checked.
  Outcome: see Open points, closed 24 Dec.
- If SR-5 is reworded, it refers to the instant the request is received, as in Decision point 4.
- Decision point 5 is implemented on `main`: `cancel` reads the time for the SR-9 limit before the
  lock (EVR-48, PR #55, merged 22 Dec, a28105a) and the time of the SR-13 records after the lock
  (EVR-38, PR #46). `CancellationLockTimeLimitIT` checks both times.
- Decision point 6 is implemented on `main`: `EventSummaryService.summarize` (EVR-64, PR #59, merged
  21 Dec, 463d0a4). It takes no lock, so it does not wait for `register` or `cancel`.
- CR-1 (role-holder priority) changes *which* Waitlisted entry is promoted, not *how* it is
  protected; it uses the same lock. The two CR-1 operations that move entries into extra places,
  marking a role-holder (SR-16) and opening the extra places (SR-17), also lock the event row
  first.

## Open points

- Closed 13 Dec: team approval (Option A, see Status). A5 was kept after the client's answer and
  A8 was confirmed by the client (client meeting #2, 13 Dec); Decision points 2 and 4 stay as
  written.
- Closed 18 Dec: NFR-2 workload, agreed with the NFR-2 owner (Gökçe) in the comments of EVR-45. It
  replaces the answer given on PR #11 (13 Dec), which set case (b) at 100 concurrent clients.
  - Official, counted against the threshold: cases (a) and (b) of SRS section 9, with (b) at 50
    concurrent clients on one event; 3 runs each.
  - For information only: (b) once with 100 clients, and case (c), concurrent cancellations with
    promotion on one full event, after EVR-49 is on `main` (`cancel` takes the event lock from then
    on).
  - Every request also pays for the password check (HTTP Basic with BCrypt, SR-15), so a missed
    threshold is not automatically caused by the lock. A control run with 50 clients spread over 10
    events was requested on EVR-45 to separate the two before this ADR is revisited.
- Closed 24 Dec: NFR-2 was measured with the lock in place (EVR-45, main at fef9558, 23 Dec), and
  this ADR was revisited because case (b) missed the threshold (p95 < 300 ms).
  - (a) 10 clients, 10 events: p95 91, 86 and 88 ms; threshold met in 3 of 3 runs.
  - (b) 50 clients, one event: p95 434, 416 and 449 ms; threshold met in 0 of 3 runs.
  - Control, 50 clients, 10 events: p95 419 ms (one run). It also misses the threshold with the
    requests spread over 10 events, so the lock is probably not the main cause. The password check
    (BCrypt) of every request is the likely one; it was not measured separately.
  - The medians of (b) are higher than in the control run (271 to 287 ms against 220 ms). This can
    come from the lock or from the waiting-list work.
  - For information, one run each: (b) with 100 clients, p95 982 ms; (c) 50 concurrent cancellations
    with promotion, p95 517 ms. No request failed; every cancelled place was filled (50 promoted).
  - Decision (Checkpoint 5, 24 Dec): Option A stays. In every run of (b) the capacity held
    (50 Registered, 450 Waitlisted) and no request failed. The threshold is not changed; the missed
    case is a known limitation.
- Closed 13 Dec (Melisa and Yaren, EVR-22): the waiting-list position is computed, not stored.
  `request_seq` is an identity column that breaks ties of equal `requested_at` (A9). Since CR-1 the
  order starts with role-holders, then `requested_at`, then `request_seq`.
