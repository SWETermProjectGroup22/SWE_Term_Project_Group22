#!/usr/bin/env bash
# Rollback rehearsal (EVR-54, NFR-5): new release -> old release -> new release on one database.
#   NEW_IMAGE=<repo>:0.9.0 OLD_IMAGE=<repo>:0.1.0 DEMO_PASSWORD=... scripts/rollback-rehearsal.sh
# Checks: the old release is UP within LIMIT_SECONDS (default 600) after the decision to roll back,
# no stored row is lost or changed by a switch, and both releases pass the smoke test on the newer schema.
# Only the app container is replaced; the database container and its volume stay.
# SKIP_PULL=1 uses images that are already on this machine. Synthetic data only.
# The script removes its own containers and volume at the end. Exit code 0 only if every check passes.
set -euo pipefail
cd "$(dirname "$0")/.."

: "${NEW_IMAGE:?NEW_IMAGE must be set}" "${OLD_IMAGE:?OLD_IMAGE must be set}"
: "${DEMO_PASSWORD:?DEMO_PASSWORD must be set}"
export DEMO_PASSWORD
LIMIT_SECONDS="${LIMIT_SECONDS:-600}"
BASE_URL="http://localhost:8080"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/null}"
project="eventreg-rollback"
work="$(mktemp -d)"

compose() {
  docker compose -p "$project" -f docker-compose.yml -f docker-compose.deploy.yml "$@"
}
say() { echo "$*"; echo "- $*" >> "$SUMMARY"; }
fail() { say "FAIL $*" >&2; exit 1; } # stderr: some callers capture stdout

export APP_IMAGE="$NEW_IMAGE"
finish() {
  local code=$?
  if [ "$code" -ne 0 ]; then
    echo "Rollback rehearsal FAILED; container logs:"
    compose logs --no-color --tail 200 || true
  fi
  compose down -v >/dev/null 2>&1 || true
  rm -rf "$work"
  exit "$code"
}
if [ -n "$(compose ps -aq)" ]; then
  echo "Containers of the project $project already exist; remove them first"
  exit 1
fi
trap finish EXIT

sql() { compose exec -T db psql -U "${DB_USER:-eventreg}" -d eventreg -v ON_ERROR_STOP=1 -At -c "$1" | tr -d '\r'; }

# Counts and a checksum of the full rows: equal counts alone do not show that the content is unchanged.
snapshot() {
  local table
  for table in event registration state_change; do
    sql "SELECT '$table', count(*), md5(coalesce(string_agg(t::text, '|' ORDER BY id), '')) FROM $table t"
  done
  sql "SELECT 'status ' || status, count(*) FROM registration GROUP BY status ORDER BY status"
}

wait_up() { # START_SECONDS LIMIT
  until curl -fs --max-time 5 "$BASE_URL/actuator/health" | grep -q '"status":"UP"'; do
    [ $(( $(date +%s) - $1 )) -lt "$2" ] || fail "health check not UP within $2 s"
    sleep 1
  done
}

# Replaces only the app container. The time starts with the decision, so the image pull is included.
switch_to() { # IMAGE
  local decided stopped up
  decided=$(date +%s)
  export APP_IMAGE="$1"
  [ "${SKIP_PULL:-0}" = "1" ] || compose pull -q app
  stopped=$(date +%s)
  compose stop app
  compose up -d --no-build --no-deps app
  wait_up "$decided" "$LIMIT_SECONDS"
  up=$(date +%s)
  [ "$(docker inspect -f '{{.Config.Image}}' "$(compose ps -q app)")" = "$1" ] || fail "the app does not run $1"
  [ "$(compose ps -q db)" = "$db_container" ] || fail "the database container was replaced"
  say "Switched to \`$1\`: UP $((up - decided)) s after the decision (limit $LIMIT_SECONDS s), app down for $((up - stopped)) s"
}

same_data() { # BEFORE AFTER TEXT
  diff "$1" "$2" || fail "$3: stored data changed"
  say "PASS $3: event, registration and state-change rows are unchanged"
}

smoke() { # RELEASE
  bash scripts/smoke-test.sh || fail "smoke test on $1"
  say "PASS smoke test on \`$1\`"
}

# api EXPECTED_STATUS METHOD PATH USER [JSON]: the response body is in $work/body
api() {
  local args=(-s --max-time 10 -o "$work/body" -w '%{http_code}' -X "$2" -u "$4:$DEMO_PASSWORD" -H 'Content-Type: application/json')
  [ -n "${5:-}" ] && args+=(-d "$5")
  local status
  status=$(cd "$work" && curl "${args[@]}" "$BASE_URL$3")
  [ "$status" = "$1" ] || fail "$2 $3 as $4: expected $1, got $status: $(head -c 300 "$work/body")"
}
body_id() { sed -n 's/^{"id":"\([^"]*\)".*/\1/p' "$work/body"; }
create_event() { # CAPACITY EXTRA
  api 201 POST /api/events ORG-01 "{\"title\": \"Rollback rehearsal\", \"capacity\": $1, \"extraCapacity\": $2,
    \"registrationDeadline\": \"$(date -u -d '+7 days' +%Y-%m-%dT%H:%M:%SZ)\",
    \"startTime\": \"$(date -u -d '+8 days' +%Y-%m-%dT%H:%M:%SZ)\",
    \"endTime\": \"$(date -u -d '+8 days 3 hours' +%Y-%m-%dT%H:%M:%SZ)\"}"
  body_id
}
register() { api 201 POST "/api/events/$1/registrations" "$2"; body_id; } # EVENT USER

# The old release also has to write to the newer schema: a waitlisted entry and a cancellation. It still takes
# the student from the body and the caller of a cancellation from the query (before EVR-36), and it promotes nobody.
write_with_old_release() {
  api 201 POST "/api/events/$first_event/registrations" S-0001 '{"studentId": "S-0101"}'
  old_entry=$(body_id)
  api 200 POST "/api/registrations/$in_main_place/cancel?actorId=S-0002&role=STUDENT" S-0002
  local found
  found=$(sql "SELECT string_agg(status, ' ' ORDER BY request_seq) FROM registration WHERE id IN ('$old_entry', '$in_main_place')")
  [ "$found" = "CANCELLED WAITLISTED" ] || fail "the old release stored: $found"
  say "PASS the old release stored a waitlisted entry and a cancellation"
}

# Data that uses what the new release added: extra places, a role-holder, a promotion, opened extra places.
create_data() {
  local first cancelled holder second
  first=$(create_event 2 1)
  cancelled=$(register "$first" S-0001)
  in_main_place=$(register "$first" S-0002)
  holder=$(register "$first" S-0003)
  register "$first" ORG-01 >/dev/null
  register "$first" ORG-02 >/dev/null
  api 200 POST "/api/registrations/$holder/role-holder" ORG-01   # S-0003 takes the extra place
  api 200 POST "/api/registrations/$cancelled/cancel" S-0001     # ORG-01 is promoted, ORG-02 still waits
  second=$(create_event 1 1)
  register "$second" S-0001 >/dev/null
  register "$second" S-0002 >/dev/null
  api 200 POST "/api/events/$second/extra-places/open" ORG-01    # S-0002 takes the extra place
  local found
  found=$(sql "SELECT string_agg(status || '/' || coalesce(place, '-') || '/' || role_holder, ' ' ORDER BY request_seq)
               FROM registration WHERE event_id IN ('$first', '$second')")
  [ "$found" = "CANCELLED/MAIN/false REGISTERED/MAIN/false REGISTERED/EXTRA/true REGISTERED/MAIN/false WAITLISTED/-/false REGISTERED/MAIN/false REGISTERED/EXTRA/false" ] \
    || fail "unexpected test data: $found"
  first_event="$first"
}

echo "## Rollback rehearsal (NFR-5)" >> "$SUMMARY"
say "New release: \`$NEW_IMAGE\`, old release: \`$OLD_IMAGE\`"

echo "== 1. Start the new release and create data"
[ "${SKIP_PULL:-0}" = "1" ] || compose pull -q
started=$(date +%s)
compose up -d --no-build
wait_up "$started" 120
db_container="$(compose ps -q db)"
smoke "$NEW_IMAGE"
create_data
snapshot > "$work/before-rollback"

echo "== 2. Roll back to the old release"
switch_to "$OLD_IMAGE"
snapshot > "$work/after-rollback"
same_data "$work/before-rollback" "$work/after-rollback" "rollback"
api 200 GET "/api/events/$first_event/registrations" ORG-01
[ "$(grep -o '"studentId"' "$work/body" | wc -l)" -eq 5 ] || fail "the old release does not list the 5 entries"
smoke "$OLD_IMAGE"
write_with_old_release
snapshot > "$work/before-return"
if cmp -s "$work/after-rollback" "$work/before-return"; then fail "the old release stored nothing"; fi

echo "== 3. Return to the new release"
switch_to "$NEW_IMAGE"
snapshot > "$work/after-return"
same_data "$work/before-return" "$work/after-return" "return"
api 200 GET "/api/events/$first_event/registrations" ORG-01
grep -q "\"id\":\"$old_entry\"" "$work/body" || fail "the entry made by the old release is missing"
say "PASS the waitlisted entry made by the old release is still listed"
smoke "$NEW_IMAGE"

{
  echo
  echo "Stored data before the rollback and after the return (the old release adds one event and three entries and cancels one entry):"
  echo '```'
  cat "$work/before-rollback"
  echo "---"
  cat "$work/after-return"
  echo '```'
  echo "Images:"
  docker image inspect -f '{{index .RepoTags 0}} {{.Id}} {{.RepoDigests}}' "$NEW_IMAGE" "$OLD_IMAGE" | sed 's/^/- /'
} | tee -a "$SUMMARY"
echo "Rollback rehearsal passed"
