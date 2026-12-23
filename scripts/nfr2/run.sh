#!/usr/bin/env bash
# NFR-2 load measurement (EVR-45). Workload agreed on EVR-45, 18 Dec 2026.
#   scripts/nfr2/run.sh <commit> [run names]     e.g. run.sh fef9558   or   run.sh fef9558 b1
#
#   a1 a2 a3   10 clients, 1,000 registration requests spread over 10 events (official)
#   b1 b2 b3   50 clients, 500 registration requests for one event (official)
#   control    50 clients, 500 registration requests spread over 10 events (login or lock?)
#   b100       100 clients, 500 registration requests for one event (for information)
#   c          50 concurrent cancellations on one full event with a waiting list (for information)
#
# Every run starts a new database and a new application, registers 2,000 entries on 20 events through the
# API (not counted), sends 100 warm-up requests (not counted) and then the load. Runs go one after another,
# because they would slow each other down. Close other programs and use mains power.
# Needs Docker and git; no port is published. The images are built from the commit, not from the working
# tree. addon/ adds synthetic students for the measurement only (see ExtraStudents.java); it is never part
# of the application image.
set -euo pipefail
cd "$(dirname "$0")"
export MSYS_NO_PATHCONV=1
COMMIT="$(git rev-parse --short "${1:?usage: run.sh <commit> [run names]}^{commit}")"; shift
RUNS="${*:-a1 a2 a3 b1 b2 b3 control b100 c}"
export NFR2_IMAGE="eventreg-nfr2:$COMMIT"
rm -rf out/source; mkdir -p out/source
(cd "$(git rev-parse --show-toplevel)" && git archive "$COMMIT") | tar -x -C out/source
docker build -q -t "eventreg-nfr2-app:$COMMIT" out/source >/dev/null
docker build -q --build-arg APP="eventreg-nfr2-app:$COMMIT" -t "$NFR2_IMAGE" addon >/dev/null
OUT="out/$COMMIT-$(date +%Y%m%d-%H%M%S)"; mkdir -p "$OUT"
dc() { docker compose -f compose.yml "$@"; }
trap 'dc --profile load down -v >/dev/null 2>&1' EXIT
load() { dc run --rm -T "$@" k6 run -q /load.js 2>>"$OUT/k6.log" | sed -n 's/^RESULT //p'; }
{ echo "commit $COMMIT, image $(docker image inspect -f '{{.Id}}' "$NFR2_IMAGE")"; date -u +"%F %T UTC"
  docker version -f 'Docker {{.Server.Version}}'; docker info -f 'Docker VM: {{.NCPU}} CPUs, {{.MemTotal}} bytes'
  docker run --rm grafana/k6:2.4.0 version; } | tee "$OUT/environment.txt"
for run in $RUNS; do
  case "$run" in
    a*) set -- -e MODE=register -e CLIENTS=10 -e REQUESTS=1000 -e EVENTS=10 ;;
    b100) set -- -e MODE=register -e CLIENTS=100 -e REQUESTS=500 -e EVENTS=1 ;;
    b*) set -- -e MODE=register -e CLIENTS=50 -e REQUESTS=500 -e EVENTS=1 ;;
    control) set -- -e MODE=register -e CLIENTS=50 -e REQUESTS=500 -e EVENTS=10 ;;
    c) set -- -e MODE=cancel -e CLIENTS=50 -e REQUESTS=50 ;;
    *) echo "unknown run $run"; exit 1 ;;
  esac
  dc down -v >/dev/null 2>&1; dc up -d >/dev/null 2>&1
  for _ in $(seq 1 90); do dc logs app 2>/dev/null | grep -q "Started CampusEventRegistrationApplication" && break; sleep 1; done
  dc exec -T db psql -q -v ON_ERROR_STOP=1 -U eventreg -d eventreg < seed.sql >/dev/null
  pre=$(load -e MODE=preload -e CLIENTS=20 -e REQUESTS=2000)
  case "$pre" in *'"ok":2000,'*) ;; *) echo "preload failed: $pre"; exit 1 ;; esac
  dc exec -T db psql -q -U eventreg -d eventreg -c ANALYZE >/dev/null
  warm=$(load -e MODE=warmup -e CLIENTS=10 -e REQUESTS=100 -e FIRST_STUDENT=11500)
  case "$warm" in *'"ok":100,'*) ;; *) echo "warm-up failed: $warm"; exit 1 ;; esac
  result=$(load "$@")
  stored=$(dc exec -T db psql -tA -U eventreg -d eventreg -c "SELECT coalesce(string_agg(s, ' '), '') FROM (SELECT status || '=' || count(*) AS s FROM registration WHERE event_id::text LIKE '00000000-0000-0000-000$([ "$run" = c ] && echo 4 || echo 2)-%' GROUP BY status ORDER BY status) x")
  echo "{\"run\":\"$run\",\"stored\":\"$stored\",\"load\":$result}" | tee -a "$OUT/results.jsonl"
  dc logs app 2>/dev/null | grep -c " ERROR " | sed 's/^/  application ERROR lines: /' | tee -a "$OUT/environment.txt" || true
done
echo "raw results: $OUT"
