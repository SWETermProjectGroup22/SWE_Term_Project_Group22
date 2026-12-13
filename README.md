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

Requirements: Docker, Java 21 or newer.

```bash
docker compose up --build        # app on http://localhost:8080
curl http://localhost:8080/actuator/health
```

## Tests

```bash
./mvnw test      # unit tests (no Docker needed)
./mvnw verify    # unit + integration tests (*IT.java, needs Docker)
```

## Working agreements

- One work item = one short-lived branch: `feature/EVR-<id>-<short-name>`.
- Work item ID in every commit message and pull request title.
- `main` is protected: CI must pass and another member must review.
- Core business rules are written test-first (Red -> Green -> Refactor);
  selected cycles are recorded in `docs/tdd-evidence.md`.
- Requirements, board policies, decisions and meeting records are kept in the
  team's Confluence space (linked from the evidence index).
- Only synthetic data. Never commit `.env` or real personal data.
