# ADR-001: Kanban as the primary method

**Status:** Proposed (6 Dec 2026)
<!-- When the instructor replies: change to "Accepted (<date>)" and fill in the confirmation below. -->

## Context

The team (5 members) registered with Scrum. The course guideline requires Scrum teams to complete
three consecutive two-week Sprints. Our project runs from 6 Dec 2026 to 1 Jan 2027 (27 days, within
the six-week maximum), which cannot hold three two-week Sprints.

Kanban also suits the work itself: items are rule-based and vary in size, and client feedback will
arrive irregularly over the holiday period, so continuous flow with WIP limits fits better than
fixed Sprints.

## Decision

Use Kanban (allowed for 3-5 members): continuous flow with an explicit workflow, WIP limits,
entry/exit policies, a blocked-work policy and flow metrics (WIP, throughput, cycle time,
work item age).

The six course checkpoints are kept and mapped to 9, 13, 18 (progress report), 22, 27 and
31 Dec (final; submission 1 Jan).

Board policies, WIP limits and the Definition of Done are recorded in Confluence
("Board Policies", "Definition of Done").

## Alternatives considered

- **Scrum with shortened Sprints:** conflicts with the two-week Sprint rule in the guideline.
- **XP:** pairing records add overhead in a short window.

## Consequences

- No Sprint events; evidence is shown at checkpoints and in weekly flow reviews instead.
- TDD, CI, requirements, change and delivery evidence are unchanged.
- The team must track WIP breaches and explain at least one bottleneck with the action taken.

## Revision 1 — compressed schedule (7 Dec 2026)

**Decided at:** Kickoff meeting, 7 Dec 2026 (decision D5, owner: all team members).
See the Confluence page "2026-12-07 Kickoff Meeting Notes".

**Reason:** The project period overlaps with final exams at the beginning of January.

**Change:** The method stays Kanban. The team's internal targets move earlier:

| Milestone | Original plan | Revised target |
|---|---|---|
| Code freeze + release `v1.0.0` | 31 Dec 2026 | 22 Dec 2026 |
| All work done, including the final report | 31 Dec 2026 | 27 Dec 2026 |
| Buffer | — | 28–31 Dec 2026 |
| Submission | 1 Jan 2027 | 1 Jan 2027, 23:59 |

**Consequences:** Work planned after 22 Dec in the team guide (e.g. release, rollback rehearsal,
independent setup) must be finished before the code freeze or moved into the buffer as
non-code work. The team guide and the roadmap are updated to the revised dates.

## Instructor confirmation

- Date: <!-- yyyy-mm-dd -->
- Channel: <!-- e-mail / LMS / in class -->
- Short quote: <!-- instructor's own words -->
