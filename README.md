# Campus Event Registration and Waiting List

SWE semester project, Group 22 (Topic 3). Method: Kanban.

A REST API that lets a student club run event registrations without overbooking:
event capacity, registration, cancellation, waiting list with automatic promotion,
and attendance marking.

## Team

| Member | Role | GitHub |
|---|---|---|
| Egehan | Requirements Lead + Client Contact | @egehan-isik |
| Yaren | Flow Manager + Quality | @yarenzgr |
| Melisa | Domain Lead | @melisayilmazz |
| Gökçe | API & Test Lead | @gokcecinoglu |
| Ege | DevOps / CI-CD Lead | @EgeKrts120 |

## Run locally

Requirements: Docker with Compose v2. Nothing else is needed to run the app
(Java 21 is only needed to run the tests with `./mvnw`, see below).

```bash
git clone https://github.com/SWETermProjectGroup22/SWE_Term_Project_Group22.git
cd SWE_Term_Project_Group22
docker compose up --build        # PostgreSQL + app on http://localhost:8080
curl http://localhost:8080/actuator/health      # ... "status":"UP"
```

Stop with `docker compose stop`; `docker compose up -d` starts it again with the same data.
`docker compose down -v` deletes the containers and the data. After `docker compose down` without `-v` the next start
also has an empty database, because the database volume has no name.
On Windows, run the `curl` examples in Git Bash, or use `curl.exe` in PowerShell.

### Configuration

Compose reads an optional `.env` file next to `docker-compose.yml`. To change a value,
copy `.env.example` to `.env` and edit it; `.env` is never committed.

| Variable | Local default | Meaning |
|---|---|---|
| `DB_USER`, `DB_PASSWORD` | `eventreg` | PostgreSQL user of the local database |
| `DEMO_PASSWORD` | `demo-password` | Shared password of the demo users (ADR-003) |

The default `demo-password` is public (it is in this repository), so it is **only for
local runs and tests**. A deploy must set its own `DEMO_PASSWORD`: the deploy file has
no default and refuses to start without it (see [Test deploy](#test-deploy)).

### Demo users and login

Every endpoint except `/actuator/health` and Swagger UI needs HTTP Basic login (SR-15). The demo users
are in memory and share `DEMO_PASSWORD`:

| User | Role | May |
|---|---|---|
| `ORG-01`, `ORG-02` | ORGANIZER | create events, view an event, see the registration list, register (A19), cancel |
| `S-0001`, `S-0002`, `S-0003` | STUDENT | view an event, register, cancel their own registration |

Without login the API answers `401 UNAUTHENTICATED`; with a role that is not allowed
`403 FORBIDDEN`. Both use the error body `{"code": ..., "message": ...}` (SR-14).

### Try it

```bash
P=demo-password     # or your DEMO_PASSWORD

# organizer creates an event (dates in UTC; the deadline must be in the future)
# extraCapacity (required, 0 allowed): places for role-holders outside the capacity (CR-1)
curl -u ORG-01:$P -H 'Content-Type: application/json' http://localhost:8080/api/events -d '{
  "title": "Board game night", "capacity": 2, "extraCapacity": 1,
  "registrationDeadline": "2027-01-10T18:00:00Z",
  "startTime": "2027-01-11T18:00:00Z", "endTime": "2027-01-11T21:00:00Z"}'
# -> 201, copy "id" from the response
EVENT=<event id>

# student registers: REGISTERED, or WAITLISTED with a position when the event is full
curl -u S-0001:$P -X POST http://localhost:8080/api/events/$EVENT/registrations

# organizer sees the registration list (a student gets 403)
curl -u ORG-01:$P http://localhost:8080/api/events/$EVENT/registrations
```

Cancelling is `POST /api/registrations/{id}/cancel`, without a body. The caller always comes
from the login: the organizer of a new event, the student who registers and the person who
cancels. An id or a role sent in the request is ignored (ADR-003, EVR-36).
The full API is in the SRS (section 7.1) in Confluence.

### Swagger UI

With the app running, open <http://localhost:8080/swagger-ui/index.html> (the OpenAPI description is at
`/v3/api-docs`). Both open without a login; to call the API, click **Authorize** and log in with a
demo user and `DEMO_PASSWORD`. Every request then carries that login, so the role table above still
applies (EVR-60; used for the NFR-4 session and the demo).

## Tests

```bash
./mvnw test      # unit tests (no Docker needed)
./mvnw verify    # unit + integration tests (*IT.java, needs Docker)
```

`./mvnw verify` also writes the coverage report (JaCoCo) to
`target/site/jacoco/index.html`. The figure covers all application classes without exclusions
(also configuration, controllers and error handling), not only the core business rules.

## Test deploy

The test environment runs the Docker image from GitHub Container Registry (GHCR)
with its database, using `docker-compose.yml` plus `docker-compose.deploy.yml`:

```bash
export APP_IMAGE=ghcr.io/swetermprojectgroup22/swe_term_project_group22:main   # or :0.1.0, :sha-<commit>
export DEMO_PASSWORD=<your own password>      # required, no default here
docker compose -f docker-compose.yml -f docker-compose.deploy.yml pull
docker compose -f docker-compose.yml -f docker-compose.deploy.yml up -d --no-build
```

If the image is private, log in first: `docker login ghcr.io` with your GitHub user
and a token that can read packages.

Check the deploy with the smoke test (health, 401 without login, default password
rejected, create event, register, waiting list when the event is full, 403 and 200 on the
registration list):

```bash
BASE_URL=http://localhost:8080 DEMO_PASSWORD=<same password> bash scripts/smoke-test.sh
```

For a local run with the default password, add `ALLOW_DEFAULT_PASSWORD=1`; without it
the smoke test fails on purpose, because a deploy must not use the public default.

## CI and releases

GitHub Actions (`.github/workflows/ci.yml`) runs on every pull request to `main`,
on every push to `main` and on `v*` tags. Each job starts only if the one before it
passed:

1. **build-and-test**: `./mvnw verify`; the job summary shows test counts and
   coverage; the HTML test reports and the JaCoCo report are uploaded as the
   artifact `test-reports-<commit>`.
2. **image**: builds the Docker image. On a pull request it is only built; on `main`
   and on `v*` tags it is pushed to GHCR. A failing test means no image.
3. **deploy-test**: starts the image with its database, waits for the health check
   (at most 120 s) and runs `scripts/smoke-test.sh` with the repository secret
   `DEMO_PASSWORD`.

**startup-time** runs in parallel to these and stops none of them. It measures NFR-3 on a new
GitHub-hosted runner (ubuntu, 4 CPUs) with only Docker and no cached images:
`docker compose up --build` must bring the health check to UP within 120 s, three times. The times, the runner image and the Docker version
are in the job summary; the official result is the run on `main`. The image build
still starts from nothing in every run; only the Maven download in it is tried up to
3 times (EVR-66), so one short network error at Maven Central does not fail the job.
A retry adds at least 10-30 s to that run's time and shows in the log as
`EVR-66: Maven download failed (attempt n of 3)`. To try it on your
own machine (it keeps your Docker cache, so the times are "warm"):

```bash
RUNS=1 bash scripts/measure-startup.sh
```

Image tags: `sha-<short commit>` for every pushed build, `main` for the latest build
of `main`, and on tag `v0.1.0` also `0.1.0`, `0.1` and `latest`. `latest` points to the
image of the version tag that was pushed last, so it changes with every release; it is
not the newest build of `main`. For a fixed setup or a rollback, use a full version tag
such as `0.1.0`. A release is a `v*` tag on `main` with release notes.

## Working agreements

- One work item = one short-lived branch: `feature/EVR-<id>-<short-name>`.
- Work item ID in every commit message and pull request title.
- `main` is protected: CI must pass and another member must review.
- Core business rules are written test-first (Red -> Green -> Refactor);
  selected cycles are recorded in `docs/tdd-evidence.md`.
- Requirements, board policies, decisions and meeting records are kept in the
  team's Confluence space (linked from the evidence index).
- Only synthetic data. Never commit `.env` or real personal data.

## License

The project is released under the [MIT License](LICENSE). The libraries it uses keep their own licenses.
