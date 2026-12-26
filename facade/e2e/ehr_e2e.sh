#!/usr/bin/env bash
# The medical practice's referral, end to end (UC08): records in PostgreSQL -> 360X package -> the real bridge
# (ode-360x-adapter, Python) -> a FHIR file. A browser loads the records and pushes. Then the bridge's file is compared
# with the one it makes from the reference package 360x/uc08-kidney/01-request-coded.
#
# Needs: a PostgreSQL 16 reachable as its administrator through PGHOST, PGPORT, PGUSER, PGPASSWORD and PGDATABASE (it
# gets the user and schema "ehr"), psql, the built jar, BRIDGE_DIR (a checkout of ode-360x-adapter, installed with
# pip install -e "python[server,fhir]"), Node.js with Playwright and Chromium, and HTTPS to the data repository.
# No HAPI. Env: WORK (a scratch folder, default a new temporary one). Exit code 0 = every check passed.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
JAR=$(ls "$HERE"/../target/ohia-facade-*.jar 2>/dev/null | head -n 1)
[ -n "$JAR" ] || { echo "No jar in facade/target: run 'mvn -q package -DskipTests' first."; exit 2; }
: "${PGHOST:?}" "${PGUSER:?}" "${PGDATABASE:?}" "${BRIDGE_DIR:?set BRIDGE_DIR to a checkout of ode-360x-adapter}"
WORK=${WORK:-$(mktemp -d)}; mkdir -p "$WORK/data" "$WORK/shots" "$WORK/ode"
export no_proxy=localhost,127.0.0.1 NO_PROXY=localhost,127.0.0.1
random() { python3 -c 'import secrets; print(secrets.token_hex(24))'; }
export API_TOKEN=${API_TOKEN:-$(random)} FACADE=http://localhost:8091
EHR_DB_PASSWORD=$(random); BRIDGE_TOKEN=$(random); export EHR_DB_PASSWORD
PIDS=""; trap 'for p in $PIDS; do kill "$p" 2>/dev/null || true; done' EXIT

sh "$HERE/../../deploy/ehr_db_init.sh"
cat > "$WORK/clients.json" <<J
{"clients":[{"clientId":"ode-360x-bridge","requestingOrganization":"Organization/bridge","allowedTargetPrefixes":["http://127.0.0.1:8092/360x/inbound"],"jwks":{"keys":[]}}]}
J

(cd "$BRIDGE_DIR/python" && ODE_ADAPTER_FHIR_BACKEND=file ODE_ADAPTER_OUTPUT_DIR="$WORK/ode" ODE_ADAPTER_INBOUND_TOKEN="$BRIDGE_TOKEN" \
  exec python3 -m uvicorn ode_adapter.app:app --port 8092) > "$WORK/bridge.log" 2>&1 &
PIDS="$PIDS $!"
FACADE_EHR_JDBC_URL="jdbc:postgresql://$PGHOST:${PGPORT:-5432}/$PGDATABASE" FACADE_EHR_DB_PASSWORD="$EHR_DB_PASSWORD" \
  FACADE_EHR_BRIDGE_URL=http://127.0.0.1:8092/360x/inbound FACADE_EHR_BRIDGE_TOKEN="$BRIDGE_TOKEN" \
  FACADE_DATA_DIR="$WORK/data" FACADE_PUBLIC_BASE_URL="$FACADE" FACADE_CLIENTS_FILE="$WORK/clients.json" SERVER_PORT=8091 \
  java -jar "$JAR" --facade.send.allow-http=true --facade.send.allow-private-targets=true > "$WORK/facade.log" 2>&1 &
PIDS="$PIDS $!"
up() { for _ in $(seq 1 60); do curl -fs -o /dev/null --max-time 2 "$1" && return 0; sleep 1; done; echo "No answer from $1"; tail -n 30 "$2"; exit 1; }
up http://127.0.0.1:8092/healthz "$WORK/bridge.log"
up "$FACADE/internal/health" "$WORK/facade.log"

node "$HERE/ehr_check.js" "$WORK/shots" || { echo "Last lines of the bridge's log:"; tail -n 20 "$WORK/bridge.log"; exit 1; }
cp "$WORK/ode/REF-2027-008.json" "$WORK/pushed.json"
curl -fsS -o /dev/null -X POST -H "Authorization: Bearer $BRIDGE_TOKEN" -H 'Content-Type: application/zip' \
  --data-binary "@$HERE/../src/test/resources/uc08-kidney/01-request-coded/package.zip" http://127.0.0.1:8092/360x/inbound
python3 "$HERE/ehr_compare.py" "$WORK/pushed.json" "$WORK/ode/REF-2027-008.json"

# Then a value in every column that the story leaves empty: each must be in the bridge's file (US Core).
psql -q -v ON_ERROR_STOP=1 -f "$HERE/ehr_full_record.sql"
curl -fsS -o "$WORK/push2.json" -X POST -H "Authorization: Bearer $API_TOKEN" -H 'Content-Type: application/json' -d '{}' "$FACADE/ode/ehr/referrals/REF-2027-008/push"
python3 -c 'import json,sys; m = json.load(open(sys.argv[1])); sys.exit(0 if m["outcome"] == "delivered" else "FAIL the full record was not delivered: " + str(m)[:2000])' "$WORK/push2.json"
cp "$WORK/ode/REF-2027-008.json" "$WORK/full.json"
python3 "$HERE/ehr_full_record.py" "$WORK/full.json"
