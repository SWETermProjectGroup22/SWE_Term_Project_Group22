#!/usr/bin/env bash
# Smoke test of a running deploy (EVR-37): the main flow over HTTP with the demo logins.
#   BASE_URL=http://localhost:8080 DEMO_PASSWORD=... scripts/smoke-test.sh
# On a deploy the password must not be the public default "demo-password"; for a local run
# with the default, set ALLOW_DEFAULT_PASSWORD=1.
# Exit code 0 only if every check passes. A request without an answer within 10 s counts as failed (status 000).
set -uo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
: "${DEMO_PASSWORD:?DEMO_PASSWORD must be set}"
DEFAULT_PASSWORD="demo-password"

body_file="$(mktemp)"
trap 'rm -f "$body_file"' EXIT
failed=0

# call METHOD PATH [USER] [JSON] -> prints the HTTP status; the response body is in $body_file
call() {
  local method="$1" path="$2" user="${3:-}" json="${4:-}"
  local args=(-s --max-time 10 -o "$body_file" -w '%{http_code}' -X "$method" -H 'Content-Type: application/json')
  [ -n "$user" ] && args+=(-u "$user")
  [ -n "$json" ] && args+=(-d "$json")
  curl "${args[@]}" "$BASE_URL$path"
}

check() { # NAME EXPECTED ACTUAL
  if [ "$2" = "$3" ]; then
    echo "PASS  $1 ($3)"
  else
    echo "FAIL  $1: expected $2, got $3"
    echo "      response: $(head -c 300 "$body_file")"
    failed=1
  fi
}

contains() { # NAME TEXT
  if grep -q "$2" "$body_file"; then echo "PASS  $1"; else echo "FAIL  $1: response has no $2"; failed=1; fi
}

organizer="ORG-01:$DEMO_PASSWORD"
student="S-0001:$DEMO_PASSWORD"
deadline="$(date -u -d '+7 days' +%Y-%m-%dT%H:%M:%SZ)"
start="$(date -u -d '+8 days' +%Y-%m-%dT%H:%M:%SZ)"
end="$(date -u -d '+8 days 3 hours' +%Y-%m-%dT%H:%M:%SZ)"

echo "Smoke test against $BASE_URL"

check "health check is open without login" 200 "$(call GET /actuator/health)"
contains "health status is UP" '"status":"UP"'

check "create event without login is rejected (SR-15)" 401 "$(call POST /api/events)"

if [ "$DEMO_PASSWORD" = "$DEFAULT_PASSWORD" ]; then
  if [ "${ALLOW_DEFAULT_PASSWORD:-0}" = "1" ]; then
    echo "SKIP  default password check (ALLOW_DEFAULT_PASSWORD=1, local run)"
  else
    echo "FAIL  DEMO_PASSWORD is the public default; a deploy must set its own"
    failed=1
  fi
else
  check "public default password is rejected" 401 \
    "$(call POST /api/events "ORG-01:$DEFAULT_PASSWORD" '{}')"
fi

# The caller comes from the login (EVR-36). The ids in the bodies below are ignored by this version; they
# stay so that the same script can also check release v0.1.0, which still reads them (rollback, NFR-5).
event_json="{\"title\": \"Smoke test event\", \"capacity\": 1, \"extraCapacity\": 0, \"registrationDeadline\": \"$deadline\",
  \"startTime\": \"$start\", \"endTime\": \"$end\", \"organizerId\": \"ORG-01\"}"
check "organizer creates an event" 201 "$(call POST /api/events "$organizer" "$event_json")"
event_id="$(sed -n 's/.*"id":"\([^"]*\)".*/\1/p' "$body_file")"

if [ -z "$event_id" ]; then
  echo "FAIL  no event id in the response; the remaining checks need it"
  exit 1
fi

check "student registers" 201 \
  "$(call POST "/api/events/$event_id/registrations" "$student" '{"studentId": "S-0001"}')"
contains "registration status is REGISTERED" '"status":"REGISTERED"'

# The event has one place, so the second student goes on the waiting list (SR-6, EVR-55)
check "second student registers for the full event" 201 \
  "$(call POST "/api/events/$event_id/registrations" "S-0002:$DEMO_PASSWORD" '{"studentId": "S-0002"}')"
contains "registration status is WAITLISTED" '"status":"WAITLISTED"'
contains "waiting list position is 1" '"position":1[,}]'

check "student cannot see the registration list (SR-15)" 403 \
  "$(call GET "/api/events/$event_id/registrations" "$student")"

check "organizer sees the registration list" 200 \
  "$(call GET "/api/events/$event_id/registrations" "$organizer")"
contains "list contains S-0001" '"studentId":"S-0001"'

if [ "$failed" -ne 0 ]; then
  echo "Smoke test FAILED"
  exit 1
fi
echo "Smoke test passed"
