# TDD evidence

One entry per selected Red-Green-Refactor cycle. Every member contributes at least one.

| Field | Content |
|---|---|
| Work item and test | EVR-n, test name |
| Author(s) | name (pair: both and roles) |
| Red | commit SHA, tag `tdd/EVR-n-red`, failing test output (file or CI link); why the failure shows missing behaviour |
| Green | commit SHA, passing output |
| Refactor | commit SHA, or why no refactoring was needed |

## EVR-20 · SR-1: reject an event whose capacity is not a positive integer

| Field | Content |
|---|---|
| Work item and test | EVR-20, `EventCapacityIT` (`rejectsAnEventWithZeroCapacity`, `rejectsAnEventWithNegativeCapacity`, `acceptsAnEventWithCapacityOne`) |
| Author(s) | Ege |
| Red | `bcff0c0`, tag `tdd/EVR-20-red`, [CI run 48390924314](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48390924314) (failure). `Tests run: 3, Failures: 2`: both rejection tests fail with "Expecting code to raise a throwable". The code compiled and the boundary test (capacity 1) passed, so the failure was not a compile or environment error: `EventService.createEvent` stored events with capacity 0 and -1, i.e. the SR-1 rule was missing. |
| Green | `5bd996f`, guard `capacity <= 0` -> `DomainException("CAPACITY_INVALID")` before saving; [CI run 48392090619](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48392090619) (success), `Tests run: 3, Failures: 0` in `EventCapacityIT`. |
| Refactor | None: the change is a single guard clause at the start of `createEvent`; there is no duplication or unclear naming to improve. |
