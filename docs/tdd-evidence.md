# TDD evidence

One entry per selected Red-Green-Refactor cycle. Every member contributes at least one.

| Field | Content |
|---|---|
| Work item and test | EVR-n, test name |
| Author(s) | name (pair: both and roles) |
| Red | commit SHA, tag `tdd/EVR-n-red`, failing test output (file or CI link); why the failure shows missing behaviour |
| Green | commit SHA, passing output |
| Refactor | commit SHA, or why no refactoring was needed |

## EVR-13 · SR-4: registered entries never exceed capacity (sequential part)

| Field | Content |
|---|---|
| Work item and test | EVR-13, `RegistrationCapacityIT` (`firstRequestIsRegisteredWhilePlacesAreFree`, `requestForTheLastFreePlaceIsRegistered`, `requestWhenTheEventIsFullIsNotRegistered`) |
| Author(s) | Ege |
| Red | `c4e0150`, tag `tdd/EVR-13-red`, [CI run 48392682475](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48392682475) (failure). `requestWhenTheEventIsFullIsNotRegistered` fails with `expected: 2L but was: 3L`: on an event with capacity 2 the third student was stored as REGISTERED, i.e. the capacity limit was missing. The other two tests passed, so it was not a compile or environment error. |
| Green | `5dd4f45`, `register` counts REGISTERED entries of the event (`countByEventIdAndStatus`) and throws `DomainException("EVENT_FULL")` when the count has reached capacity; [CI run 48392924088](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48392924088) (success). |
| Refactor | None: one guard and one derived repository query; the full-event test asserts only "not REGISTERED + count unchanged" so SR-6 can turn the rejection into a WAITLISTED entry without changing it. Concurrency is out of scope (ADR-002). |
