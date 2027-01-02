#!/usr/bin/env bash
# The dentist accepts a referral that came through the bridge, end to end (UC08): two C-CDA documents alone and an HL7 v2 message alone -> the real bridge
# (ode-360x-adapter, Python) -> a FHIR server -> the page -> Accept -> the practice collects the 360X answer.
#
# Needs: HAPI (the FHIR base of a server), the built jar, BRIDGE_DIR (a checkout of ode-360x-adapter, installed with
# pip install -e "python[server,fhir]"), Node.js with Playwright and Chromium.
# Env: WORK (a scratch folder, default a new temporary one). Exit code 0 = every check passed.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
JAR=$(ls "$HERE"/../target/ohia-facade-*.jar 2>/dev/null | head -n 1)
[ -n "$JAR" ] || { echo "No jar in facade/target: run 'mvn -q package -DskipTests' first."; exit 2; }
: "${HAPI:?the FHIR base, for example http://127.0.0.1:8081/fhir}" "${BRIDGE_DIR:?set BRIDGE_DIR to a checkout of ode-360x-adapter}"
WORK=${WORK:-$(mktemp -d)}; mkdir -p "$WORK/data" "$WORK/shots" "$WORK/bridge"
export no_proxy=localhost,127.0.0.1 NO_PROXY=localhost,127.0.0.1
random() { python3 -c 'import secrets; print(secrets.token_hex(24))'; }
API_TOKEN=$(random); BRIDGE_TOKEN=$(random); export API_TOKEN BRIDGE_TOKEN FACADE=http://127.0.0.1:8094 BRIDGE=http://127.0.0.1:8095
PIDS=""; trap 'for p in $PIDS; do kill "$p" 2>/dev/null || true; done' EXIT

(cd "$BRIDGE_DIR/python" && ODE_ADAPTER_FHIR_BACKEND=generic-r4 ODE_ADAPTER_DRY_RUN=false ODE_ADAPTER_ODE_BASE_URL="$HAPI" ODE_ADAPTER_IHE_CODEC=xdm-zip \
  ODE_ADAPTER_IHE_TRANSPORT=mailbox ODE_ADAPTER_STORE_FILE="$WORK/bridge/r.sqlite3" ODE_ADAPTER_AUDIT_FILE="$WORK/bridge/audit.jsonl" \
  ODE_ADAPTER_INBOUND_TOKEN="$BRIDGE_TOKEN" exec python3 -m uvicorn ode_adapter.app:app --port 8095) > "$WORK/bridge.log" 2>&1 &
PIDS="$PIDS $!"
FACADE_HAPI_BASE_URL="$HAPI" FACADE_BRIDGE_URL="$BRIDGE" FACADE_EHR_BRIDGE_TOKEN="$BRIDGE_TOKEN" FACADE_DATA_DIR="$WORK/data" \
  FACADE_PUBLIC_BASE_URL="$FACADE" SERVER_PORT=8094 java -jar "$JAR" > "$WORK/facade.log" 2>&1 &
PIDS="$PIDS $!"
up() { for _ in $(seq 1 60); do curl -fs -o /dev/null --max-time 2 "$1" && return 0; sleep 1; done; echo "No answer from $1"; tail -n 30 "$2"; exit 1; }
up "$BRIDGE/healthz" "$WORK/bridge.log"
for _ in $(seq 1 100); do curl -fs -o /dev/null --max-time 3 "$HAPI/metadata" && break; sleep 3; done      # a new HAPI needs a minute or two
up "$FACADE/internal/health" "$WORK/facade.log"

new() { python3 -c 'import secrets; print("REF-" + secrets.token_hex(4).upper())'; }
ONE=$(new); TWO=$(new); THREE=$(new)
# Both notes give a name, an address and a phone first that are no longer good: neither the list nor the record may show them.
OLD='<addr use="BAD"><streetAddressLine>1 Old Road</streetAddressLine><city>Oldtown</city></addr><telecom use="BAD" value="tel:+1-999-555-0100"/>'
NAME='<name><given>Angela</given><family>Miller</family><validTime><low value="1968"/><high value="2010"/></validTime></name>'
for number in "$TWO" "$ONE"; do
  # The second note has nothing but old ones, and an email.
  ALL=$([ "$number" = "$TWO" ] && echo 's|<addr use="HP">|<addr use="BAD">|; s|<telecom use="HP" value="tel:[^"]*"/>|<telecom use="HP" value="mailto:angela@example.org"/>|' || echo '')
  sed -e "s/REF-2027-008/$number/g" -e "0,/<addr/s|<addr|$OLD<addr|" -e "0,/<name use/s|<name use|$NAME<name use|" -e "$ALL" "$HERE/../src/test/resources/uc08-kidney/01-request-coded/document.xml" |
    curl -fsS -o /dev/null -X POST -H "Authorization: Bearer $BRIDGE_TOKEN" -H 'Content-Type: application/xml' --data-binary @- "$BRIDGE/360x/inbound"
done
sed "s/REF-2027-008/$THREE/g" "$HERE/../src/test/resources/uc08-kidney/01-request-coded/message.hl7" |
  curl -fsS -o /dev/null -X POST -H "Authorization: Bearer $BRIDGE_TOKEN" -H 'Content-Type: application/hl7-v2' --data-binary @- "$BRIDGE/360x/inbound"
node "$HERE/dentist_check.js" "$ONE" "$WORK/shots" "$THREE" "$TWO" || { echo "Last lines of the logs:"; tail -n 20 "$WORK/bridge.log" "$WORK/facade.log"; exit 1; }
python3 "$HERE/../../deploy/bridge_check.py" collected "$ONE" "$BRIDGE"
if python3 "$HERE/../../deploy/bridge_check.py" collected "$TWO" "$BRIDGE" > /dev/null 2>&1; then echo 'FAIL an answer waits for a referral that nobody accepted'; exit 1; fi
echo "PASS nothing waits for the referral that nobody accepted"
