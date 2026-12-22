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

## EVR-14 · SR-2: reject an event whose registration deadline is not before its start time

| Field | Content |
|---|---|
| Work item and test | EVR-14, `EventDeadlineIT` (`rejectsAnEventWhoseDeadlineEqualsTheStartTime`, `rejectsAnEventWhoseDeadlineIsAfterTheStartTime`, `acceptsAnEventWhoseDeadlineIsOneSecondBeforeTheStartTime`) |
| Author(s) | Egehan |
| Red | `48fb5c2`, tag `tdd/EVR-14-red-sr2`, [CI run 48545942614](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48545942614) (failure). `Tests run: 3, Failures: 2`: both rejection tests fail with "Expecting code to raise a throwable". The code compiled and the accept test (deadline one second before the start) passed, so the failure was not a compile or environment error: `EventService.createEvent` stored events whose deadline was equal to or after the start time, i.e. the SR-2 rule was missing. |
| Green | `91092f7`, guard `!registrationDeadline.isBefore(startTime)` -> `DomainException("DEADLINE_NOT_BEFORE_START")` before saving; [CI run 48546233317](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48546233317) (success), full suite `Tests run: 16, Failures: 0`. |
| Refactor | None: one guard clause next to the SR-1 guard; no duplication or unclear naming. The second part of SR-2 (deadline later than the time of creation, SR-2b) is its own cycle. |

## EVR-14 · SR-2b: reject an event whose registration deadline is not later than the time of creation

| Field | Content |
|---|---|
| Work item and test | EVR-14, `EventDeadlineIT` (`rejectsAnEventWhoseDeadlineIsTheTimeOfCreation`, `rejectsAnEventWhoseDeadlineIsBeforeTheTimeOfCreation`, `acceptsAnEventWhoseDeadlineIsOneSecondAfterTheTimeOfCreation`); time fixed with `TestClock` at 2026-12-10T09:00:00Z. Source: second part of SR-2 (domain rule, Requirements Lead, 9 Dec; Ambiguity Log A3), US-6 AC3 |
| Author(s) | Egehan |
| Red | `d2e6021`, tag `tdd/EVR-14-red-sr2b`, [CI run 48546929251](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48546929251) (failure). `EventDeadlineIT`: `Tests run: 6, Failures: 2`: the two new rejection tests fail with "Expecting code to raise a throwable". The new accept test and all 16 earlier tests passed, so it was not a compile or environment error: `createEvent` stored events whose deadline was the time of creation or earlier, i.e. the rule was missing. |
| Green | `f1adbe8`, `EventService` gets the `Clock` bean; guard `!registrationDeadline.isAfter(clock.instant())` -> `DomainException("DEADLINE_IN_PAST")` before saving; [CI run 48547253430](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48547253430) (success), full suite `Tests run: 19, Failures: 0`. |
| Refactor | `5065a42`, the SR-2 and SR-2b guards moved into one private method `checkRegistrationDeadline`; behaviour unchanged, [CI run 48547530233](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48547530233) (success), 19/19. |

## EVR-14 · SR-5: reject a registration request received after the registration deadline

| Field | Content |
|---|---|
| Work item and test | EVR-14, `RegistrationDeadlineIT` (`rejectsARequestReceivedOneSecondAfterTheDeadline`, `acceptsARequestReceivedAtTheDeadlineInstant`, `acceptsARequestReceivedOneSecondBeforeTheDeadline`); time set with `TestClock`. Source: US-6 AC2; the deadline instant itself is accepted (working assumption A8, to be confirmed with the client on 13 Dec) |
| Author(s) | Egehan |
| Red | `e8f7302`, tag `tdd/EVR-14-red-sr5`, [CI run 48548305515](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48548305515) (failure). `RegistrationDeadlineIT`: `Tests run: 3, Failures: 1`: the request one second after the deadline fails with "Expecting code to raise a throwable". Both accept tests and all 19 earlier tests passed, so it was not a compile or environment error: `register` stored a REGISTERED entry after the deadline, i.e. the rule was missing. |
| Green | `ba78eeb`, `register` throws `DomainException("REGISTRATION_CLOSED")` when the clock is after the event's deadline, before the duplicate and capacity checks; [CI run 48548615631](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48548615631) (success), full suite `Tests run: 22, Failures: 0`. |
| Refactor | `a47f85e`, `register` reads the clock once: the instant checked against the deadline is the same instant stored as `requestedAt`; [CI run 48548892946](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48548892946) (success), 22/22. |
| Note | The `TestClock` bean is shared by all test classes, so the test class puts the clock back after each test (`@AfterEach`); otherwise a later test that creates an event with an earlier deadline would fail depending on test order. |

## EVR-11 · SR-14: invalid requests return an error code and message and do not change stored data

| Field | Content |
|---|---|
| Work item and test | EVR-11, `ApiErrorContractIT` (9 tests: 400 `VALIDATION_ERROR` / `MALFORMED_REQUEST` / `CAPACITY_INVALID`, 404 `NOT_FOUND`, 409 `DUPLICATE_REGISTRATION` / `EVENT_FULL`; each checks status, code, a non-empty message and that the stored row count did not change) |
| Author(s) | Gökçe |
| Red | `25b91d8`, tag `tdd/EVR-11-red`, [CI run 48820363392](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48820363392) (failure). `Tests run: 9, Failures: 6, Errors: 1`: duplicate and full-event requests returned 400 instead of 409; an event without a title and a registration without `studentId` were accepted with 201; an event without a capacity threw a NullPointerException; unreadable JSON and a non-UUID id returned Spring's default 400 with no `code`. The `CAPACITY_INVALID` and `NOT_FOUND` tests passed and the 13 other tests stayed green, so the failure was not a compile or environment error: the API had no error contract for these cases. |
| Green | `d159b98`, `@Valid` with `@NotBlank`/`@NotNull` on the request records (required fields = NOT NULL columns); `GlobalExceptionHandler` maps validation and type-mismatch errors to `VALIDATION_ERROR`, unreadable JSON to `MALFORMED_REQUEST` (parser detail not echoed), and `DUPLICATE_REGISTRATION`/`EVENT_FULL` to 409; [CI run 48821731616](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48821731616) (success), `Tests run: 22, Failures: 0`. |
| Refactor | None: the handler already has one method per exception type and a shared `error(...)` helper; the conflict codes are a single named set, so new rule codes (SR-5, SR-7, SR-9, SR-11) are added in one place. |

## EVR-14 · SR-2c: reject an event whose start time is not before its end time

| Field | Content |
|---|---|
| Work item and test | EVR-14, `EventDeadlineIT` (`rejectsAnEventWhoseStartTimeEqualsTheEndTime`, `rejectsAnEventWhoseStartTimeIsAfterTheEndTime`, `acceptsAnEventWhoseEndTimeIsOneSecondAfterTheStartTime`). Source: domain rule (Requirements Lead, 11 Dec; Ambiguity and Assumption Log A18), raised in the PR #9 review |
| Author(s) | Egehan |
| Red | `df925d0`, tag `tdd/EVR-14-red-sr2c`, [CI run 48839897527](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48839897527) (failure). `EventDeadlineIT`: `Tests run: 9, Failures: 2`: both new rejection tests fail with "Expecting code to raise a throwable". The new accept test and all earlier tests passed, so it was not a compile or environment error: `createEvent` stored events whose start time was equal to or after the end time, i.e. the rule was missing. |
| Green | `6e64967`, `createEvent` throws `DomainException("START_NOT_BEFORE_END")` when the start time is not before the end time, after the deadline checks; [CI run 48840103258](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48840103258) (success), full suite `Tests run: 25, Failures: 0`. |
| Refactor | None: the check is one condition next to the other creation checks; no duplication to remove. |

## EVR-21 · SR-7: only the owning student or an organizer of the event can cancel a registration

| Field | Content |
|---|---|
| Work item and test | EVR-21, `CancelAuthorityIT` (`owningStudentCanCancel`, `organizerOfTheEventCanCancel`, `anotherStudentIsRejected`, `organizerOfAnotherEventIsRejected`). Source: US-5 AC3; boundaries from the team guide, Appendix C (another student and the organizer of another event are rejected) |
| Author(s) | Yaren |
| Red | `3c63a61`, tag `tdd/EVR-21-red`, [CI run 48861800046](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48861800046) (failure). `CancelAuthorityIT`: `Tests run: 4, Failures: 2, Errors: 0`: `anotherStudentIsRejected` and `organizerOfAnotherEventIsRejected` fail with "Expecting code to raise a throwable". The commit added `Actor(id, role)` and changed `cancel(UUID)` to `cancel(UUID, Actor)` without a check, so the code compiled; the two allowed cases and all earlier tests passed, so it was not a compile or environment error: `cancel` accepted a cancellation from anyone, i.e. the SR-7 rule was missing. |
| Green | `d1a1bf8`, `cancel` throws `DomainException("FORBIDDEN")` unless the actor's id equals the registration's student id (owner) or the actor has the `ORGANIZER` role and its id equals the event's organizer id; the registration is changed only after the check. [CI run 48863806100](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48863806100) (success), full suite `Tests run: 26, Failures: 0`. |
| Refactor | `331a631`, the SR-7 check moved into the private method `checkCancelAuthority`, so the later cancellation rules (SR-8, SR-9) can be added as named steps; behaviour unchanged, [CI run 48864572442](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48864572442) (success), 26/26. |
| Note | Ownership is checked by id, not by the `STUDENT` role, so an organizer who registered as a participant (working assumption A19) can cancel their own entry. How the API identifies the caller is decided by EVR-19 (ADR-003). |

## EVR-22 · SR-6: a request for a full event creates a Waitlisted entry with its position

| Field | Content |
|---|---|
| Work item and test | EVR-22, `WaitingListIT` (`requestWhenTheEventIsFullIsWaitlisted`, `waitlistedEntriesArePositionedInOrderOfRequestTime`, `requestsWithTheSameRequestTimeKeepTheOrderInWhichTheyWereHandled`, `studentOnTheWaitingListCannotRequestAgain`). Source: US-4 AC1, A9; the position is computed from (requested_at, request_seq), not stored (decision of 13 Dec, Melisa and Yaren, comment on EVR-22) |
| Author(s) | Yaren |
| Red | `1220388`, tag `tdd/EVR-22-red`, [CI run 49164880614](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49164880614) (failure). `WaitingListIT`: `Tests run: 4, Failures: 0, Errors: 4`: every test fails at `RegistrationService.register` with `DomainException: Event is full`. The commit added the skeleton `waitingListPosition` (returns 0), so the code compiled, and the database started, so it was not a compile or environment error: a request for a full event was rejected instead of being placed on the waiting list, i.e. the SR-6 rule was missing. Because the tests stop at `register`, the position assertions were not reached in Red; they are first checked in Green. |
| Green | `5ee2978`, `register` creates a `WAITLISTED` entry instead of throwing `EVENT_FULL` when the Registered count has reached capacity (SR-4 still holds); migration `V2__add_request_seq` adds an identity column assigned at insert; `waitingListPosition` = Waitlisted entries of the event ahead by (requested_at, request_seq) + 1. [CI run 49165546488](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49165546488) (success), full suite `Tests run: 48, Failures: 0`. |
| Refactor | None: the change is one condition in `register` and one query; there is no duplication or unclear naming to improve. |
| Replaced tests | Expected `EVENT_FULL`, obsolete with SR-6 (both were marked in their Javadoc as replaced by EVR-22): `ApiErrorContractIT.registrationForFullEventIsAConflict` removed (a full event is no longer an error); `EventRegistrationFlowIT` AC3 `placeFreedByACancellationCanBeTakenByAnotherStudent` replaced by `requestForAFullEventIsWaitlisted` (201 WAITLISTED, list of 3). The freed place going to the waitlisted student is checked again by the SR-8 cycle. |

## EVR-22 · US-8 AC1: the response states Waitlisted with the position

| Field | Content |
|---|---|
| Work item and test | EVR-22, `EventRegistrationFlowIT` (`waitlistedRequestsAreToldTheirPositionInOrderOfRequestTime`, new; `requestForAFullEventIsWaitlisted`, position assertions added). Source: US-8 AC1 ("the response states Registered, or Waitlisted with the position"); decision of 13 Dec on EVR-22 (the API returns the computed position for Waitlisted entries) |
| Author(s) | Yaren |
| Red | `5cd0006`, tag `tdd/EVR-22-position-red`, [CI run 49253241253](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49253241253) (failure). `EventRegistrationFlowIT`: `Tests run: 4, Failures: 2, Errors: 0`: both tests fail with `No value at JSON path "$.position"`. The tests only read the JSON response, so the code compiled, and the other 47 tests passed, so it was not a compile or environment error: the service computed the position (SR-6 cycle), but the API did not return it, i.e. the behaviour of US-8 AC1 was missing. |
| Green | `930f9d0`, `RegistrationResponse` gets `Integer position`: the computed `waitingListPosition` for a `WAITLISTED` entry, `null` for any other status; register, list and cancel build the response through one method `toResponse`. [CI run 49253846979](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49253846979) (success), full suite `Tests run: 49, Failures: 0`. |
| Refactor | None: the three endpoints already share `toResponse`, so there is no duplication left. Known limit: the list runs one position query per Waitlisted entry; acceptable at the expected size (about 100 entries per event) and to be revisited only if the NFR-2 measurement shows it. |

## EVR-26 · SR-4 (concurrent part), NFR-1: 100 concurrent requests on 10 places give exactly 10 Registered

| Field | Content |
|---|---|
| Work item and test | EVR-26 (Part A), `RegistrationConcurrencyIT.hundredConcurrentRequestsOnTenPlacesGiveExactlyTenRegistered`: 100 threads started together (CountDownLatch), each request in its own committed transaction, against Testcontainers PostgreSQL 16. Source: SR-4, NFR-1, EVR-26 AC1 and AC2; design ADR-002 (Decision points 1 and 4) |
| Author(s) | Melisa (pair on the card: Gökçe) |
| Red | `2263c33`, tag `tdd/EVR-26-red`, [CI run 49337453742](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49337453742) (failure). `RegistrationConcurrencyIT`: `Tests run: 1, Failures: 1`: `expected: 10L but was: 15L` REGISTERED entries; no unexpected errors. The other 51 tests passed, so it was not a compile or environment error: `register` counts the Registered entries and then inserts without a lock, so concurrent requests read the same count and overbook, i.e. the concurrent part of SR-4 was missing. |
| Green | `0e1d790`, `EventRepository.findByIdForUpdate` reads the event with a pessimistic write lock (`SELECT ... FOR UPDATE`), and `register` uses it instead of the plain read, so requests for one event are handled one after another; the clock is read before waiting for the lock (ADR-002 Decision point 4, SR-5 / A8). [CI run 49404959799](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49404959799) (success), full suite `Tests run: 52, Failures: 0`. |
| Refactor | None: the change is one repository method and one line in `register`; `cancel` still reads without the lock, because the cancel side of the lock is implemented with SR-8 in EVR-49 (agreed with Yaren, 14 Dec). |
| Not in this cycle | AC3 (a request received before the deadline that waits for the lock is not rejected) is covered by the order in `register` (clock first) but has no own test yet; AC4 (two concurrent cancellations promote one student) needs EVR-49 and the SR-11 check on main. The unique constraint (Part B, V3) comes in a separate PR. |

## EVR-26 Part B · SR-3: a violation of the unique constraint is answered as DUPLICATE_REGISTRATION

| Field | Content |
|---|---|
| Work item and test | EVR-26 (Part B), `DuplicateConstraintTranslationTest` (`violationOfTheEventStudentConstraintIsADuplicateRegistration`, `violationOfAnotherConstraintIsNotReportedAsADuplicate`). Source: SR-3, A5, ADR-002 Decision point 2 ("if it is violated anyway, the error is translated to DUPLICATE_REGISTRATION"); SR-14 error body |
| Author(s) | Melisa |
| Red | `b6639c7`, tag `tdd/EVR-26-partB-red`, [CI run 49405533514](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49405533514) (failure). `DuplicateConstraintTranslationTest`: `Tests run: 2, Failures: 0, Errors: 1`: the handler skeleton rethrew the `DataIntegrityViolationException` for `uq_registration_event_student` instead of answering 409. The code compiled and the second test (another constraint is not a duplicate) passed, so it was not a compile or environment error: the translation required by ADR-002 was missing. |
| Green | `3c03a3d`, `GlobalExceptionHandler` answers a violation of `uq_registration_event_student` (found in the cause chain) with 409 `{"code": "DUPLICATE_REGISTRATION", ...}`; any other integrity violation is rethrown. Then `c549090` adds `V3__unique_event_student.sql` (`UNIQUE (event_id, student_id)`, all statuses, A5). Both commits were pushed together, so the passing run is on `c549090`: [CI run 49405706348](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49405706348) (success), `Tests run: 2` unit + `Tests run: 51` integration, no failures; Flyway applied V1 to V3. |
| Refactor | None: one handler method and one helper that walks the cause chain. |
| Note | The database-level check (a second row for the same student and event is rejected) is EVR-34 AC4 (Gökçe). Through the API the constraint is normally not reached, because the service check and the event lock (Part A) stop a repeated request first. |

## EVR-35 · SR-15: a request without a valid login is rejected with 401 UNAUTHENTICATED (cycle 1)

| Field | Content |
|---|---|
| Work item and test | EVR-35 (EVR-19 split 1/2), `RoleAuthorizationIT` (`createEventWithoutLoginIsRejectedAsUnauthenticated`, `healthCheckStaysOpenWithoutLogin`). Source: SR-15, ADR-003, SR-14 error body; health check open for NFR-3 |
| Author(s) | Ege |
| Red | `291e410`, tag `tdd/EVR-35-red`, [CI run 49168738904](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49168738904) (failure). `RoleAuthorizationIT`: `Tests run: 2, Failures: 1`: `createEventWithoutLoginIsRejectedAsUnauthenticated` fails with `Status expected:<401> but was:<201>`. The code compiled, the health test and all earlier tests passed, so it was not a compile or environment error: an event was created without any login, i.e. the SR-15 rule was missing. |
| Green | `db19b66`, Spring Security with stateless HTTP Basic and in-memory demo users (`SecurityConfig`; shared demo password from `DEMO_PASSWORD`); a request without a valid login gets 401 with `{"code": "UNAUTHENTICATED", "message"}`; `/actuator/health` and `/error` stay open. The existing MockMvc tests log in as ORG-01 (`TestLogin.asOrganizer()`); their assertions are unchanged. [CI run 49169318953](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49169318953) (success), full suite `Tests run: 47, Failures: 0`. |
| Refactor | None in this cycle: the configuration is one class with one filter chain; the role rules (403 FORBIDDEN, cycle 2) will add the endpoint-role table there. |

## EVR-35 · SR-15: a role that is not allowed gets 403 FORBIDDEN; deny by default (cycle 2)

| Field | Content |
|---|---|
| Work item and test | EVR-35 (EVR-19 split 1/2), `RoleAuthorizationIT` (`studentCannotCreateAnEvent`, `studentCannotSeeTheRegistrationList`, `pathOutsideTheRoleTableIsDeniedEvenToAnOrganizer`; allowed cases `organizerCanCreateAnEvent`, `organizerCanRegisterForAnEvent` (A19), `studentCanRegisterForAnEvent`; `wrongPasswordIsRejectedAsUnauthenticated`). Source: role table and acceptance criteria of EVR-35, SR-15, SR-14 error body |
| Author(s) | Ege |
| Red | `21a4b80`, tag `tdd/EVR-35-red-roles`, [CI run 49169902344](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49169902344) (failure). `RoleAuthorizationIT`: `Tests run: 9, Failures: 3`: a student creating an event gets `expected:<403> but was:<201>`, a student reading the registration list and an organizer calling `/actuator/info` (not in the role table) get `expected:<403> but was:<200>`. The allowed cases, the wrong-password test (already covered by cycle 1) and all earlier tests passed, so it was not a compile or environment error: any logged-in user could call any endpoint, i.e. the role rules of SR-15 were missing. |
| Green | `e4323b3`, `SecurityConfig` has the role table of EVR-35 (method and path per endpoint; anything not listed is denied, `denyAll`) and an `AccessDeniedHandler` that returns 403 with `{"code": "FORBIDDEN", "message"}`. `GET /api/events/{eventId}` allows ORGANIZER and STUDENT, confirmed by the Requirements Lead on 14 Dec (SR-15). [CI run 49170296336](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49170296336) (success), full suite `Tests run: 54, Failures: 0`. |
| Refactor | Done inside the Green commit: the 401 and 403 responses share one helper (`writeError`), and the role names are constants; behaviour unchanged, 54/54. No separate commit, because the change was made while writing the second handler. |

## EVR-41 · SR-11: a change of state that the state model does not allow is rejected

| Field | Content |
|---|---|
| Work item and test | EVR-41, `RegistrationStatusTransitionTest.onlyTheChangesOfTheStateModelAreAllowed` (domain unit test over all 25 pairs of states) and `InvalidTransitionIT` (`cancellingACancelledEntryIsRejectedAndTheEntryStaysCancelled`, `cancellingAnAttendedEntryIsRejectedAndTheEntryDoesNotChange`, `cancellingANoShowEntryIsRejectedAndTheEntryDoesNotChange`, `cancellingACancelledEntryThroughTheApiIsAConflict`; guards: `registeredEntryCanBeCancelled`, `waitlistedEntryCanBeCancelled`, `callerWhoMayNotCancelGetsForbiddenEvenForACancelledEntry`). Source: SR-11 (SRS section 6, entry state model), US-5 AC5, US-13 AC2; ADR-002 point 2 (a second cancellation must not promote a second student). Decisions by the SR-11 owner (14 Dec, EVR-41): code `INVALID_STATE_TRANSITION`, HTTP 409; SR-7 is checked before SR-11 |
| Author(s) | Yaren |
| Red | `e8d674c`, tag `tdd/EVR-41-red`, [CI run 49258692987](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49258692987) (failure). The commit added the skeleton `RegistrationStatus.canChangeTo` that allows every change, so the code compiled. `RegistrationStatusTransitionTest`: `Tests run: 1, Failures: 1`: all 25 pairs were allowed, 20 of them not in the state model (e.g. `CANCELLED -> CANCELLED`, `ATTENDED -> CANCELLED`). CI stops after the unit tests (surefire), so the integration tests were run locally with `-Dmaven.test.failure.ignore=true`: `InvalidTransitionIT`: `Tests run: 7, Failures: 4`: the three rejection tests fail with "Expecting code to raise a throwable" and the API test with "Status expected:<409> but was:<200>"; the three guard tests and all 44 other tests passed. So it was not a compile or environment error: `cancel` changed a Cancelled, Attended or NoShow entry to Cancelled, i.e. the SR-11 rule was missing. |
| Green | `b5f3cea`, `canChangeTo` allows exactly Waitlisted → Registered, Waitlisted/Registered → Cancelled and Registered → Attended/NoShow (a `switch` over all states, so a new state cannot compile without a rule); `Registration.cancel()` throws `DomainException("INVALID_STATE_TRANSITION")` before it changes the status, so every path that cancels goes through the check, and the service still checks SR-7 first; `GlobalExceptionHandler` maps the code to 409. [CI run 49259684642](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49259684642) (success), full suite `Tests run: 53, Failures: 0` (1 unit + 52 integration). |
| Refactor | None: the rule is one `switch` and is checked in one place. A shared `changeTo(next)` method is left for the second user of the check (promotion, EVR-49, or attendance, SR-10), so that it is designed for two real cases instead of one. |
| Note | The check is in the entity, so the `domain` package now depends on `error.DomainException`. Entries in the states Waitlisted, Attended and NoShow are stored directly through the repository in the tests, because SR-6 (EVR-22) and SR-10 were not on main yet. This describes the state at the Red and Green commits; since the merge of `main` into this branch (14 Dec), SR-6 is on main and only SR-10 is still missing. |

## EVR-23 · SR-9: a cancellation later than 3 hours before the event start is rejected

| Field | Content |
|---|---|
| Work item and test | EVR-23, `CancellationTimeLimitIT` (`cancellationOneSecondAfterTheLimitIsRejectedAndNothingChanges`, `cancellationAfterTheEventHasStartedIsRejected`, `organizerCancellationAfterTheLimitIsRejected`, `cancellationAfterTheLimitThroughTheApiIsAConflict`; guards: `cancellationFourHoursBeforeTheStartIsAccepted`, `cancellationAtExactlyThreeHoursBeforeTheStartIsAccepted`, `callerWhoMayNotCancelGetsForbiddenEvenAfterTheLimit`). Source: SR-9, US-5 AC4, client meeting #2 (13 Dec, G16), Change Log CL-1. Boundary: exactly 3 hours before the start is accepted, one second later rejected (working assumption of the Requirements Lead, 13 Dec, to be confirmed with the client on 18 Dec); A20 (assumption: the limit also applies to an organizer). Decisions by the SR-9 owner (14 Dec, EVR-23): code `CANCELLATION_CLOSED`, HTTP 409; SR-7 is checked before SR-9 |
| Author(s) | Yaren |
| Red | `a5f6de9`, tag `tdd/EVR-23-red`, [CI run 49522170657](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49522170657) (failure). `CancellationTimeLimitIT`: `Tests run: 7, Failures: 4`: the three rejection tests fail with "Expecting code to raise a throwable" and the API test with "Status expected:<409> but was:<200>" (the response body showed the entry as `CANCELLED` one second after the limit); the three guard tests and all 66 other tests passed (full suite `Tests run: 73, Failures: 4`). The tests only call the existing `cancel`, so no skeleton was needed and the code compiled: it was not a compile or environment error. `cancel` accepted a request at any time, i.e. the SR-9 rule was missing. |
| Green | `16f78c0`, `RegistrationService.cancel` loads the event once, checks SR-7 and then `checkCancellationTimeLimit`: if the current time from the injected `Clock` is after start − 3 hours (`CANCELLATION_LIMIT_BEFORE_START`), it throws `DomainException("CANCELLATION_CLOSED")` before the entry changes; `isAfter` keeps the exact limit instant accepted. `GlobalExceptionHandler` maps the code to 409. [CI run 49522983534](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49522983534) (success), full suite `Tests run: 73, Failures: 0`. |
| Refactor | None: the rule is one private method with one named constant, and the event is already loaded once for both checks. |
| Note | Promotion (SR-8, EVR-49) is not on main yet, so the check that the Waitlisted entry stays Waitlisted after a rejected cancellation cannot fail today; it guards the rule once promotion exists. SR-11 (EVR-41, PR #23) is not on this branch yet: after it is merged here, the order SR-7 → SR-11 → SR-9 decided on 14 Dec is to be checked with a guard test. Open question to the Requirements Lead: whether the limit also applies to cancelling a Waitlisted entry (the code applies it to every entry, as the SR-9 text does not make an exception). After `main` (EVR-41) was merged into this branch, SR-9 ran before SR-11: the guard test `cancellingACancelledEntryAfterTheLimitIsAnInvalidTransition` was committed first and failed (`expected: "INVALID_STATE_TRANSITION" but was: "CANCELLATION_CLOSED"`); the fix adds `Registration.checkCanChangeTo(next)` (also used by `cancel()`) and calls it between SR-7 and SR-9. This is a follow-up to the merge, not a separate TDD cycle. |

## EVR-23 · A23: the cancellation time limit applies only to Registered entries

| Field | Content |
|---|---|
| Work item and test | EVR-23, `CancellationTimeLimitIT.cancellingAWaitlistedEntryAfterTheLimitIsAccepted`. Source: A23 (Ambiguity Log, working assumption of the Requirements Lead, 15 Dec, to be confirmed with the client on 18 Dec): the 3-hour limit of SR-9 applies only to Registered entries; a Waitlisted entry holds no place, so it can be cancelled at any time. The test is assumption-based: if the client answers differently, it is revised through the Change Log. |
| Author(s) | Yaren |
| Red | `ace9869`, tag `tdd/EVR-23-A23-red`, [CI run 49810854812](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49810854812) (failure). Local run: `CancellationTimeLimitIT` `Tests run: 9, Failures: 1, Errors: 0`; the new test failed because `cancel` threw `DomainException` `CANCELLATION_CLOSED` from `checkCancellationTimeLimit` for the Waitlisted entry one second after the limit. The code compiled and the other tests passed, so it was not a compile or environment error: the limit was applied to every entry, i.e. the A23 exception was missing. |
| Green | `d756e27`, `checkCancellationTimeLimit(registration, event)` returns without a check unless the entry is `REGISTERED`. [CI run 49840058915](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49840058915) (success); local full suite `Tests run: 82, Failures: 0`. |
| Refactor | None: the change is one guard at the top of the existing private method. |
| Note | Follow-up to the review of PR #32 (Gökçe): her point 1 asked for a test that a Waitlisted entry is rejected after the limit; A23 says the opposite, so this cycle tests A23 instead. Her point 2 is `941a8ae`: the tests `cancellationAfterTheEventHasStartedIsRejected` and `cancellationAfterTheLimitThroughTheApiIsAConflict` now also check that the Waitlisted entry stays `WAITLISTED` after a rejected cancellation (test only, not a TDD cycle). Open for 18 Dec: under A23 a Waitlisted entry can also be cancelled after the event start, which the SR-9 text does not say. |

## EVR-28 · SR-16 (CR-1): an Organizer marks an entry as a role-holder (cycle 1 of 2)

| Field | Content |
|---|---|
| Work item and test | EVR-28, `MarkRoleHolderIT` (`anOrganizerCanMarkAnEntryAsRoleHolder`, `anOrganizerOfAnotherEventCanAlsoMark`, `aMarkedRegisteredEntryKeepsItsPlace`, `aStudentCannotMarkAnEntry`, `markingAnUnknownEntryIsNotFound`). Source: CR-1 (client meeting #2, 13 Dec, G3–G6), SR-16, EVR-28 AC3 and AC4; any Organizer may mark (direction team, same standing: G17). AC1 (extra place) follows in cycle 2 after EVR-27 |
| Author(s) | Egehan |
| Red | `226273f`, tag `tdd/EVR-28-red`, [CI run 49350173464](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49350173464) (failure). `MarkRoleHolderIT`: `Tests run: 5, Failures: 5, Errors: 0`. Three tests expected the mark to be stored and got `false`; the Student test and the unknown-id test expected FORBIDDEN and NOT_FOUND and nothing was thrown. `markRoleHolder` was an empty skeleton, the context started and V5 was applied, and the other 51 tests passed, so the failures show missing behaviour, not a compile or environment error. |
| Green | `ec0be70`, `markRoleHolder` looks up the entry (NOT_FOUND), rejects a non-Organizer with FORBIDDEN before any change, and calls `Registration.markAsRoleHolder()`, which sets the mark and leaves the status unchanged (AC3). [CI run 49350384564](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49350384564) (success), full suite `Tests run: 56, Failures: 0`. |
| Refactor | `d42ca16`, `cancel` and `markRoleHolder` share one private `findRegistration` for the NOT_FOUND lookup. Full suite `Tests run: 56, Failures: 0`. |
| Replaced tests | None: no existing expectation changes in cycle 1. |

## EVR-49 · SR-8: cancelling a Registered entry promotes the earliest Waitlisted entry in the same transaction

| Field | Content |
|---|---|
| Work item and test | EVR-49, `PromotionIT` (`cancellingARegisteredEntryPromotesTheEarliestWaitlistedEntry`, `organizerCancellationAlsoPromotesTheEarliestWaitlistedEntry`, `earliestRequestTimeIsPromotedEvenWhenItWasHandledLater`, `withTheSameRequestTimeTheEntryHandledFirstIsPromoted`, `secondCancelOfTheSameEntryIsRejectedAndPromotesNobodyElse`; guards: `cancellingWithAnEmptyWaitingListPromotesNobody`, `cancellingAWaitlistedEntryPromotesNobodyAndTheEntriesBehindItMoveUp`). Source: SR-8, the three acceptance criteria of EVR-49 (US-4 AC2), the card's split reason (ADR-002 point 2: a second cancellation must not promote a second student), waiting-list order of SR-6 (requested_at, then request_seq, A9). Role-holder priority is not part of this card (CR-1, EVR-30). All cancellations are days before the event start, so the SR-9 time limit (EVR-23, A23) does not apply |
| Author(s) | Yaren |
| Red | `6ab86a6`, tag `tdd/EVR-49-red`, [CI run 49746136157](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49746136157) (failure). `PromotionIT`: `Tests run: 7, Failures: 5`, all five with `expected: REGISTERED but was: WAITLISTED`; the full suite `Tests run: 80, Failures: 5`, the 73 other tests passed. The tests use only existing methods, so the code compiled and it was not a compile or environment error: the cancelled entry became Cancelled, but the earliest Waitlisted entry stayed Waitlisted, i.e. the SR-8 promotion was missing. The two guard tests passed at Red because there was no promotion at all; they fail if promotion happens in the wrong case (empty waiting list, cancelled Waitlisted entry). |
| Green | `2d61522`, `RegistrationService.cancel` follows ADR-002 point 1 (decision of 14 Dec, Melisa + Yaren, comment on EVR-49): it reads only the event id (`findEventIdById`), locks the event (`EventRepository.findByIdForUpdate`, commit `703f480`, identical to PR #24 / EVR-26), loads the entry, checks SR-7, cancels (SR-11 in `Registration.cancel`), and only if the cancelled entry was Registered promotes the earliest Waitlisted entry (`findEarliestWaitlisted`, ordered by requested_at, then request_seq) with `Registration.promote()`, which allows only Waitlisted → Registered (SR-11). All in one transaction. [CI run 49747149634](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49747149634) (success); local full suite `Tests run: 80, Failures: 0` (integration) + 1 unit test. |
| Refactor | `451af98`: `cancel()` and `promote()` repeated the same state check; both now call `checkCanChangeTo(next)`, written identically to the method of PR #32 (EVR-23) so that the two PRs differ as little as possible. This is the shared method left open in the EVR-41 cycle for the second user of the check. Behaviour unchanged: local full suite `Tests run: 80, Failures: 0`, [CI run 49748144488](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/49748144488) (success). |
| Note | The lock is used by `cancel` only on this branch; `register` takes it when PR #24 (EVR-26) is merged. Two cancellations of entries of the same event at the same time are verified by EVR-26 AC4 once both are on main; the rollback of a cancellation with its promotion is verified by EVR-34 (Gökçe). PR #32 (EVR-23) also changes `cancel`: the PR merged second combines the checks in the order SR-7 → SR-11 → SR-9, then cancel and promote. PR #32 was merged first (16 Dec); the merge of `main` into this branch combined them in that order (SR-9 `checkCancellationTimeLimit(registration, event)` with A23), keeping the event lock and the promotion of this cycle. After PR #39 (EVR-27, ADR-005) was merged, the second merge of `main` into this branch made `promote(freedPlace)` give the promoted entry the place of the cancelled entry (ADR-005 point 4; without it the promoted row has no place and breaks `chk_registration_place_held`), added the guard test `promotedEntryTakesTheMainPlaceThatWasFreed` and extra quota 0 in `PromotionIT`. This is a follow-up to the merge, not a separate TDD cycle. |

## EVR-27 · CR-1 (1/4): extra quota on events and place type of an entry (SR-1, SR-4; ADR-005)

| Field | Content |
|---|---|
| Work item and test | EVR-27, `ExtraQuotaIT` (AC1 `rejectsAnEventWithNegativeExtraQuota`, `acceptsAnEventWithExtraQuotaZero`, `acceptsAnEventWithExtraQuotaThreeAndStoresIt`; AC2 `requestWithAFreeMainPlaceIsRegisteredInAMainPlace`; AC3 `unmarkedRequestForAFullEventDoesNotTakeAnExtraPlaceWhileExtraPlacesAreNotOpened`) and `ExtraQuotaApiIT` (AC4: missing `extraCapacity` 400 `VALIDATION_ERROR`, negative 400 `EXTRA_CAPACITY_INVALID`, 0 accepted, value returned). Source: CR-1 (Requirement Change Log), client meeting #2 (13 Dec, G3-G6), Decision Table R1, R4, R5; AC4 from the Requirements Lead (EVR-27, 13 Dec; confirmed on EVR-44, OP-6, 17 Dec). |
| Author(s) | Melisa (tests and code drafted with Claude Code at her request, see AI Usage Record) |
| Red | `7bdae41`, tag `tdd/EVR-27-red`, [CI run 50003663578](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50003663578) (failure). 8 of the 9 new tests fail on assertions, all other tests pass: extra quota -1 accepted ("Expecting code to raise a throwable"), `expected: 3 but was: 0`, `expected: MAIN but was: null`, `expected: 1L but was: 0L` (AC3: no entry is counted in a main place), and in the API `Status expected:<400> but was:<201>` (missing and negative value accepted) and no `extraCapacity` in the response. A compile-only skeleton was added first (`getExtraCapacity()` returns 0, `getPlace()` returns null, `createEvent` overload ignores the value, `PlaceType` enum), so the failures show missing behaviour, not a compile error. `acceptsAnEventWithExtraQuotaZero` passed at Red because the skeleton returns 0. |
| Green | `fab2e2a`: V4 (`event.extra_capacity` NOT NULL DEFAULT 0 with CHECK >= 0; `registration.place` MAIN/EXTRA DEFAULT 'MAIN', required for Registered, Attended, NoShow); `EventService.createEvent` takes `extraCapacity` and throws `EXTRA_CAPACITY_INVALID` when it is negative; `POST /api/events` requires `extraCapacity` and returns it; `register` counts Registered entries in main places (`countByEventIdAndStatusAndPlace`, ADR-005 point 3) and stores MAIN for a Registered entry and no place for a Waitlisted one. Tests changed on purpose: every `createEvent` call gets extra quota 0, the event JSON in `ApiErrorContractIT`, `RoleAuthorizationIT`, `EventRegistrationFlowIT` gets `"extraCapacity": 0`, `InvalidTransitionIT` stores MAIN for entries that hold a place; no test removed. [CI run 50006362587](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50006362587) (success): `Tests run: 92, Failures: 0`; `deploy-test` (smoke test with `extraCapacity`) green. |
| Refactor | None: the 6-argument `createEvent` was removed in Green instead of kept, so there is no default for the extra quota in the code either (AC4: no default). |
| Note | The defaults of V4 keep release v0.1.0 able to create events and entries on a database migrated to V4 (rollback rehearsal, NFR-5; review of PR #37). Because of the default, the check "a Waitlisted entry has no place" of ADR-005 is not in the database (ADR-005 amendment, 17 Dec). Opening extra places (SR-17) and taking extra places are EVR-28 cycle 2 and EVR-30. |

## EVR-51 · SR-10: attendance only for a Registered entry, only by an Organizer, only between start and end

| Field | Content |
|---|---|
| Work item and test | EVR-51, `AttendanceIT` (AC1 `registeredEntryMarkedAttendedAtTheStartInstantBecomesAttended`, `registeredEntryMarkedNoShowAtTheEndInstantBecomesNoShow`; AC2 `markingOneSecondBeforeTheStartIsRejectedAndTheEntryStaysRegistered`, `markingOneSecondAfterTheEndIsRejectedAndTheEntryStaysRegistered`; AC3 `waitlistedEntryCannotBeMarkedAndStaysWaitlisted`, `cancelledEntryCannotBeMarkedAndStaysCancelled`, `attendedEntryCannotBeMarkedNoShowAndStaysAttended`, `noShowEntryCannotBeMarkedAttendedAndStaysNoShow`; AC4 `organizerOfAnotherEventCanMarkAttendanceThroughTheApi`; API contract `markingOutsideTheEventTimeThroughTheApiIsAConflict`, `resultOtherThanAttendedOrNoShowIsRejectedAsValidationError`; guards: AC4 `studentIsForbiddenAndTheEntryStaysRegistered`, AC5 `entryStaysRegisteredAfterTheEndWhenNobodyMarksIt`). Source: SR-10, UR-5, US-13 AC1–AC5 (Requirements Lead decisions of 13 Dec: start and end instants inside the window, NoShow only by hand), CL-4 (Change Log, 17 Dec, client written feedback H3: any Organizer may mark). API decisions by the API & Test Lead (SR-14 owner): `POST /api/registrations/{id}/attendance` with body `{"status": "ATTENDED" \| "NO_SHOW"}`; outside the window `ATTENDANCE_CLOSED`, HTTP 409; any other result value 400 `VALIDATION_ERROR` |
| Author(s) | Gökçe (tests and code drafted with Claude Code at her request, see AI Usage Record; she ran the Red and Green steps, commits, tag and push) |
| Red | `ed491c2`, tag `tdd/EVR-51-red`, [CI run 50255089827](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50255089827) (failure: `build-and-test` failed, `image` and `deploy-test` skipped). Local run: `AttendanceIT` `Tests run: 13, Failures: 11, Errors: 0`. A compile-only skeleton was added first (`RegistrationService.markAttendance` returns the entry unchanged; the endpoint calls it; no row in the role table), so the failures show missing behaviour, not a compile or environment error: `expected: ATTENDED but was: REGISTERED` and `expected: NO_SHOW but was: REGISTERED` (AC1, the state did not change), "Expecting code to raise a throwable" (AC2, AC3: nothing was rejected), and in the API `Status expected:<200> but was:<403>` / `<409>` / `<400>` with body `FORBIDDEN` (the role table had no attendance row, so deny by default rejected even an Organizer). Two tests passed at Red and are guards: the Student gets 403 already through deny by default (it must stay 403 after the row is added), and AC5 checks that nothing changes automatically. |
| Green | `532a564`: `RegistrationService.markAttendance` rejects a result other than ATTENDED / NO_SHOW (`VALIDATION_ERROR`), reads only the event id, locks the event (`findByIdForUpdate`, ADR-002 decision point 1, as in PR #36), loads the entry, checks SR-11 (`checkCanChangeTo`, `INVALID_STATE_TRANSITION`) and then the window with the injected `Clock` (`isBefore(start) \|\| isAfter(end)` keeps both instants inside; otherwise `ATTENDANCE_CLOSED`), then `Registration.markAttendance`. `GlobalExceptionHandler` maps `ATTENDANCE_CLOSED` to 409; `SecurityConfig` allows `POST /api/registrations/{registrationId}/attendance` for Organizers only. `RegistrationRepository.findEventIdById` is identical to the query of PR #36 (EVR-49). Local runs: `AttendanceIT` `Tests run: 13, Failures: 0`; full suite 105 integration tests and 3 unit tests, 0 failures. [CI run 50255598196](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50255598196) (success: `build-and-test`, `image`, `deploy-test` and `startup-time` green). |
| Refactor | None: the rule is one service method with the same structure as `cancel` (state check, then time check) and one entity method; no duplication was left that is not already removed by PR #36 (`registrationNotFound`), so a refactor here would only widen the conflict with that PR. |
| Note | Order of checks: result value → SR-11 (state) → SR-10 (time), like SR-7 → SR-11 → SR-9 for a cancellation; a Waitlisted entry outside the window therefore gets `INVALID_STATE_TRANSITION`. SR-13 (state-change record, EVR-38) is not on main yet: when it lands, a marking must add one record with the Organizer as actor. |

## EVR-50 · SR-12: an organizer gets a summary of an event with its counts by state (cycle 1)

| Field | Content |
|---|---|
| Work item and test | EVR-50, `EventSummaryIT` (AC1 `summaryHasTheCapacityAndTheNumberOfEntriesInEachState`, AC2 `summaryOfAnEventWithoutEntriesHasTheCapacityAndZeros`, AC3 `summaryOfAnUnknownEventIsNotFound`; guards: AC4 `studentCannotSeeTheSummary`, AC5 `requestingTheSummaryChangesNoEntryAndNoEvent`). Source: SR-12, US-12 AC2 and AC4; Cancelled entries are not counted (Requirements Lead, 16 Dec) |
| Author(s) | Ege |
| Red | `08cb204`, tag `tdd/EVR-50-red`, [CI run 50133252880](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50133252880) (failure). `Tests run: 97, Failures: 3` (integration tests): AC1 and AC2 fail with `JSON path "$.capacity" expected:<10> but was:<0>`, AC3 with `Status expected:<404> but was:<200>`. The commit added a skeleton (endpoint, role table row and a service that returns zeros), so the code compiled; the two guards and all earlier tests passed. It was not a compile or environment error: nothing was read or counted yet. |
| Green | `42818e4`, `EventSummaryService.summarize` reads the event (`NOT_FOUND` if it does not exist) and counts its entries with one `GROUP BY` query (`RegistrationRepository.countByStatus`); a state without entries is 0. [CI run 50134445879](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50134445879) (success, attempt 2), full suite 100 tests (3 unit, 97 integration), 0 failures. |
| Refactor | None: one service method and one query. |
| Note | Attempt 1 of the Green CI run failed before any test ran, because the Maven wrapper could not download Maven (`wget: Failed to fetch`); the failed jobs were run again without a code change. Attended and NoShow entries are stored through the repository in the test, because SR-10 (EVR-51) is not on main yet. The counts come from one query, so an entry that changes its state at the same moment is not counted twice or left out. |

## EVR-50 · SR-12: the summary shows the extra quota and splits the Registered entries by place (cycle 2)

| Field | Content |
|---|---|
| Work item and test | EVR-50, `EventSummaryIT` (AC6 `summaryShowsTheExtraQuotaAndSplitsTheRegisteredEntriesByPlace`, `registeredEntriesInMainPlacesOnlyGiveZeroInExtraPlaces`). Source: SR-12 and CR-1; capacity and extra quota are separate fields and the Registered count is split by the place type of ADR-005 (Requirements Lead, 16 Dec) |
| Author(s) | Ege |
| Red | `bf0de11`, tag `tdd/EVR-50-red-extra`, [CI run 50136919352](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50136919352) (failure). `Tests run: 99, Failures: 2` (integration tests): `JSON path "$.extraCapacity" expected:<3> but was:<0>` and `JSON path "$.registeredMain" expected:<4> but was:<0>`. The three new fields were added to the response with the value 0, so the code compiled; the five tests of cycle 1 and all earlier tests passed. It was not a compile or environment error: the split was missing. |
| Green | `a4ca3e7`, the count query groups by state and place (`countByStatusAndPlace`), and the service adds up the counts of a state and keeps the Registered counts of MAIN and EXTRA apart; `registered` stays the sum of both. [CI run 50137575720](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50137575720) (success), full suite 102 tests (3 unit, 99 integration), 0 failures. |
| Refactor | None: the query of cycle 1 was extended in Green, so there is still one query. |
| Note | An Attended and a Cancelled entry in an extra place are part of the test, so that they are not counted as Registered. Whether the extra places are opened (SR-17) is the last part of AC6 and is added after EVR-30. |

## EVR-60 · NFR-4 (demo, usability session): Swagger UI and the OpenAPI description open without a login and declare HTTP Basic

| Field | Content |
|---|---|
| Work item and test | EVR-60, `SwaggerUiIT` (AC2 `apiDescriptionOpensWithoutALoginAndListsTheApi`, `swaggerUiOpensWithoutALogin`; AC3 `apiDescriptionDeclaresHttpBasicForTheWholeApi`; guards `apiStillNeedsALogin`, `pathNotInTheRoleTableIsStillDenied`). Source: NFR-4 session (EVR-59) and the demo of 26 Dec use Swagger UI (raised by Gökçe, 17 Dec); SR-15 role table (EVR-35), ADR-003 (HTTP Basic) |
| Author(s) | Ege |
| Red | `febdddf`, tag `tdd/EVR-60-red`, [CI run 50284248304](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50284248304) (failure: `build-and-test` failed with `Tests run: 120, Failures: 3`; `image` and `deploy-test` skipped). The three new tests fail on behaviour, not on compilation: `Status expected:<200> but was:<401>`, because the role table denies every path that is not listed. The two guards pass at Red and must keep passing. |
| Green | `bfdcf5f`: `springdoc-openapi-starter-webmvc-ui` 3.3.0 (its parent is Spring Boot 4.2.0, our version); `/v3/api-docs/**` and `/swagger-ui/**` open in `SecurityConfig`, every `/api` row unchanged and deny by default kept; `OpenApiConfig` declares the HTTP Basic scheme `basicAuth` for the whole API. [CI run 50284780257](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50284780257) (success: `Tests run: 120, Failures: 0`; `image`, `deploy-test` and `startup-time` green). |
| Refactor | None: one dependency, one configuration class and one row in the role table. |
| Note | AC4 checked by hand on 18 Dec on a local `docker compose up --build`: after Authorize as `S-0001`, a registration returned 201 REGISTERED and its cancellation 200 CANCELLED (the cancel still asks for `actorId` and `role` until EVR-36). |

## EVR-28 · SR-16 (CR-1): a marked Waitlisted entry takes a free extra place (cycle 2 of 2)

| Field | Content |
|---|---|
| Work item and test | EVR-28, `MarkRoleHolderIT` (AC1 `aMarkedWaitlistedEntryTakesAFreeExtraPlace`; AC2 `aMarkedWaitlistedEntryStaysWaitlistedWhenTheExtraPlacesAreTaken`; guards `aMarkedWaitlistedEntryStaysWaitlistedWithoutExtraQuota`, `aMarkedRegisteredEntryKeepsItsMainPlaceWhenAnExtraPlaceIsFree`, `aMarkedCancelledEntryTakesNoExtraPlace`) and `MarkRoleHolderConcurrencyIT` (`tenMarkingsAtTheSameTimeFillExactlyTheThreeExtraPlaces`). Source: SR-16, CR-1 (client meeting #2, 13 Dec, G3 to G6), decision table rule R2, ADR-005 point 3; event lock: EVR-44, OP-2 (17 Dec) |
| Author(s) | Egehan |
| Red | `0526f77`, tag `tdd/EVR-28-red-extra-place`, [CI run 50503256053](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50503256053) (failure). `Tests run: 140, Failures: 3, Errors: 0` (integration tests): `expected: REGISTERED but was: WAITLISTED` (AC1), `expected: 1L but was: 0L` (AC2, no extra place was taken) and `expected: 3L but was: 0L` (concurrent markings). The three guards and all other tests passed, so it was not a compile or environment error. |
| Green | `a1d72cd`, `markRoleHolder` reads the event id, locks the event (`findByIdForUpdate`), loads and marks the entry, and promotes a Waitlisted entry to `EXTRA` if fewer extra places are taken than the extra quota. Local full suite with Docker before the commit: 140 integration tests and 3 unit tests, 0 failures. [CI run 50503540512](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50503540512) (success). |
| Refactor | None: `cancel`, `markAttendance` and `markRoleHolder` now repeat the same lock step. It is left as it is, because PR #48 changes `cancel` in the same class. |
| Replaced tests | None: the tests of cycle 1 use an event with extra quota 0 and pass without a change. |
| Note | Check of the concurrency test: with the lock removed (local change, not committed), all 10 entries got an extra place and the test failed (`expected: 3L but was: 10L`). The rules for a freed extra place (C3 to C5) are part of EVR-30. |

## EVR-28 · SR-13 for SR-16 (A22): a promotion by role-holder marking is recorded with actor SYSTEM (cycle 3)

| Field | Content |
|---|---|
| Work item and test | EVR-28, `StateChangeOnRoleHolderMarkingIT` (`markingThatTakesAFreeExtraPlaceAddsOneSystemRecordWithTheMarkingAsCause`; guards `markingThatLeavesTheEntryWaitlistedAddsNoRecord`, `markingARegisteredEntryAddsNoRecord`). Source: SR-13 (SRS v1.38: "An automatic promotion is recorded with the actor SYSTEM and a cause that names the triggering operation and its actor (cancellation, role-holder marking SR-16, opening extra places SR-17)"), A22. Found when main (EVR-38, PR #46) was merged into this branch on 21 Dec: the promotion in `markRoleHolder` added no record. |
| Author(s) | Egehan |
| Red | `aaf7128`, tag `tdd/EVR-28-red-log`, [CI run 50814851706](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50814851706) (failure). `Tests run: 197, Failures: 1, Errors: 0` (integration tests): `Expected size: 1 but was: 0`. The assertion on the extra place passed, so the entry was promoted and only the record was missing. The two guards and all other tests passed, so it was not a compile or environment error. |
| Green | `9278716`, `markRoleHolder` records WAITLISTED to REGISTERED with actor `SYSTEM` and cause `ROLE_HOLDER_MARKED by <organizer id>`, like the promotions after a cancellation and at the opening of the extra places; the time is read after the event lock (ADR-002 decision point 5). Local full suite with Docker before the commit: 197 integration tests, 0 failures. [CI run 50815623812](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50815623812) (attempt 1: all 197 tests passed but the step "HTML test reports" failed, because Maven could not download the site descriptor of `spring-boot-starter-parent`; attempt 2 of the failed job: success). |
| Refactor | None: one call to the existing `recordChange`. |
| Replaced tests | None. Merging main also changed `MarkRoleHolderConcurrencyIT`: its clean-up now removes the state-change records of its event first, as `RegistrationLockDeadlineIT` does since EVR-38 (commit `8cc0716`). |

## EVR-29 · SR-6 changed by CR-1: role-holders first on the waiting list (cycle 1 of 2)

| Field | Content |
|---|---|
| Work item and test | EVR-29, `RoleHolderWaitingOrderIT` (`aMarkedLaterEntryIsListedBeforeAnUnmarkedEarlierEntry`, `twoMarkedEntriesKeepRequestTimeOrderBetweenThem`). Source: CR-1 (client meeting #2, 13 Dec, G5), EVR-29 AC1 and AC2. Original criterion (EVR-22): Waitlisted entries in request-time order. Approved change: role-holders first, each group in request-time order. Cycle 2 (promotion takes the same order, `findEarliestWaitlisted`) follows when EVR-49 is on main |
| Author(s) | Egehan |
| Red | `b3ced38`, tag `tdd/EVR-29-red`, [CI run 50001995331, attempt 3](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50001995331/attempts/3) (failure). `RoleHolderWaitingOrderIT`: `Tests run: 2, Failures: 2, Errors: 0`, both `expected: 1 but was: 2`: the marked entry was second because `waitingListPosition` ordered by request time only. All other tests passed, so the failures show missing behaviour, not a compile or environment error. Attempts 1 and 2 stopped before the build: the Maven wrapper could not download Maven from repo.maven.apache.org. |
| Green | `fc16a1a`, `waitingListPosition` counts an entry as ahead if it is marked and the given entry is not, or if both have the same mark and it was requested earlier (then `request_seq`, A9). [CI run 50004203471](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50004203471) (success), `Tests run: 91, Failures: 0` (integration) and `Tests run: 3, Failures: 0` (unit). |
| Refactor | None: the change is one condition in the existing query, and splitting it would not make it clearer. |
| Replaced tests | None: the three order tests of `WaitingListIT` (EVR-22) have no marked entries, and between unmarked entries the order is unchanged; all five tests of `WaitingListIT` pass without a change. |

## EVR-29 · SR-8 changed by CR-1: a promotion takes role-holders first (cycle 2 of 2)

| Field | Content |
|---|---|
| Work item and test | EVR-29, `RoleHolderWaitingOrderIT` (`cancellationPromotesAMarkedLaterEntryBeforeAnUnmarkedEarlierEntry`, `cancellationPromotesTheEarlierRequestedOfTwoMarkedEntries`). Source: CR-1 (client meeting #2, 13 Dec, G5), decision table rule C1. The promotion after a cancellation takes the same order as the waiting list of cycle 1 |
| Author(s) | Egehan |
| Red | `a5a2cd1`, tag `tdd/EVR-29-red-promotion`, [CI run 50501438434](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50501438434) (failure). `Tests run: 138, Failures: 2, Errors: 0` (integration tests), both `expected: REGISTERED but was: WAITLISTED`: the marked entry was not promoted, because `findEarliestWaitlisted` ordered by request time only. All other tests passed, so it was not a compile or environment error. |
| Green | `4c8ba48`, `findEarliestWaitlisted` orders by `role_holder DESC, requested_at, request_seq`. Local full suite with Docker before the commit: 138 integration tests and 3 unit tests, 0 failures. [CI run 50501924859](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50501924859) (success). |
| Refactor | None: one column in the existing `ORDER BY`. |
| Replaced tests | None: the tests of `PromotionIT` (EVR-49) have no marked entries, and between unmarked entries the order is unchanged; all nine pass without a change. |
| Note | Only main places are freed until EVR-28 cycle 2 and EVR-30 fill extra places. The rules for a freed extra place (C3 to C5) are part of EVR-30. |

## EVR-29 · SR-6 changed by CR-1: the registration list shows role-holders first (cycle 3, after the review of PR #38)

| Field | Content |
|---|---|
| Work item and test | EVR-29, `RoleHolderWaitingOrderIT` (`theRegistrationListShowsAMarkedLaterEntryBeforeAnUnmarkedEarlierEntry`, `theRegistrationListKeepsRequestTimeOrderBetweenTwoMarkedEntries`). Source: EVR-29 AC1 ("listed marked first") and AC2. The review of PR #38 (point 1) found that the position was right but `GET /api/events/{eventId}/registrations` still listed the entries in request-time order |
| Author(s) | Egehan |
| Red | `649422b`, tag `tdd/EVR-29-red-list`, [CI run 50687866483](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50687866483) (failure). `Tests run: 148, Failures: 2, Errors: 0` (integration tests), both `containsExactly` with the two entries swapped: the Waitlisted entries came in request-time order, because `listForEvent` used `findByEventIdOrderByRequestedAtAsc`. All other tests passed, so it was not a compile or environment error. |
| Green | `8db0569`, `listForEvent` uses `findByEventIdInListOrder`: entries that are not Waitlisted in request-time order, then the Waitlisted entries by `role_holder DESC, requested_at, request_seq` (the order of SR-6 and SR-8). Local full suite with Docker before the commit: 148 integration tests and 3 unit tests, 0 failures. [CI run 50688049098](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50688049098) (`build-and-test` success). |
| Refactor | None: one query with the `ORDER BY` of the existing waiting-list queries. |
| Replaced tests | None: no test checked the order of the list; the tests that read it filter by status or student, and all pass without a change. |

## EVR-38 · SR-13: a registration adds one state-change record with the student as actor (cycle 1)

| Field | Content |
|---|---|
| Work item and test | EVR-38, `StateChangeLogIT` (`registrationThatGetsAPlaceAddsOneRecordWithTheStudentAsActor`, `registrationOnAFullEventAddsOneWaitlistedRecord`; guards `duplicateRegistrationAddsNoRecord`, `registrationAfterTheDeadlineAddsNoRecord`). Source: SR-13 (SRS v1.4), A22; AC of EVR-38 updated on 18 Dec to the current SR-13 statement (waiting-list placement in scope) |
| Author(s) | Ege |
| Red | `5ac026d`, tag `tdd/EVR-38-red`, [CI run 50296943196](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50296943196) (failure: `build-and-test` failed with `Tests run: 132, Failures: 2`; `image` and `deploy-test` skipped). A compile-only skeleton came first (`d0b0f5e`: table `state_change` in V6, `StateChange`, `StateChangeRepository`, nothing recorded), so both tests fail on behaviour: `Expected size: 1 but was: 0`. The two guards pass at Red and must keep passing. |
| Green | `f8b7602`: `register` saves one `StateChange` (previous state null, new state REGISTERED or WAITLISTED, time of the request, actor the student, cause null) in the same transaction; rejected requests throw before it. Tests changed on purpose: `EventRegistrationFlowIT`, `RegistrationConcurrencyIT` and `RegistrationLockDeadlineIT` delete their own entries, so they now delete the state-change records of those entries first (foreign key); no test removed. [CI run 50297527134](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50297527134) (success: `Tests run: 132, Failures: 0`; all four jobs green). |
| Refactor | None yet: one private method `recordNewEntry`. Cycle 2 (cancellation, promotion) and cycle 3 (attendance) will show whether a shared recording method is needed. |
| Note | Migration number: written as V6 in `d0b0f5e`; renamed to V7 on 19 Dec because V5 (EVR-28, PR #25) and V6 (EVR-30, PR #45) reached main first. The actor of a registration is the `studentId` of the request until EVR-36 takes it from the login. |

## EVR-38 · SR-13: a cancellation records the caller, a promotion records SYSTEM and the cancellation as cause (cycle 2)

| Field | Content |
|---|---|
| Work item and test | EVR-38, `StateChangeLogIT` (`studentCancellingARegisteredEntryAddsOneRecordWithTheStudentAsActor`, `organizerCancellingAnEntryAddsOneRecordWithTheOrganizerAsActor`, `promotionAddsARecordWithActorSystemAndTheCancellationAsCause`; guard `cancellationByAnotherStudentAddsNoRecord`). Source: SR-13 (SRS v1.4), A22; AC of EVR-38 (cancellation: actor the caller, student or organizer; promotion: actor SYSTEM, cause "CANCELLATION by <actor id>"; rejected request: no record) |
| Author(s) | Ege |
| Red | `4385107`, tag `tdd/EVR-38-red-cancel`, [CI run 50518159784](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50518159784) (failure: `build-and-test` failed with `Tests run: 144, Failures: 3`; `image` and `deploy-test` skipped). The three new tests fail on behaviour: `Expected size: 1 but was: 0` (only the registration record exists). The guard and the four tests of cycle 1 pass at Red. |
| Green | `543bcb7`: `cancel` saves one `StateChange` for the cancelled entry (previous state, CANCELLED, time from the clock, actor the caller, cause null) and, when a Waitlisted entry is promoted, one for it (WAITLISTED to REGISTERED, same time, actor `SYSTEM`, cause `CANCELLATION by <actor id>`), in the same transaction. FORBIDDEN and the other checks throw before it. [CI run 50518562773](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50518562773) (success: `Tests run: 144, Failures: 0`; all four jobs green). |
| Refactor | `e9c8bb3`: `recordNewEntry` now calls the new `recordChange`, so one method saves every record; full suite green locally (144 integration tests). |
| Note | The test calls the service with an `Actor`, so it does not change when EVR-36 takes the actor from the login (only the controller changes). Until EVR-36 the API takes `actorId` from the request. Cycle 3 adds attendance (actor the Organizer). |

## EVR-38 · SR-13: marking attendance records the marking Organizer as actor (cycle 3)

| Field | Content |
|---|---|
| Work item and test | EVR-38, `StateChangeLogIT` (`markingAttendedAddsOneRecordWithTheMarkingOrganizerAsActor`, `markingNoShowAddsOneRecordWithTheMarkingOrganizerAsActor`; guard `markingAttendanceBeforeTheStartAddsNoRecord`). Source: SR-13 (SRS v1.4), SR-10, CL-4 (any Organizer may mark); AC of EVR-38, update of 18 Dec (attendance: REGISTERED to ATTENDED or NO_SHOW, actor the Organizer, cause empty) |
| Author(s) | Ege |
| Red | `012ce2b`, tag `tdd/EVR-38-red-attendance`, [CI run 50520149729](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50520149729) (failure: `build-and-test` failed with `Tests run: 147, Failures: 2`; `image` and `deploy-test` skipped). A compile-only skeleton came first (`a3b8ffc`: `markAttendance(registrationId, result, actor)` calls the existing two-argument method and records nothing), so both tests fail on behaviour: `Expected size: 1 but was: 0`. The guard passes at Red. ORG-02 marks in the first test: it is not the organizer of the event, so the test shows that the actor is the Organizer who marks. |
| Green | `98e230a`: the three-argument `markAttendance` marks through the existing method and then saves one `StateChange` (REGISTERED, the result, time from the clock, actor the marking Organizer, cause null) in the same transaction. The previous state is always REGISTERED, because SR-11 lets only a Registered entry reach ATTENDED or NO_SHOW; a rejected marking throws before the record. [CI run 50520733286](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50520733286) (success: `Tests run: 147, Failures: 0`; all four jobs green). |
| Refactor | None yet: the two-argument method stays for the attendance endpoint and for `AttendanceIT` (EVR-51). It is removed when the endpoint takes the actor from the login; the endpoint then calls the three-argument method. |
| Note | Until that switch an attendance marked through the API is not recorded; the switch is part of EVR-38 and comes before review (way of reading the login to be agreed with Gökçe for EVR-36). |

## EVR-38 · SR-13: a rolled-back state change leaves no record (guard, no Red)

| Field | Content |
|---|---|
| Work item and test | EVR-38, `StateChangeRollbackIT` (`rolledBackRegistrationLeavesNoRecord`, `rolledBackCancellationWithPromotionLeavesNoRecord`, `rolledBackAttendanceMarkingLeavesNoRecord`). Source: SR-13, AC of EVR-38 "the record is written in the same transaction: if the state change is rolled back, no record remains" |
| Author(s) | Ege |
| Red | None: cycles 1-3 already save the record in the transaction of the change, so the three tests passed when written (`e444dee`). This is a guard, not a TDD cycle. To check that it can fail, the save of a record for an existing entry was moved into its own transaction (`REQUIRES_NEW`) locally and not committed: `rolledBackCancellationWithPromotionLeavesNoRecord` and `rolledBackAttendanceMarkingLeavesNoRecord` failed on the record count (`expected: 2L`, `expected: 1L`). For a new entry the foreign key already rejects a record written outside the transaction of the entry. |
| Green | No production change. Full suite green locally (150 integration tests). |
| Refactor | None. |
| Note | The class has no class-level `@Transactional`: the setup is committed, the operation runs in a transaction marked rollback-only, and the counts are read after it ended. It removes its own rows (state-change records first, foreign key). |


## EVR-38 · SR-13: attendance marked through the API records the logged-in Organizer (cycle 4)

| Field | Content |
|---|---|
| Work item and test | EVR-38, `StateChangeLogIT.attendanceMarkedThroughTheApiRecordsTheLoggedInOrganizerAsActor`; `AttendanceIT` (EVR-51) changed in Refactor. Source: SR-13; ADR-003 decision point 2 (the actor comes from the login); test asked by Gökçe on PR #46 (19 Dec) |
| Author(s) | Ege |
| Red | `48557f5`, tag `tdd/EVR-38-red-api-actor`, [CI run 50532679246](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50532679246) (failure: `build-and-test` failed with `Tests run: 151, Failures: 1`; `image` and `deploy-test` skipped). ORG-02 logs in and marks ATTENDED over HTTP; the request answers 200 but no record is added (`Expected size: 1 but was: 0`), because the endpoint still called the two-argument method. |
| Green | `353409e`: `CurrentActor.from(Authentication)` in the api package (login name as id, role from the `ROLE_` authority; agreed with Gökçe, so the domain does not depend on Spring Security, ADR-003 point 3), and the attendance endpoint takes `Authentication` and calls the three-argument method. [CI run 50533044285](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50533044285) (success: `Tests run: 151, Failures: 0`; all four jobs green). |
| Refactor | `f6af79a`: the two-argument `markAttendance` is removed; the remaining method checks, marks and records. `AttendanceIT` (Gökçe, EVR-51) passes an Organizer to the service in 10 calls; no assertion changed. Full suite green locally (151 integration tests). |
| Note | EVR-36 uses the same `CurrentActor` for cancel and register (Gökçe updates the scope of EVR-36). |

## EVR-38 · SR-13: an accepted id of up to 64 characters is stored whole as the actor (review fix, cycle 5)

| Field | Content |
|---|---|
| Work item and test | EVR-38, `StateChangeLogIT.registrationWithASixtyFourCharacterIdRecordsTheWholeIdAsActor`. Source: SR-13; review of PR #46 by Melisa (20 Dec, point 1): `actor_id` was VARCHAR(50) while `student_id` and `organizer_id` are VARCHAR(64) in V1 |
| Author(s) | Ege |
| Red | `fbd2367`, tag `tdd/EVR-38-red-actor-length`, [CI run 50665013345](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50665013345) (failure: `build-and-test` failed with `Tests run: 158, Failures: 0, Errors: 1`; `image` and `deploy-test` skipped). A registration with a 64-character id is accepted, but the insert of its record fails: `value too long for type character varying(50)`. Through the API the caller would get a 500. |
| Green | `80c9c0d`: `actor_id` is VARCHAR(64) in V7 (V7 is not on main yet, so the file is changed, not a new migration). StateChangeLogIT green locally (13 tests). |
| Refactor | None. |

## EVR-38 · SR-13: cancelling a Waitlisted entry adds one record and no promotion record (guard, no Red)

| Field | Content |
|---|---|
| Work item and test | EVR-38, `StateChangeLogIT.cancellingAWaitlistedEntryAddsOneRecordAndNoPromotionRecord`. Source: SR-13, SR-8; review of PR #46 by Melisa (20 Dec, point 2) |
| Author(s) | Ege |
| Red | None: cycle 2 already records WAITLISTED to CANCELLED with the caller as actor and promotes only when a Registered entry is cancelled, so the test passed when written. This is a guard, not a TDD cycle. To check that it can fail, `freesAPlace` was set to `true` locally and not committed: the test failed (with an error, because the promotion of another waiting entry ran). |
| Green | No production change. StateChangeLogIT green locally (14 tests). |
| Refactor | None. |

## EVR-30 · SR-17: an Organizer opens the extra places of an event (cycle 1)

| Field | Content |
|---|---|
| Work item and test | EVR-30 (CR-1 4/4), `OpenExtraPlacesIT` (`organizerOpensTheExtraPlacesOfOneEvent`, `organizerOfAnotherEventCanOpenTheExtraPlaces`, `openingAlreadyOpenedExtraPlacesIsRejectedAndChangesNothing`, `openingAnEventWithoutExtraQuotaIsRejectedAndChangesNothing`; guards `studentIsForbiddenAndNothingChanges`, `openingAnUnknownEventIsNotFoundAndNothingChanges`). Source: SR-17, client meeting #2 (13 Dec, G6); Requirements Lead decisions of 17 Dec on EVR-30 (an opening that cannot change anything is rejected) |
| Author(s) | Melisa |
| Red | `b60a13b`, tag `tdd/EVR-30-red`, [CI run 50297297987](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50297297987) (failure). `Tests run: 136, Failures: 4` (integration tests): the two opening tests fail with `JSON path "$.extraPlacesOpened" expected:<true> but was:<false>`, the two rejection tests with `Status expected:<409> but was:<200>`. The commit added a skeleton (endpoint, role table row, response field and a service method that returns the event unchanged), so the code compiled; the two guards and all earlier tests passed. It was not a compile or environment error: nothing was opened or checked yet. |
| Green | `5cd8a9b`: `EventService.openExtraPlaces` reads the event with the lock of ADR-002 (`findByIdForUpdate`), rejects an extra quota of 0 (`NO_EXTRA_CAPACITY`) and extra places that are already opened (`EXTRA_PLACES_ALREADY_OPEN`), both 409, and then sets `Event.extraPlacesOpened`. [CI run 50298239504](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50298239504) (success, all four jobs): 136 integration tests and 3 unit tests, 0 failures. |
| Refactor | No separate step: the only duplication, the "Event not found" error, was moved to one method in the Green commit. |
| Note | The field and migration V6 come from PR #45. Two simultaneous openings are not tested; the lock is expected to let only the first one pass. Filling the free extra places from the waiting list, R3 and C1-C6 follow in later cycles, so SR-17 is not complete with this cycle. |

## EVR-30 · SR-17 (R3): a later request takes a free extra place after the opening (cycle 2)

| Field | Content |
|---|---|
| Work item and test | EVR-30 (CR-1 4/4), `RegisterInOpenedExtraPlacesIT` (R3 `unmarkedRequestTakesAFreeExtraPlaceAfterOpening`; boundary R3/R5 `requestAfterTheLastExtraPlaceIsWaitlisted`; guards R4 `unmarkedRequestIsWaitlistedWhileTheExtraPlacesAreNotOpened`, R1 `freeMainPlaceIsTakenBeforeAnOpenedExtraPlace`). Source: SR-17, client meeting #2 (13 Dec, G6); Decision Table - Place assignment (CR-1), rules R1, R3-R5 |
| Author(s) | Melisa |
| Red | `22016fa`, tag `tdd/EVR-30-red-r3`, [CI run 50509046806](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50509046806) (failure). `Tests run: 146, Failures: 2` (integration tests): the R3 test and the boundary test fail with `expected: REGISTERED but was: WAITLISTED`, because `register` did not look at `extraPlacesOpened`. No production code was changed in this commit and the code compiled; the two guards and all earlier tests passed. |
| Green | `004c17d`: when no main place is free and the extra places are opened, `RegistrationService.register` counts the Registered entries in extra places under the event lock (ADR-002) and gives an extra place while the count is below the extra quota (ADR-005 point 3). [CI run 50509379395](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50509379395) (success, all four jobs): 146 integration tests and 3 unit tests, 0 failures. |
| Refactor | None in this cycle. PR #49 adds a method with the same count (`hasFreeExtraPlace`); the duplication can be removed when both are on `main`. |
| Note | Concurrent requests for the last extra place are not tested. Filling the free extra places from the waiting list at the opening and C1-C6 follow in later cycles, so SR-17 is not complete with this cycle. |

## EVR-30 · SR-17: opening fills the free extra places from the waiting list (cycle 3)

| Field | Content |
|---|---|
| Work item and test | EVR-30 (CR-1 4/4), `FillExtraPlacesOnOpeningIT` (`openingGivesTheFreeExtraPlacesToTheEarliestWaitingEntries`, `extraPlaceLeftAfterTheWaitingListIsEmptyGoesToALaterRequest`, `laterRequestDoesNotOvertakeTheWaitingList`, boundary `openingFillsOnlyTheExtraPlacesThatAreStillFree`; guards `openingWithoutWaitingEntriesLeavesTheExtraPlacesFree`, `waitingEntryOfAnotherEventStaysWaitlisted`). Source: SR-17, client meeting #2 (13 Dec, G6); acceptance criteria of EVR-30; order of SR-6 |
| Author(s) | Melisa |
| Red | `05f18f0`, tag `tdd/EVR-30-red-fill`, [CI run 50662197958](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50662197958) (failure). `Tests run: 158, Failures: 4` (integration tests): the four tests fail with `expected: REGISTERED but was: WAITLISTED`, because `openExtraPlaces` only marked the extra places as opened and promoted nobody. The code compiled; the two guards and all earlier tests passed. The run is on the merge commit `fc54f0b` (PR #47 branch with `main`), because CI does not start while the branch conflicts with `main`; the test file is the same as in `05f18f0`. |
| Green | `651774f`: after the opening, `EventService.openExtraPlaces` promotes the earliest Waitlisted entry to an extra place while an extra place is free and somebody is waiting, in the same transaction and under the event lock (ADR-002, ADR-005 point 3). [CI run 50662719847](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50662719847) (success, all four jobs): 158 integration tests and 3 unit tests, 0 failures. |
| Refactor | None in this cycle: the order comes from `findEarliestWaitlisted`, which `cancel` already uses. The count of used extra places is now in `register` and here (and in PR #49); the duplication can be removed when all are on `main`. |
| Note | A request that arrives at the same time as the opening is not tested. The state-change records of these promotions (SR-13) follow after PR #46, role-holders first after PR #38, and C3-C5 in a later cycle. |

## EVR-30 · SR-8, SR-17 (C5): a freed extra place stays free while the extra places are not opened (cycle 4)

| Field | Content |
|---|---|
| Work item and test | EVR-30 (CR-1 4/4), `CancelByPlaceTypeIT` (C5 `freedExtraPlaceStaysFreeWhenTheExtraPlacesAreNotOpened`; C5 then R2 `extraPlaceThatStayedFreeGoesToAnEntryMarkedAfterwards`; guards C2 `freedMainPlaceGoesToTheFirstWaitingEntryWithoutAnOpening`, C3 `freedExtraPlaceGoesToTheWaitingRoleHolderWithoutAnOpening`, C4 `freedExtraPlaceGoesToTheFirstWaitingEntryAfterTheOpening`, C6 `freedExtraPlaceStaysFreeWhenNobodyIsWaiting`). Source: Decision Table - Place assignment (CR-1), section 2; client meeting #2 (13 Dec, G3 to G6) |
| Author(s) | Melisa |
| Red | `4f0c3c5`, tag `tdd/EVR-30-red-c5`, [CI run 50757356720](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50757356720) (failure). `Tests run: 176, Failures: 2, Errors: 0` (integration tests): C5 fails with `expected: WAITLISTED but was: REGISTERED`, because `cancel` gave the freed extra place to an unmarked entry; the second test fails with `expected: REGISTERED but was: WAITLISTED`, because the place was then no longer free for the role-holder. The four guards and all other tests passed. |
| Green | `f60b755`: in `RegistrationService.cancel`, the first waiting entry takes the freed place only if it is a main place, the entry is a role-holder or the extra places are opened. [CI run 50758878861](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50758878861) (success, all four jobs): 176 integration tests and 3 unit tests, 0 failures. |
| Refactor | None: one condition in its own method. |
| Replaced tests | None. |
| Note | C2, C3, C4 and C6 are guards, not TDD cycles: they passed at Red. C1 is covered by `RoleHolderWaitingOrderIT` (EVR-29). The rule looks only at the first waiting entry, so it needs the role-holders-first order of PR #38. The state-change records of these promotions (SR-13, PR #46) came in with the merge of main (`91795cc`); if the freed place stays free, nobody is promoted and there is no promotion record. |

## EVR-30 · SR-13 for SR-17: promotions at the opening and later requests in an extra place are recorded (cycle 5)

| Field | Content |
|---|---|
| Work item and test | EVR-30 (CR-1 4/4), `StateChangeOnOpeningIT` (`openingAddsOneSystemRecordForEachPromotedEntryWithTheOpeningAsCause`, `registrationInAnOpenedExtraPlaceAddsOneRecordWithTheStudentAsActor`; guards `openingWithoutWaitingEntriesAddsNoRecord`, `rejectedSecondOpeningAddsNoRecord`). Source: SR-13, A22; review of PR #51 (Ege, 21 Dec) |
| Author(s) | Melisa |
| Red | `64ca0d4`, tag `tdd/EVR-30-red-records`, [CI run 50784696582](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50784696582) (failure). `Tests run: 179, Failures: 2` (integration tests): both tests fail with `Expected size: 1 but was: 0`, because `openExtraPlaces` and the R3 branch of `register` changed the state of an entry without a record. Only the test class was added in this commit and the code compiled; the two guards and all earlier tests passed. The state-change log itself (PR #46) was merged into the branch before, in `8c10670`. |
| Green | `8a27db1`: `EventService.openExtraPlaces` takes the logged-in Organizer (ADR-003) and saves one record for each promotion, `WAITLISTED` to `REGISTERED`, with the actor `SYSTEM`, the cause `EXTRA_PLACES_OPENED by <organizer id>` and the time read after the event lock (ADR-002 decision point 5). The R3 branch of `register` uses `recordNewEntry` like every other new entry. The calls in `FillExtraPlacesOnOpeningIT` and `RegisterInOpenedExtraPlacesIT` have the new parameter; their assertions are unchanged. [CI run 50785509517](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50785509517) (success, all four jobs): 179 integration tests and 3 unit tests, 0 failures. |
| Refactor | None in this cycle. |
| Note | An opening without waiting entries is not recorded (known limitation, Requirements Lead, 19 Dec). Cycle 4 (freed extra places) is in PR #54. |

## EVR-30 · SR-13, SR-17: a rolled-back opening of the extra places promotes nobody and leaves no record (guard, no Red)

| Field | Content |
|---|---|
| Work item and test | EVR-30 (CR-1 4/4), `StateChangeRollbackIT.rolledBackOpeningOfTheExtraPlacesPromotesNobodyAndLeavesNoRecord`. Source: SR-13 (same transaction), SR-17; review of PR #51 by Ege (21 Dec) |
| Author(s) | Melisa |
| Red | None: the opening, the promotions and their records already run in one transaction (cycles 3 and 5), so the test passed when written (`2efbf5e`). This is a guard, not a TDD cycle. |
| Green | No production change. [CI run 51053035660](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/51053035660) (success, all four jobs): 217 integration tests and 3 unit tests, 0 failures. |
| Refactor | None. |
| Note | The event of the class now has an extra quota of 1 instead of 0; the other three tests are otherwise unchanged and pass. |

## EVR-63 · SR-9 (CR-3): the cancellation limit is the event start for an Organizer and for a Waitlisted entry

| Field | Content |
|---|---|
| Work item and test | EVR-63, `CancellationTimeLimitIT` (AC1 `organizerCancellationInTheLastThreeHoursIsAcceptedAndPromotesTheWaitlistedEntry`, `organizerCancellationAtExactlyTheStartIsAccepted`; AC3 `cancellingAWaitlistedEntryAfterTheStartIsRejected`; AC3b `organizerCancellationOfAWaitlistedEntryAfterTheStartIsRejected`; guards: `organizerCancellationOfARegisteredEntryAfterTheStartIsRejected`, `cancellingAWaitlistedEntryAtExactlyTheStartIsAccepted`, and AC4 `cancellingAWaitlistedEntryAfterTheLimitIsAccepted`, which already existed). Source: Change Log CR-3 (client answers to A20 and A23, 17 Dec). The exact start instant is accepted (Requirements Lead, comment on EVR-63, 18 Dec). |
| Author(s) | Yaren |
| Red | `2040548`, tag `tdd/EVR-63-red`, [CI run 50360299971](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50360299971) (failure: 133 integration tests, 4 failures, 0 errors). Local run: `CancellationTimeLimitIT` `Tests run: 14, Failures: 4, Errors: 0`. The two Organizer tests failed because `cancel` threw `DomainException` `CANCELLATION_CLOSED` from `checkCancellationTimeLimit`: the 3-hour limit was also applied to Organizers. The two Waitlisted tests failed with `Expecting code to raise a throwable`: a Waitlisted entry had no limit at all. The code compiled and the other tests passed, so it was not a compile or environment error. |
| Green | `ad48571`, `checkCancellationTimeLimit(registration, event, actor)` first chooses the limit (the event start for an Organizer or a Waitlisted entry, otherwise 3 hours before the start) and then compares the time with it. The error message now states the limit that applied; the code `CANCELLATION_CLOSED` is unchanged. [CI run 50361877011](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50361877011) (success); local full suite 3 unit and 133 integration tests, 0 failures. |
| Refactor | None: the change is in one private method and repeats no code. |
| Note | Requirement change through tests: `organizerCancellationAfterTheLimitIsRejected` (EVR-23, old A20) was replaced by `organizerCancellationInTheLastThreeHoursIsAcceptedAndPromotesTheWaitlistedEntry`. Interim assumptions until the client answers: A25 (an Organizer cannot cancel after the start; the two Organizer tests after the start) and A26 (a Student can cancel a Waitlisted entry in the last 3 hours; AC4). If an answer differs, only these tests and the rule behind them change. The order SR-7, SR-11, SR-9 is unchanged (AC5). Update 19 Dec: the client confirmed A25 and A26 on 18 Dec, so these tests stay as they are. Review of PR #48: `organizerCancellingTheirOwnEntryInTheLastThreeHoursIsAcceptedAndPromotesTheWaitlistedEntry` was added after Green as a guard for an organizer's own entry (A19; Requirements Lead, 19 Dec: the event start is the limit there too). It passed at once, with no production change, so it is not a separate TDD cycle. |
## EVR-48 · SR-7 (CR-2): any Organizer can cancel a registration, not only the organizer of the event

| Field | Content |
|---|---|
| Work item and test | EVR-48, `CancelByAnyOrganizerIT` (AC1 `organizerOfAnotherEventCancelsBeforeTheLimitAndTheWaitlistedEntryIsPromoted`, AC2 `organizerOfAnotherEventCancelsInTheLastThreeHoursAndTheWaitlistedEntryIsPromoted`, guard `organizerOfAnotherEventAfterTheStartIsRejectedByTheTimeLimit`) and `CancelAuthorityIT` (AC4 `organizerOfAnotherEventCanCancel`). AC3 (another student; the organizer's id with the Student role) is covered by the unchanged tests `anotherStudentIsRejected` and `organizerIdWithStudentRoleIsRejected`. Source: Change Log CR-2 (client meeting #2, 13 Dec, G17: the direction team has the same standing); AC2 follows SR-9 as changed by CR-3 (EVR-63). |
| Author(s) | Yaren |
| Red | `88e5615`, tag `tdd/EVR-48-red`, [CI run 50756851759](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50756851759) (failure: 151 integration tests, 4 failures, 0 errors). Local run of the two classes: `Tests run: 8, Failures: 4, Errors: 0`. The three acceptance tests failed with `Expecting code not to raise a throwable` because `checkCancelAuthority` threw `FORBIDDEN` ("Only the owning student or an organizer of the event can cancel"): ORG-02 does not organize the event. The guard failed with `expected "CANCELLATION_CLOSED" but was "FORBIDDEN"`: the authority check rejected ORG-02 before the time check was reached. The code compiled and the other tests passed, so it was not a compile or environment error. |
| Green | `75af395`, `checkCancelAuthority` accepts the owning student or any actor with the `ORGANIZER` role; the event's organizer id is no longer compared. The time limit (SR-9) and the order SR-7, SR-11, SR-9 are unchanged. [CI run 50757800413](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50757800413) (success, all four jobs); local full suite 3 unit and 145 integration tests, 0 failures. |
| Refactor | `bbc7232`: `checkCancelAuthority(registration, actor)` no longer takes the event, which it stopped using in Green. `cancel` still locks the event (ADR-002) and passes it to the time check. Local full suite 3 unit and 145 integration tests, 0 failures; [CI run 50758826394](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50758826394) (success, all four jobs). |
| Note | Requirement change through tests: `organizerOfAnotherEventIsRejected` (EVR-21) was replaced by `organizerOfAnotherEventCanCancel`. The first test run had 3 errors and 1 failure because the three acceptance tests called `cancel` directly; before the Red commit they were wrapped in `assertThatCode(...).doesNotThrowAnyException()`, so the rejection shows as an assertion failure. The tag `tdd/EVR-48-red` was first created on `06d8485` (main) by mistake and was moved to `88e5615` on 21 Dec, before the CI run; no other commit was changed. The local integration test count (145) is lower than in CI (151) because CI tests the branch merged with main, which then included PR #47 (EVR-30). |

## EVR-48 · SR-9: a cancellation is received before it waits for the event lock (cycle 2)

| Field | Content |
|---|---|
| Work item and test | EVR-48, `CancellationLockTimeLimitIT` (`cancellationReceivedBeforeTheLimitIsNotClosedWhileItWaitsForTheLock`). Source: decision of the Requirements Lead on EVR-43 (20 Dec): `cancel` reads the time for the SR-9 limit before the event lock, as `register` does for SR-5 (ADR-002 Decision point 4). Same method as `RegistrationLockDeadlineIT`: the test holds the event lock, sends a Student's cancellation one minute before the 3-hour limit, checks in PostgreSQL that the request waits on a lock, moves the clock five minutes past the limit and releases the lock. |
| Author(s) | Yaren |
| Red | `573aa06`, tag `tdd/EVR-48-red-lock`, [CI run 50761562275](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50761562275) (failure: 152 integration tests, 1 failure, 0 errors). Local run: `Tests run: 1, Failures: 1, Errors: 0`, `Expecting code not to raise a throwable but caught ... DomainException: Cancellation is closed ... accepted until 2026-12-21T15:00:00Z`, thrown by `checkCancellationTimeLimit` called from `cancel`: the time was read after the request had waited for the lock, when the clock was already past the limit. The code compiled, the test confirmed that the request really waited on a lock, and the other tests passed, so it was not a compile or environment error. |
| Green | `503cf96`, `cancel` reads `Instant.now(clock)` first, before it looks up and locks the event, and passes it to `checkCancellationTimeLimit(registration, event, actor, now)`. The limits and the order SR-7, SR-11, SR-9 are unchanged; the 15 tests of `CancellationTimeLimitIT` pass without a change. [CI run 50762190475](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50762190475) (`build-and-test` success: 152 integration tests, 0 failures); local full suite 3 unit and 146 integration tests, 0 failures. |
| Refactor | `ef75240`: only the Javadoc of `checkCancellationTimeLimit`: A25 and A26 are "confirmed by the client on 18 Dec" instead of "interim until the client answers", and it states that `now` is the instant the request was received. No code change; local full suite 3 unit and 146 integration tests, 0 failures; [CI run 50762793420](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50762793420) (success). |
| Note | Done in a separate PR (#55) after the CR-2 cycle (PR #53), so that CR-2 can be merged before the code freeze without waiting for this cycle. Replaced tests: none. The local integration test count (146) is lower than in CI (152) because CI tests the branch merged with main, which then included PR #47 (EVR-30, 6 tests). |

## EVR-48 · SR-13 with SR-9: the cancellation record has the time after the lock, not the time received (guard, no Red)

| Field | Content |
|---|---|
| Work item and test | EVR-48, PR #55, `CancellationLockTimeLimitIT` (`cancellationReceivedBeforeTheLimitIsNotClosedWhileItWaitsForTheLock`, one assertion added). Source: ADR-002 decision point 5 and the domain lead's review of PR #55 (21 Dec): after main with PR #46 (EVR-38, SR-13) came in, `cancel` had two times named `now`. They are now `receivedAt` (SR-9, read before the event lock) and `changedAt` (SR-13, read after the lock, used for the cancellation and the promotion record). The added assertion checks that the cancellation record has `changedAt` = LIMIT + 5 min, the time the lock was released, not the time the request was received. |
| Author(s) | Yaren |
| Red | None: written while resolving the merge with main (`193da20`), where the code already reads the two times separately, so the assertion passed when written. This is a guard, not a TDD cycle. To check that it can fail, `recordChange` in `cancel` was given `receivedAt` instead of `changedAt` locally and not committed: `Tests run: 1, Failures: 1, Errors: 0`, `[the cancellation is recorded at the time it was made, after the lock] expected: 2026-12-21T15:05:00Z but was: 2026-12-21T14:59:00Z` (`CancellationLockTimeLimitIT.java:130`), that is, the record carried the time the request was received. The fault was then removed (file restored from the resolved merge). |
| Green | No new production behaviour; the merge only renames the two times. Local full suite 3 unit and 183 integration tests, 0 failures; [CI run 50797957345](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50797957345) (success, all four jobs). |
| Refactor | None. |
| Note | Also in the merge: the test now removes its state-change records first (foreign key of `state_change`, V7), as the other tests without `@Transactional` do since PR #46; without it, its cleanup would fail on main. |

## EVR-31 · SR-16 (CR-1): role-holder marking and place fields through the API

| Field | Content |
|---|---|
| Work item and test | EVR-31 part 1 (AC2, split 21 Dec; AC3, the S3 acceptance scenario, follows after PR #54), `RoleHolderApiIT` (AC2a `organizerMarksAnEntryAsRoleHolderThroughTheApi`, AC2c `unknownRegistrationIdIsNotFound`, AC2d `registerResponseShowsMainPlaceAndNoRoleHolderMark`, `waitlistedEntryShowsNoPlaceInTheList`; guard AC2b `studentIsForbiddenAndTheEntryIsNotMarked`). Source: Change Log CR-1, EVR-31 AC2, ADR-005 (place type, 17 Dec amendment: no place for a Waitlisted entry), ADR-003 decision point 2 (actor from the login). The marking rule itself is on main (EVR-28, PR #25, `MarkRoleHolderIT`). |
| Author(s) | Gökçe |
| Red | `41f0d25`, tag `tdd/EVR-31-red`, [CI run 50801561876](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50801561876) (failure; the image and deploy jobs were skipped). `Tests run: 184, Failures: 4, Errors: 0` (integration tests). The two endpoint tests failed with `Status expected:<200> but was:<403>` and `Status expected:<404> but was:<403>`: the endpoint did not exist, and every request not listed in SecurityConfig is denied. The two response tests failed with `No value at JSON path "$.place"` and `"$[0].place"`: the entry responses had no place field. Only the test class was added in this commit and the code compiled; the guard and all earlier tests passed. |
| Green | `c6775a9`: `POST /api/registrations/{registrationId}/role-holder` (Organizer only in SecurityConfig) calls `RegistrationService.markRoleHolder` with the logged-in Organizer (`CurrentActor.from`). `RegistrationResponse` gets `place` (null for a Waitlisted entry) and `roleHolder`. Local full suite: 3 unit and 184 integration tests, 0 failures. [CI run 50802067887](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50802067887) (success, all four jobs). |
| Refactor | None: the endpoint is one call to the existing service method, and the place and mark are mapped in the one existing `RegistrationResponse.from`. |
| Note | The guard `studentIsForbiddenAndTheEntryIsNotMarked` passed before the endpoint existed (deny by default) and still passes with the endpoint (role check in SecurityConfig and in the service), so it is not part of the Red. Open: the place shown for a Cancelled entry (today the place it freed, as stored per ADR-005); to be confirmed by the Domain Lead. The endpoint name was proposed to the Requirements Lead (EVR-28 owner) on 21 Dec. |

## EVR-64 · SR-12, SR-17: the event summary shows whether the extra places are opened (EVR-50 cycle 3)

| Field | Content |
|---|---|
| Work item and test | EVR-64 (split from EVR-50 AC6 in the review of PR #40, 18 Dec), `EventSummaryIT` cycle 3 (AC1 `summaryShowsThatTheExtraPlacesAreNotOpened`, `summaryShowsThatTheExtraPlacesAreOpened`). Source: SR-12, SR-17; Requirements Lead decision (1) of 16 Dec on EVR-50 (the summary also shows whether the extra quota has been opened). |
| Author(s) | Ege |
| Red | `a01c278`, tag `tdd/EVR-64-red`, [CI run 50842211378](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50842211378) (failure: 190 integration tests, 2 failures, 0 errors). Both new tests failed with `No value at JSON path "$.extraPlacesOpened"`: the summary had no such field. The code compiled and the other 8 tests of the class and all earlier tests passed, so it was not a compile or environment error. |
| Green | `ebef899`: `EventSummary` has `extraPlacesOpened`, filled from `Event.isExtraPlacesOpened()`. `EventSummaryService.summarize` runs with `@Transactional(readOnly = true, isolation = REPEATABLE_READ)`, so on PostgreSQL the event and the counts are read from the same snapshot (review of PR #40, point 4; Ege's decision, 21 Dec). Local full suite 3 unit and 190 integration tests, 0 failures. [CI run 50844076897](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50844076897) (success, all four jobs, attempt 2). |
| Refactor | No separate step: the change is one field and one annotation. |
| Note | Attempt 1 of the Green CI run failed only in `deploy-test`: the image build could not fetch `apache-maven-3.10.2-bin.tar.gz` in all three EVR-66 attempts (1.7 s, 12 s, 32 s); `build-and-test` was green. Only the failed job was re-run, with no change. The REPEATABLE READ part is not covered by a test: the integration tests run inside one test transaction, and a summary read between the two queries of an opening is not reproduced. The opened test only shows that the flag and the counts agree within the test transaction; the class is `@Transactional`, so `summarize` joins it and REPEATABLE READ is not applied in this test. |

## EVR-53 · AC1 log check: a registration, a rejected registration and a cancellation leave a log line

| Field | Content |
|---|---|
| Work item and test | EVR-53 (AC1, AC2), `OperationLogIT` (`registrationLeavesALineWithEventStudentAndResult`, `rejectedRegistrationLeavesALineWithPathAndErrorCode`, `cancellationLeavesALineWithRegistrationEventActorAndResult`, `logsHoldNoPasswordAndNoAuthorizationHeader`); the lines are read from the console output (`OutputCaptureExtension`). |
| Author(s) | Ege |
| Red | `05dd447`, tag `tdd/EVR-53-red`, [CI run 50881526939](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50881526939) (failure: 192 integration tests, 4 failures, 0 errors, all in `OperationLogIT`; `image` and `deploy-test` skipped). Local run of the class: `Tests run: 4, Failures: 4, Errors: 0`. Every test failed on the missing log line; the HTTP status checks (201, 409, 200) passed. Before this change `src/main` had no log statement of its own. |
| Green | `0debcc4`: `RegistrationController` logs `register event=… student=… result=…` and `cancel registration=… event=… actor=… result=…` at INFO after the service returned, so after its transaction committed (a rolled-back operation is not logged). `GlobalExceptionHandler` logs every `DomainException` at WARN as `rejected <method> <path> code=<code>`; body, query string and headers are not logged. Local full suite 3 unit and 192 integration tests, 0 failures. [CI run 50882560609](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/50882560609) (success, all four jobs). |
| Refactor | None: two log calls in the controller and one in the exception handler. |
| Note | Test deploy check (21 Dec, local `docker compose` on `0debcc4`, non-default `DEMO_PASSWORD`): smoke test passed; one registration, one repeated registration (409 `DUPLICATE_REGISTRATION`) and one cancellation left the three lines in `docker compose logs app`; the password, the Basic token and the word "authorization" occur 0 times in the log. Not logged: requests rejected by Spring Security (401, 403) and validation errors (400), which do not reach the `DomainException` handler. The line format and the level changed in cycle 2 below. |

### Cycle 2: no student id in the log (review of PR #62)

| Field | Content |
|---|---|
| Work item and test | EVR-53 (AC1, AC2), `OperationLogIT`, now 5 tests: the register and cancel lines name the registration id, rejected lines are at INFO, a duplicate rejected by the unique constraint is logged (`duplicateRejectedByTheConstraintLeavesALineAndNoStudentId`), and no student id occurs in the output. In the constraint test a spy makes the service check miss the stored entry, so the insert really violates the constraint. |
| Author(s) | Ege |
| Red | `e384be4`, tag `tdd/EVR-53-red-review`, [CI run 51046465012](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/51046465012) (failure: 215 integration tests, 5 failures, 0 errors, all in `OperationLogIT`; `image` and `deploy-test` skipped). The constraint test also showed a second leak: Hibernate logged the PostgreSQL error detail `Key (event_id, student_id)=(…, S-0001) already exists`. |
| Green | `563d0ca`: `register registration=… event=… result=…` and `cancel registration=… event=… result=…`; the constraint duplicate leaves the same `rejected` line as the service check; rejections at INFO; `logServerErrorDetail=false` for the PostgreSQL driver, so the row values stay out of the application log. Local full suite 3 unit and 215 integration tests, 0 failures. [CI run 51047210596](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/51047210596) (success, all four jobs). |
| Refactor | None. |
| Note | Local `docker compose` check (22 Dec, `563d0ca`, non-default `DEMO_PASSWORD`): smoke test passed; the three lines are in the app log; student ids, the password, the Basic token and "authorization" occur 0 times. Not covered: the log of the PostgreSQL container itself, which can still hold the error detail of a constraint violation. |

## EVR-36 · SR-15, SR-7: the caller comes from the login, not from the request

| Field | Content |
|---|---|
| Work item and test | EVR-36, `LoginIdentityIT` (11 tests): register (2 tests) and create event (2 tests) use the logged-in user, with another id in the body and with no id; cancel (5 tests) covers a student who claims to be the organizer in the parameters, another student, the owner, another Organizer (CR-2) and an unknown id. Guards: `cancellingWithAnInvalidIdIsAValidationError`, `cancellingWithoutALoginIsUnauthenticated`. Source: ADR-003 decision point 2; SR-14 for the error cases; Risk Register R20 (review of PR #22). |
| Author(s) | Gökçe (Red), Ege (Green) |
| Red | `b10b413`, tag `tdd/EVR-36-red`, [CI run 51071353359](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/51071353359) (failure: 235 integration tests, 9 failures, 0 errors, all in `LoginIdentityIT`; `image` and `deploy-test` skipped). The main case failed with `Status expected:<403> but was:<200>`: a student who sent `actorId=ORG-01` and `role=ORGANIZER` cancelled another student's entry. With another id in the body, the id of the body was stored (`$.studentId` expected `S-0001` but was `S-0002`; `$.organizerId` expected `ORG-02` but was `ORG-01`). The other six got 400 because the id was still required in the request. The code compiled and all other tests passed, so it was not a compile or environment error. |
| Green | `6f5a9a5`: create event, register and cancel take the caller from `CurrentActor.from(authentication)`. `organizerId` and `studentId` are no longer request fields and `actorId` and `role` no longer parameters; if they are sent, they are ignored. The rules in the services did not change. Local full suite 3 unit and 233 integration tests, 0 failures. [CI run 51076450339](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/51076450339) (success, all four jobs). |
| Refactor | None: `CurrentActor` already existed (EVR-38). |
| Note | Changed with Green because the request format changed: the older API tests log in as the student instead of sending an id, and `organizerCanRegisterForAnEvent` now also checks that the entry belongs to `ORG-01` (A19). Deleted from `ApiErrorContractIT`: `registrationWithoutStudentIdIsRejectedAsValidationError` and `cancellationWithoutActorIsRejectedAsValidationError`, because the fields they checked no longer exist (235 - 2 = 233 tests). `EventRegistrationFlowIT` needs five students and there are three demo students, so it uses a Spring Security test user; the HTTP Basic login is covered by `LoginIdentityIT`. No endpoint has a required query parameter now, so the `Missing parameter` answer in `GlobalExceptionHandler` is not reached by any test. `scripts/smoke-test.sh` still sends the ids, because release v0.1.0 reads them (rollback, NFR-5). |
