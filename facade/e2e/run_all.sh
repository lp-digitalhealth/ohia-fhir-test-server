#!/usr/bin/env bash
# Runs every end-to-end check in this folder, in the order and state each one needs, and reports
# which passed. This is what the automated build runs; it also works on a developer machine.
#
# Needs: a HAPI FHIR R4 server (HAPI, default http://localhost:8090/fhir), the built jar
# (mvn -q package -DskipTests in facade/), python3 with PyJWT and cryptography, Node.js with
# Playwright and Chromium, and outbound HTTPS to the data repository.
# Env: HAPI, WORK (a scratch folder, default a new temporary one), API_TOKEN (default a random one),
# HAPI_RESET_CMD (optional: a command that replaces HAPI with an empty one; run before each group of
# checks so that one group's stored data cannot change another's result), HAPI_LOG_CMD (optional: a
# command that prints HAPI's log; saved as hapi.log beside each group's facade.log).
# Exit code 0 = every check passed. Logs and screenshots are left under $WORK.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
JAR=$(ls "$HERE"/../target/ohia-facade-*.jar 2>/dev/null | head -n 1)
[ -n "$JAR" ] || { echo "No jar in facade/target: run 'mvn -q package -DskipTests' first."; exit 2; }
WORK=${WORK:-$(mktemp -d)}
mkdir -p "$WORK"
export HAPI=${HAPI:-http://localhost:8090/fhir}
export API_TOKEN=${API_TOKEN:-$(python3 -c 'import secrets; print(secrets.token_hex(32))')}
export FACADE=http://localhost:8091
export no_proxy=localhost,127.0.0.1 NO_PROXY=localhost,127.0.0.1
passed=(); failed=()
FPID=""; SPID=""

# One tester key and two registries: tester-e2e for the exchange checks (e2e-clients.json), and
# tester-ui for the page checks (ui-clients.json), which expect to find exactly one tester.
python3 "$HERE/gen_registry.py" "$WORK" >/dev/null || exit 2
python3 - "$WORK" <<'PY' || exit 2
import json, sys
work = sys.argv[1]
reg = json.load(open(work + "/e2e-clients.json"))
ui = dict(reg["clients"][0], clientId="tester-ui",
          allowedTargetPrefixes=["http://127.0.0.1:9300/fhir"],
          organizationsByUseCase={"uc04a": "Organization/org-barton-springs-dental"})
json.dump({"clients": [ui]}, open(work + "/ui-clients.json", "w"), indent=1)
PY
REGISTRY="$WORK/ui-clients.json"

wait_hapi() {   # HAPI can take a couple of minutes to start
  for _ in $(seq 1 120); do curl -s -o /dev/null --max-time 3 "$HAPI/metadata" && return 0; sleep 3; done
  echo "HAPI is not answering at $HAPI"; return 1
}
start() {   # start <run name>: the facade on a new, empty data folder (and an empty HAPI, if it can be reset)
  RUN="$WORK/$1"; mkdir -p "$RUN/data" "$RUN/shots"
  if [ -n "${HAPI_RESET_CMD:-}" ]; then
    bash -c "$HAPI_RESET_CMD" > "$RUN/hapi-reset.log" 2>&1 || { echo "HAPI_RESET_CMD failed:"; cat "$RUN/hapi-reset.log"; return 1; }
    wait_hapi || return 1
  fi
  export FACADE_DATA_DIR="$RUN/data" SHOTS="$RUN/shots"
  FACADE_HAPI_BASE_URL="$HAPI" FACADE_PUBLIC_BASE_URL="$FACADE" FACADE_CLIENTS_FILE="$REGISTRY" \
    SERVER_PORT=8091 java -jar "$JAR" --facade.send.allow-http=true --facade.send.allow-private-targets=true \
    > "$RUN/facade.log" 2>&1 &
  FPID=$!
  for _ in $(seq 1 90); do
    curl -s -o /dev/null --max-time 2 "$FACADE/internal/health" && return 0
    kill -0 "$FPID" 2>/dev/null || break
    sleep 1
  done
  echo "The facade did not start for run '$1'. Last lines of its log:"; tail -n 30 "$RUN/facade.log"
  return 1
}
stop() {
  [ -n "$FPID" ] && kill "$FPID" 2>/dev/null && wait "$FPID" 2>/dev/null; FPID=""
  # keep what HAPI said during this group, before the next group replaces it
  if [ -n "${HAPI_LOG_CMD:-}" ] && [ -n "${RUN:-}" ]; then bash -c "$HAPI_LOG_CMD" > "$RUN/hapi.log" 2>&1 || true; fi
}
stub_on()  { python3 "$HERE/accept_stub.py" 9300 & SPID=$!; sleep 1; }
stub_off() { [ -n "$SPID" ] && kill "$SPID" 2>/dev/null && wait "$SPID" 2>/dev/null; SPID=""; }
trap 'stop; stub_off' EXIT

check() {   # check <name> <command...>
  name=$1; shift
  echo; echo "=== $name"
  if "$@"; then passed+=("$name"); echo "--- passed: $name"
  else failed+=("$name"); echo "--- FAILED: $name"; fi
}
fresh() {   # fresh <name> <command...>: one check on its own empty facade
  name=$1; shift
  if start "$name"; then check "$name" "$@"; else failed+=("$name (facade did not start)"); fi
  stop
}

wait_hapi || exit 2

# 1. Sending and receiving, with stand-in testers written independently of the facade.
REGISTRY="$WORK/e2e-clients.json"
if start exchange; then
  check "UC07 send (run_e2e.py)"                        python3 "$HERE/run_e2e.py" "$WORK"
  E2E_PAYLOAD=${E2E_PAYLOAD:-authored} \
  check "UC04a receive (run_uc04a_e2e.py)"              python3 "$HERE/run_uc04a_e2e.py"
  check "Viewer and hostile receipt (viewer_check.js)"  node "$HERE/viewer_check.js"
  check "UC07 receive (run_uc07_receive_e2e.py)"        python3 "$HERE/run_uc07_receive_e2e.py"
  check "Role views (roles_check.js)"                   node "$HERE/roles_check.js"
else failed+=("exchange checks (facade did not start)"); fi
stop

# 2. Send and Sent tabs: needs received referrals but no loaded packages; brings its own partner on port 9300.
REGISTRY="$WORK/ui-clients.json"
if start tabs; then
  check "UC07 receive, for the tabs check"              python3 "$HERE/run_uc07_receive_e2e.py"
  check "UC04a two manifests (run_uc04a_two_manifests_e2e.py)" python3 "$HERE/run_uc04a_two_manifests_e2e.py"
  check "Send, Sent and Received tabs (ui_check.js)"    node "$HERE/ui_check.js"
else failed+=("tabs checks (facade did not start)"); fi
stop

# 3. Page checks that each start from an empty server.
stub_on
fresh "first_run"  node "$HERE/first_run_check.js"   "$WORK/first_run/shots"
fresh "referring"  node "$HERE/referring_check.js"   "$WORK/referring/shots"
fresh "suite"      node "$HERE/suite_check.js"       "$WORK/suite/shots"
fresh "story"      node "$HERE/story_check.js"       "$WORK/story/shots"
fresh "hie"        node "$HERE/hie_check.js"         "$WORK/hie/shots"
fresh "uc04a"      node "$HERE/uc04a_check.js"       "$WORK/uc04a/shots"
fresh "uc03_pa"    node "$HERE/uc03_pa_check.js"     "$WORK/uc03_pa/shots"
fresh "attachments" node "$HERE/attachments_check.js" "$WORK/attachments/shots"
stub_off

echo; echo "================ Summary ================"
for n in "${passed[@]:-}"; do [ -n "$n" ] && echo "passed  $n"; done
for n in "${failed[@]:-}"; do [ -n "$n" ] && echo "FAILED  $n"; done
echo "Logs and screenshots: $WORK"
[ "${#failed[@]}" = 0 ]
