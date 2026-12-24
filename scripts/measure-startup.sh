#!/usr/bin/env bash
# NFR-3 measurement (EVR-37): time from `docker compose up --build` on a fresh clone until
# /actuator/health returns UP. Every run must be at most LIMIT_SECONDS; exit code 0 only then.
#   RUNS=3 LIMIT_SECONDS=120 scripts/measure-startup.sh
#
# COLD=1 removes, before every run, the images of the stack (postgres and the app), the base
# images of the Dockerfile and the whole Docker build cache, so each run starts with no
# cached images as on a clean machine. CI sets it. On your own machine this also deletes
# cache other projects use, so without COLD=1 the runs keep the cache and are reported as
# "warm".
# The stack runs as its own compose project, so it does not touch your local `docker compose
# up` database.
set -uo pipefail

RUNS="${RUNS:-3}"
LIMIT_SECONDS="${LIMIT_SECONDS:-120}"
COLD="${COLD:-0}"
HEALTH_URL="${HEALTH_URL:-http://localhost:8080/actuator/health}"
PROJECT="eventreg-nfr3"
up_log="$(mktemp)"
trap 'rm -f "$up_log"' EXIT
compose() { docker compose -p "$PROJECT" -f docker-compose.yml "$@"; }

if curl -fs --max-time 5 -o /dev/null "$HEALTH_URL"; then
  echo "Something already answers on $HEALTH_URL; stop it first (docker compose down)."
  exit 2
fi

clean() {
  compose down -v --remove-orphans >/dev/null 2>&1
  if [ "$COLD" = "1" ]; then
    compose down --rmi all >/dev/null 2>&1
    for image in $(awk 'toupper($1) == "FROM" { print $2 }' Dockerfile); do
      docker image rm -f "$image" >/dev/null 2>&1
    done
    docker builder prune -af >/dev/null 2>&1
  fi
}

if [ "$COLD" = "1" ]; then mode="cold (no cached images)"; else mode="warm (cache kept)"; fi
echo "NFR-3: $RUNS runs, limit $LIMIT_SECONDS s, $mode"

times=()
failed=0
for run in $(seq 1 "$RUNS"); do
  clean
  start=$(date +%s)
  if ! compose up -d --build --quiet-pull >"$up_log" 2>&1; then
    echo "Run $run: docker compose up failed"
    tail -n 30 "$up_log"
    times+=("failed")
    failed=1
    continue
  fi
  elapsed=""
  while [ $(( $(date +%s) - start )) -le "$LIMIT_SECONDS" ]; do
    if curl -fs --max-time 5 "$HEALTH_URL" 2>/dev/null | grep -q '"status":"UP"'; then
      elapsed=$(( $(date +%s) - start ))
      break
    fi
    sleep 1
  done
  if [ -n "$elapsed" ]; then
    echo "Run $run: health UP after $elapsed s"
    times+=("$elapsed")
  else
    echo "Run $run: health not UP within $LIMIT_SECONDS s"
    compose logs --no-color --tail 50 app
    times+=("over $LIMIT_SECONDS")
    failed=1
  fi
done
compose down -v --remove-orphans >/dev/null 2>&1

docker_version=$(docker version --format '{{.Server.Version}}' 2>/dev/null)
compose_version=$(docker compose version --short 2>/dev/null)
machine="${ImageOS:-$(uname -s)} ${ImageVersion:-}, $(nproc 2>/dev/null || echo '?') CPUs"
echo "Docker $docker_version, Compose $compose_version, $machine"

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "## NFR-3 startup time"
    echo "\`docker compose up --build\` on a fresh clone until health UP; $mode; limit $LIMIT_SECONDS s."
    echo
    echo "| Run | Seconds |"
    echo "|---|---|"
    for i in "${!times[@]}"; do echo "| $((i + 1)) | ${times[$i]} |"; done
    echo
    echo "- Commit: \`${GITHUB_SHA:-}\` (${GITHUB_REF_NAME:-})"
    echo "- Runner: $machine"
    echo "- Docker $docker_version, Compose $compose_version"
    if [ "$failed" = "0" ]; then echo "- Result: PASS"; else echo "- Result: FAIL"; fi
  } >> "$GITHUB_STEP_SUMMARY"
fi

exit "$failed"
