# ADR-003: Two in-memory roles with HTTP Basic, API only

**Status:** Accepted (12 Dec 2026). Proposed 10 Dec 2026 by Ege; reviewed by Melisa (architecture
owner) and Yaren. The register rule in Decision point 3 rests on A19, which the client confirmed
on 13 Dec 2026 (client meeting #2, G18).

**Jira:** EVR-19 (role authorization). **Related requirements:** SR-7, SR-10, SR-12, SR-14, SR-15, US-1; A12, A19.

## Context

The system has two kinds of users: an **Organizer**, who creates and runs events, and a
**Student**, who registers for them. Several rules depend on who sends a request:

- SR-7: only the owning student or an Organizer can cancel a registration. Since CR-2 (client,
  13 Dec; EVR-48, PR #53) this is any Organizer; before, only an organizer of the event.
- SR-10: attendance is marked only by an organizer.
- SR-12: the organizer summary is for organizers.

Real authentication (university single sign-on, user accounts, password reset) is out of scope:
the team plan defers it and keeps two in-memory roles, `Organizer` and `Student`. The product is
an API only; there is no web UI. The demo and the acceptance tests use the API directly
(MockMvc in tests, Swagger or curl in the demo).

The API still needs to know **who** the caller is (an id) and **which role** the caller has, so
that the rules above can be tested, including the "unauthorised cancel" acceptance scenario.
Whatever the API accepts as identity is what a tester or a malicious caller can send.

## Decision

**C: Spring Security HTTP Basic with in-memory users.** Use Spring Security with HTTP Basic and a
fixed set of in-memory users.

1. **Users.** A small fixed list of synthetic demo users, `ORG-01`, `ORG-02`
   (role `ORGANIZER`) and `S-0001` to `S-0003` (role `STUDENT`). The user names are the ids the API
   already uses, so EVR-36 can take the actor id from the login without a mapping. Passwords come from
   environment variables, with synthetic values in `.env.example`; `.env` is never committed.
   No real names, student numbers or e-mail addresses.
2. **Identity comes from the login only.** The authenticated user name is the actor id. When an
   organizer creates an event, `organizerId` is the caller's user name; when a student registers,
   `studentId` is the caller's user name. Request bodies, headers and query parameters do **not**
   carry a user or role id.
3. **Two layers of checks.**
   - *Role* checks (which role may call an operation) are configured in the security filter chain,
     following SR-15: create event → `ORGANIZER` (US-1, UR-1); register → `ORGANIZER` or `STUDENT`
     (A19: an organizer may register as a participant for any event, including their own;
     confirmed by the client on 13 Dec, G18); registration list, organizer summary and mark attendance →
     `ORGANIZER` (US-12, UR-6, SR-10).
   - *Ownership* checks that need stored data (the owner of the registration, the organizer of this
     event: SR-7, SR-10, SR-12) are done in the service layer. Services receive the actor as a
     parameter of type `Actor(id, role)` (introduced by EVR-21) and do not read the security
     context, so the rules stay testable with plain integration tests (TDD) without HTTP.
   - Ownership of a registration is decided by **id match**, not by role: the caller owns a
     registration when `actor.id()` equals `registration.getStudentId()`. Because of A19 this also
     covers an organizer who registered for an event as a participant: they can cancel their own
     entry like any other participant. Any Organizer may cancel an
     entry (CR-2, 13 Dec, which closed A12; SR-7, EVR-48) or mark attendance (CL-4, 17 Dec; SR-10,
     EVR-51) for any event, not only the organizer of that event.
4. **Errors follow SR-14.** Missing or wrong credentials → `401` with code `UNAUTHENTICATED`; a role
   or ownership violation → `403` with code `FORBIDDEN`. Both use the `{"code", "message"}` error
   body from the API error contract (EVR-11) and change no stored data. The 401 and the role-check
   403 are raised inside the security filter chain, before any controller runs, so they need their
   own `AuthenticationEntryPoint` and `AccessDeniedHandler` that write this body. An ownership
   violation is a `DomainException("FORBIDDEN")` from a service and goes through
   `GlobalExceptionHandler`, which maps it to `403`.
5. **API only and stateless.** No sessions, no login form, no cookies. CSRF protection is turned
   off because there is no browser session to protect. `/actuator/health` stays open for the health
   check and smoke test (NFR-3); every other endpoint requires a login.

The exact endpoint paths come from the REST API card (EVR-11). This ADR fixes the rules, not the
URLs.

"Role" in this ADR means the **security role** of the caller (`ORGANIZER` or `STUDENT`). A
student's **role-holder status** in the society (change CR-1, deferred to increment 2 by ADR-004)
is a different thing: it is not a security role and is not stored on the demo users. Where that
information comes from is decided with CR-1.

## Alternatives considered

- **A: `X-Actor-Id` and `X-Actor-Role` headers.** Simplest to build and to test, and no extra
  dependency. But the caller chooses both id and role, so any student can claim to be an organizer
  and the "unauthorised cancel" scenario only tests that the header is read, not that access is
  controlled. It would also need its own 401/403 handling.
- **B: user and role as query parameters.** Same weakness as A. In addition, identities end up in
  URLs, server logs and browser history, which conflicts with the rule that logs must not expose
  personal data.
- **D: real authentication (database users, JWT or OAuth2 / university SSO).** Closest to
  production, but it needs user management, token handling and an identity provider. It does not
  fit the time before the code freeze on 22 Dec and is deferred by the team plan.

**C (the decision above)** is chosen because it adds real access control (a student cannot act as
an organizer without that user's password) at a small cost: one starter dependency and a short
configuration class.

## Consequences

- New dependency `spring-boot-starter-security` (and its test starter). Every existing and new
  endpoint test must log in, e.g. with `httpBasic(...)` in MockMvc; tests that call services
  directly are not affected.
- The REST API card (EVR-11, Gökçe) uses the authenticated user name instead of ids in request
  bodies, and its error contract gains `UNAUTHENTICATED` and `FORBIDDEN`. `GlobalExceptionHandler`
  does not see errors from the security filter chain, so EVR-11 also plans a custom
  `AuthenticationEntryPoint` (401) and `AccessDeniedHandler` (403) that write the SR-14 body, with
  integration tests for both.
- SR-7 (EVR-21, Yaren) gets the actor from this design: `cancel(registrationId, actor)` takes an
  `Actor(id, role)` and checks ownership in the service layer. This check stays in the service
  after EVR-19; only the source of the actor changes. Until the EVR-19 code is on `main`, the
  cancel endpoint may read a temporary `actorId` / `role` pair from query parameters, with
  synthetic ids only. This is the weakness described in alternative B, so it is a bridge for tests
  and must not reach the demo: EVR-19 removes the parameters and builds the actor from the
  authenticated user.
- Merge order: the REST API card (EVR-11, PR #12) does not wait for this ADR's code. It merges
  first; the EVR-19 code PR then adds the security configuration and updates its MockMvc tests
  with `httpBasic(...)` in the same PR, so `main` stays green.
- The setup guide lists the demo users and how their passwords are set. Swagger, if used for the
  demo, is configured with HTTP Basic.
- HTTP Basic sends the password with each request, so outside local and test environments it is
  only acceptable over HTTPS. This is a known limitation of the demo setup and is stated in the
  final report.
- The role rules are recorded as a requirement, SR-15 (role authorization) in the SRS, confirmed
  by the Requirements Lead on 11 Dec: a request whose role is not allowed is rejected with `403
  FORBIDDEN` and changes no data. The register rule rests on A19, which the client confirmed on
  13 Dec (G18), so Decision point 3 stays as written. A later change to it goes through the
  Requirement Change Log and this ADR is updated.
