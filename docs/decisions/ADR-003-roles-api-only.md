# ADR-003: Two in-memory roles with HTTP Basic, API only

**Status:** Proposed (10 Dec 2026, Ege). To be accepted after review; architecture owner: Melisa.

**Jira:** EVR-19 (role authorization). **Related requirements:** SR-7, SR-10, SR-12, SR-14, US-1.

## Context

The system has two kinds of users: an **Organizer**, who creates and runs events, and a
**Student**, who registers for them. Several rules depend on who sends a request:

- SR-7: only the owning student or an organizer of the event can cancel a registration.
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

1. **Users.** A small fixed list of synthetic demo users, for example `organizer1`, `organizer2`
   (role `ORGANIZER`) and `student1` to `student3` (role `STUDENT`). Passwords come from
   environment variables, with synthetic values in `.env.example`; `.env` is never committed.
   No real names, student numbers or e-mail addresses.
2. **Identity comes from the login only.** The authenticated user name is the actor id. When an
   organizer creates an event, `organizerId` is the caller's user name; when a student registers,
   `studentId` is the caller's user name. Request bodies, headers and query parameters do **not**
   carry a user or role id.
3. **Two layers of checks.**
   - *Role* checks (which role may call an operation) are configured in the security filter chain:
     create event → `ORGANIZER` (US-1); register → `STUDENT`; mark attendance and organizer summary
     → `ORGANIZER`.
   - *Ownership* checks that need stored data (the student who owns the registration, the organizer
     of this event: SR-7, SR-10, SR-12) are done in the service layer. Services receive the actor
     (id and role) as a parameter and do not read the security context, so the rules stay testable
     with plain integration tests (TDD) without HTTP.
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
- SR-7 (EVR-21, Yaren) gets the actor from this design: the service method for cancel takes the
  actor and checks ownership.
- The setup guide lists the demo users and how their passwords are set. Swagger, if used for the
  demo, is configured with HTTP Basic.
- HTTP Basic sends the password with each request, so outside local and test environments it is
  only acceptable over HTTPS. This is a known limitation of the demo setup and is stated in the
  final report.
- The role rules "only organizers create events" (US-1), "only students register" and "only
  organizers see the summary" are not written as SR statements yet. The Requirements Lead (Egehan)
  confirms them or records them as requirements before they are coded. This includes whether an
  organizer may ever register for another organizer's event; that is a domain rule, not a security
  setting.
