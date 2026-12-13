# ADR-001: Kanban as the primary method

**Status:** Accepted (decided at team meeting 1 on 5 Nov 2026, recorded on 6 Dec 2026; method reported to the instructor on 9 Dec 2026 (Teams message, EVR-5), who replied "OK")

## Context

The team has five members and works on Topic 3 (Campus Event Registration and Waiting List).
The work items are rule-based (capacity, registration deadline, waiting list, promotion,
cancellation) and vary in size. The client is a student society; its feedback will arrive
irregularly over the exam and holiday period. The course guideline allows Scrum, Kanban or XP;
Kanban is allowed for teams of three to five members.

## Decision

Use Kanban: continuous flow with an explicit workflow (Backlog, Ready, In Progress, In Review, Done),
WIP limits, entry/exit policies, a blocked-work policy and flow metrics (WIP, throughput,
cycle time, work item age). Board policies, WIP limits and the Definition of Done are recorded in
Confluence ("Board Policies", "Definition of Done").

The six course checkpoints are kept and mapped to 9, 13, 18 (progress report), 22, 24 and
27 Dec 2026 (final); the official submission deadline is 1 Jan 2027, 23:59.

## Alternatives considered

- **Scrum:** fixed two-week Sprints fit poorly with client feedback that arrives at irregular
  times and with work items of very different size; Sprint events also add overhead for a
  five-person team in a six-week project.
- **XP:** pairing records for representative sessions add overhead in a short project window.

## Consequences

- No Sprint events; evidence is shown at the checkpoints and in the weekly flow reviews.
- TDD, CI, requirements, change and delivery evidence are unchanged.
- The team must track WIP limit breaches and explain at least one bottleneck with the action taken.

## Revision 1: compressed schedule (7 Dec 2026)

**Decided at:** kickoff meeting, 7 Dec 2026 (all team members).

**Reason:** final exams start at the beginning of January.

**Change:** the method stays Kanban. The team's internal targets move earlier:

| Milestone | Original plan | Revised target |
|---|---|---|
| Code freeze + release `v1.0.0` | 31 Dec 2026 | 22 Dec 2026 |
| All work done, including the final report | 31 Dec 2026 | 27 Dec 2026 |
| Buffer | none | 28–31 Dec 2026 |
| Submission | 1 Jan 2027, 23:59 | 1 Jan 2027, 23:59 |

**Consequences:** work planned after 22 Dec (rollback rehearsal, independent setup, usability
session) is finished as non-code work between 23 and 27 Dec. After the freeze only critical
defects are fixed, through a reviewed PR, as a `v1.0.x` patch recorded in the defect log.
