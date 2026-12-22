# ADR-005: Place type of a registration (main place or extra place)

**Status:** Accepted (16 Dec 2026); amendment of 17 Dec to decision point 2, confirmed by the team at the replenishment on 17 Dec 2026, see the end. Proposed 16 Dec 2026 (Melisa). Option A accepted by the team at the stand-up on 16 Dec 2026.

**Jira:** EVR-27 (CR-1 1/4); used by EVR-28 (cycle 2), EVR-29, EVR-30.
**Related requirements:** SR-1, SR-4, SR-6, SR-8, SR-12, SR-16, SR-17, NFR-1; CR-1.
**Source of the rules:** Requirement Change Log CR-1; client meeting #2 (13 Dec 2026, G3–G6);
Confluence page "Decision Table — Place assignment (CR-1)" (rules R1–R5, C1–C6).

## Context

CR-1 gives each event two kinds of places: `capacity` main places and `extraCapacity` extra places
for role-holders, outside the capacity. The decision table decides the outcome by the **type of
place**:

- Registration: R1 gives a main place; R2 and R3 give an extra place.
- Cancellation: the outcome depends on whether the **freed** place was a main place (C1, C2) or an
  extra place (C3, C4, C5). For example, a freed main place goes to the first waiting entry even if
  it is not a role-holder (C2). A freed extra place stays free when the extra places are not opened
  (C5).

So for every Registered entry the system has to know which type of place the entry holds, and keep
that answer while the entry is Registered. Today `registration` has only `status`
(V1) and `request_seq` (V2). V3 (unique constraint, EVR-26) and V5 (`role_holder`, EVR-28) are in
review. V4 is reserved for EVR-27.

This ADR decides **how the place type is represented**. It does not change any rule of the decision
table.

## Options

### A: Stored place type on the registration

New column `registration.place` (`MAIN` / `EXTRA`), set when an entry becomes Registered
(registration R1–R3, marking R2, promotion C1–C4, opening extra places SR-17). Java: enum
`PlaceType { MAIN, EXTRA }` on `Registration`.

- + C1–C5 read the type of the freed place directly from the cancelled row.
- + SR-4 becomes two simple counts under the event lock (ADR-002): Registered entries in `MAIN`
  ≤ `capacity` and in `EXTRA` ≤ `extraCapacity`.
- + SR-12 (organizer summary) and the demo can show main and extra counts without computing them.
- + The type stays on the row after Cancelled / Attended / NoShow, so the history (SR-13) shows which
  place was freed.
- − One more column that must always be set correctly; a code path that forgets it is a defect.
  A database check (below) and tests guard it.

### B: Derived from the counts, no stored type

No new column. The type is computed: the first `capacity` Registered entries (by `request_seq`)
hold main places, the rest extra places.

- + No schema change apart from `extra_capacity`.
- − The type of the freed place is not known at cancellation. If a main-place holder cancels while
  extra places are taken, the computed answer "moves" an extra-place holder into a main place, and
  the freed place counts as extra: C5 (stays free) is applied instead of C2 (first waiting entry
  promoted). **That contradicts the decision table.**
- − Every count needs an ordered query; harder to test and to explain.

### C: Derived, plus an "upgrade" rule

As B, but when a main place is freed while extra places are taken, the first extra-place holder is
moved into the main place, and the freed extra place is handled by C3–C5.

- − This is a **new rule** that the client has not asked for and the decision table does not have.
  It may only come through the Requirement Change Log, not through a design choice.

## Decision

**A: stored place type.**

1. Migration `V4` (EVR-27) adds `event.extra_capacity INTEGER NOT NULL` with
   `CHECK (extra_capacity >= 0)`, and `registration.place VARCHAR(5)` with
   `CHECK (place IN ('MAIN', 'EXTRA'))`. Existing rows: `extra_capacity = 0`; Registered,
   Attended and NoShow entries get `place = 'MAIN'` (before CR-1 there were only main places), so
   the migration is backward compatible.
2. Database checks: a Waitlisted entry has no place
   (`CHECK (status <> 'WAITLISTED' OR place IS NULL)`), and a Registered, Attended or NoShow entry
   always has one (`CHECK (status NOT IN ('REGISTERED', 'ATTENDED', 'NO_SHOW') OR place IS NOT NULL)`).
   An entry cancelled from Registered keeps its place; one cancelled from Waitlisted has none.
3. SR-4 under the event lock (ADR-002): `count(REGISTERED, MAIN) < capacity` for a main place,
   `count(REGISTERED, EXTRA) < extraCapacity` for an extra place. NFR-1 is re-run after EVR-27 with
   extra places (plan of the second increment).
4. Cancellation reads `place` of the cancelled entry **after** the lock and the state check
   (ADR-002 point 1) and applies C1–C6; the promoted entry gets the same `place`.
5. The API returns `place` for Registered entries (with EVR-31), next to `status` and `position`.

Reason: only A gives the outcome the decision table asks for in C2 and C5 without adding a rule; it
keeps every check in the service under the same lock (ADR-002) and is easy to test, one test per
rule (R1–R5, C1–C6).

## Consequences

- EVR-27: V4 as above; `Event.extraCapacity`; `Registration.place`; AC2 asserts `place = MAIN`,
  AC3 asserts the extra count stays 0.
- `POST /api/events` gets `extraCapacity` (EVR-27 AC4). `scripts/smoke-test.sh` and the README
  example are updated in the same PR, otherwise `deploy-test` fails.
- EVR-28 cycle 2 (R2, marking a Waitlisted role-holder), EVR-29 (SR-6 order) and EVR-30 (C1–C6,
  SR-17) set or read `place`; none of them needs another migration for it.
- Class diagram v0.2 (18 Dec): `PlaceType` enum, `Registration.place`, `Event.extraCapacity`.
- Migration order stays V3 (EVR-26) → V4 (EVR-27) → V5 (EVR-28).

## Open points

- Closed on 22 Dec 2026: `place` is kept on a Cancelled entry, for the SR-13 history (confirmed by the
  SR-13 owner, Ege, in the review of PR #64).

## Amendment (17 Dec 2026, Melisa, EVR-27) - confirmed by the team at the replenishment on 17 Dec 2026

Record: the team confirmed the amendment orally at the replenishment on 17 Dec 2026. This line was
first added on 21 Dec 2026 by the author of the amendment, from her own memory of the meeting. Ege
confirmed it in the review of PR #64 and added it on 22 Dec 2026 to the Decisions list of the page
"2026-12-17 Replenishment - agenda proposal" (item 4, marked as added later).

Decision point 2 said that the database requires a Waitlisted entry to have no place. V4 does not
add that check. Reason: release v0.1.0 does not know the new columns, and the rollback rehearsal
(NFR-5) returns to it on a database already migrated to V4. So that v0.1.0 can still insert entries
(promise in the review of PR #37, 16 Dec), `place` has the default `MAIN` and `extra_capacity` the
default 0. A default cannot depend on the status, so an entry that v0.1.0 stores as Waitlisted gets
`MAIN`; with the check it would be rejected.

- Kept: `place IN ('MAIN', 'EXTRA')`, and Registered, Attended and NoShow entries always have a place.
- The application stores no place (NULL) for a Waitlisted entry, and the migration sets NULL on the
  existing Waitlisted rows.
- Rule for every later card (EVR-28, EVR-29, EVR-30, EVR-49): read `place` only of an entry that
  holds or freed a place, i.e. after the state check (decision point 4); a promotion always sets it.
  So a Waitlisted entry written by v0.1.0 with `MAIN` changes no outcome of the decision table.

Alternative not taken: keep the check and accept that v0.1.0 cannot register students after a
rollback. That breaks the rollback rehearsal and the promise in PR #37.
