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

## EVR-13 · SR-4: registered entries never exceed capacity (sequential part)

| Field | Content |
|---|---|
| Work item and test | EVR-13, `RegistrationCapacityIT` (`firstRequestIsRegisteredWhilePlacesAreFree`, `requestForTheLastFreePlaceIsRegistered`, `requestWhenTheEventIsFullIsNotRegistered`) |
| Author(s) | Ege |
| Red | `c4e0150`, tag `tdd/EVR-13-red`, [CI run 48392682475](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48392682475) (failure). `requestWhenTheEventIsFullIsNotRegistered` fails with `expected: 2L but was: 3L`: on an event with capacity 2 the third student was stored as REGISTERED, i.e. the capacity limit was missing. The other two tests passed, so it was not a compile or environment error. |
| Green | `5dd4f45`, `register` counts REGISTERED entries of the event (`countByEventIdAndStatus`) and throws `DomainException("EVENT_FULL")` when the count has reached capacity; [CI run 48392924088](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48392924088) (success). |
| Refactor | None: one guard and one derived repository query; the full-event test asserts only "not REGISTERED + count unchanged" so SR-6 can turn the rejection into a WAITLISTED entry without changing it. Concurrency is out of scope (ADR-002). |

## EVR-12 · SR-3: reject a repeated registration request

| Field | Content |
|---|---|
| Work item and test | EVR-12, `DuplicateRegistrationIT` (`secondRequestWhileRegisteredIsRejected`, `requestAfterCancellationIsRejected`, `differentStudentIsAccepted`) |
| Author(s) | Ege |
| Red | `a30f2f6`, tag `tdd/EVR-12-red`, [CI run 48395678562](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48395678562) (failure). Both rejection tests fail with "Expecting code to raise a throwable": the service stored a second entry for the same student and event, i.e. the rule was missing. `differentStudentIsAccepted` passed, so it was not a compile or environment error. |
| Green | `028d287`, `register` throws `DomainException("DUPLICATE_REGISTRATION")` when the student already has any entry for the event (`existsByEventIdAndStudentId`, CANCELLED included per the 9 Dec decision); [CI run 48395904861](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48395904861) (success). |
| Refactor | None: one guard and one derived repository query. The WAITLISTED case is added when SR-6 (EVR-22) is on main. |

## EVR-11 · SR-14: invalid requests return an error code and message and do not change stored data

| Field | Content |
|---|---|
| Work item and test | EVR-11, `ApiErrorContractIT` (9 tests: 400 `VALIDATION_ERROR` / `MALFORMED_REQUEST` / `CAPACITY_INVALID`, 404 `NOT_FOUND`, 409 `DUPLICATE_REGISTRATION` / `EVENT_FULL`; each checks status, code, a non-empty message and that the stored row count did not change) |
| Author(s) | Gökçe |
| Red | `25b91d8`, tag `tdd/EVR-11-red`, [CI run 48820363392](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48820363392) (failure). `Tests run: 9, Failures: 6, Errors: 1`: duplicate and full-event requests returned 400 instead of 409; an event without a title and a registration without `studentId` were accepted with 201; an event without a capacity threw a NullPointerException; unreadable JSON and a non-UUID id returned Spring's default 400 with no `code`. The `CAPACITY_INVALID` and `NOT_FOUND` tests passed and the 13 other tests stayed green, so the failure was not a compile or environment error: the API had no error contract for these cases. |
| Green | `d159b98`, `@Valid` with `@NotBlank`/`@NotNull` on the request records (required fields = NOT NULL columns); `GlobalExceptionHandler` maps validation and type-mismatch errors to `VALIDATION_ERROR`, unreadable JSON to `MALFORMED_REQUEST` (parser detail not echoed), and `DUPLICATE_REGISTRATION`/`EVENT_FULL` to 409; [CI run 48821731616](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48821731616) (success), `Tests run: 22, Failures: 0`. |
| Refactor | None: the handler already has one method per exception type and a shared `error(...)` helper; the conflict codes are a single named set, so new rule codes (SR-5, SR-7, SR-9, SR-11) are added in one place. |
