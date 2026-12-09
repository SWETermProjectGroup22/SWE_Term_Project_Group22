# TDD evidence

One entry per selected Red-Green-Refactor cycle. Every member contributes at least one.

| Field | Content |
|---|---|
| Work item and test | EVR-n, test name |
| Author(s) | name (pair: both and roles) |
| Red | commit SHA, tag `tdd/EVR-n-red`, failing test output (file or CI link); why the failure shows missing behaviour |
| Green | commit SHA, passing output |
| Refactor | commit SHA, or why no refactoring was needed |

## EVR-12 · SR-3: reject a repeated registration request

| Field | Content |
|---|---|
| Work item and test | EVR-12, `DuplicateRegistrationIT` (`secondRequestWhileRegisteredIsRejected`, `requestAfterCancellationIsRejected`, `differentStudentIsAccepted`) |
| Author(s) | Ege |
| Red | `a30f2f6`, tag `tdd/EVR-12-red`, [CI run 48395678562](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48395678562) (failure). Both rejection tests fail with "Expecting code to raise a throwable": the service stored a second entry for the same student and event, i.e. the rule was missing. `differentStudentIsAccepted` passed, so it was not a compile or environment error. |
| Green | `028d287`, `register` throws `DomainException("DUPLICATE_REGISTRATION")` when the student already has any entry for the event (`existsByEventIdAndStudentId`, CANCELLED included per the 9 Dec decision); [CI run 48395904861](https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22/actions/runs/48395904861) (success). |
| Refactor | None: one guard and one derived repository query. The WAITLISTED case is added when SR-6 (EVR-22) is on main. |
