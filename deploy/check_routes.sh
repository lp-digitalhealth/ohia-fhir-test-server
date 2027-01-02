#!/usr/bin/env bash
# Checks that the running server answers each public route with the status code the install guide
# promises (deploy/README.md, section 6): open routes are open, protected routes refuse a missing or
# wrong token, and each part of the server is reachable through the front door.
#
# Usage, from deploy/ with the settings loaded (set -a; . ./.env; set +a):
#   BASE=$PUBLIC_BASE_URL TOKEN=$API_TOKEN ./check_routes.sh
# Exit code 0 = every route answered as expected.
set -u
: "${BASE:?set BASE to the server root, without /fhir}"
: "${TOKEN:?set TOKEN to the shared access token}"
BASE=${BASE%/}
fail=0
auth="Authorization: Bearer $TOKEN"

expect() {   # expect <code> <description> <curl arguments...>
  want=$1; what=$2; shift 2
  got=$(curl -s -o /dev/null -w '%{http_code}' --max-time 30 "$@")
  if [ "$got" = "$want" ]; then echo "PASS $want $what"; else echo "FAIL $what: expected $want, got $got"; fail=1; fi
}

expect 200 "capability statement is open"            "$BASE/fhir/metadata"
expect 401 "read without a token"                    "$BASE/fhir/Patient"
expect 200 "read with the token"                     -H "$auth" "$BASE/fhir/Patient?_count=1"
expect 401 "write without a token"                   -X POST -H 'Content-Type: application/fhir+json' -d '{}' "$BASE/fhir/Patient"
expect 401 "HAPI home page without a token"          "$BASE/"
expect 401 "wrong token"                             -H "Authorization: Bearer not-the-token" "$BASE/fhir/Patient"
expect 401 "token with extra characters"             -H "${auth}x" "$BASE/fhir/Patient"
expect 401 "lowercase bearer"                        -H "Authorization: bearer $TOKEN" "$BASE/fhir/Patient"
expect 401 "path trick past the open route"          --path-as-is "$BASE/fhir/metadata/../Patient"
expect 200 "CORS preflight without a token"          -X OPTIONS -H 'Origin: https://example.org' -H 'Access-Control-Request-Method: GET' "$BASE/fhir/Patient"
expect 200 "facade health with the token"            -H "$auth" "$BASE/ode/health"
expect 401 "facade identity without a token"         "$BASE/ode/identity"
expect 200 "facade identity with the token"          -H "$auth" "$BASE/ode/identity"
expect 200 "ARex public key is open"                 "$BASE/arex/jwks.json"
expect 200 "ARex discovery is open"                  "$BASE/arex/.well-known/smart-configuration"
expect 200 "the page is open"                        "$BASE/viewer/"
expect 302 "the page without its final slash"        "$BASE/viewer"
expect 200 "CDS Hooks discovery is open"             "$BASE/cds-services"
expect 200 "payer capability statement is open"      "$BASE/payer/fhir/metadata"
expect 401 "payer base without a token"              "$BASE/payer/fhir/Questionnaire"
expect 200 "patient-access capability is open"       "$BASE/patient-access/fhir/metadata"
expect 401 "patient-access without a token"          "$BASE/patient-access/fhir/Patient"
expect 200 "patient-data capability is open"         "$BASE/patient-data/fhir/metadata"
expect 401 "patient-data without a token"            "$BASE/patient-data/fhir/Patient"
expect 200 "provider-access capability is open"      "$BASE/provider-access/fhir/metadata"
expect 401 "provider-access without a token"         "$BASE/provider-access/fhir/Patient"
expect 401 "HIE seat without a token"                -X POST -H 'Content-Type: application/fhir+json' -d '{}' "$BASE/hie/connie/fhir"
expect 401 "360X bridge without its token"          -X POST -H 'Content-Type: application/zip' -d x "$BASE/360x/inbound"
expect 401 "the dentist's answers without the bridge's token" "$BASE/360x/outbox/REF-NONE"
expect 401 "the shared token does not open the answers" -H "$auth" "$BASE/360x/outbox/REF-NONE"
expect 401 "the shared token does not open the bridge" -X POST -H "$auth" -H 'Content-Type: application/zip' -d x "$BASE/360x/inbound"
expect 401 "the bridge's other addresses are closed" "$BASE/episodes"

# The capability statement must be the facade's own, not HAPI's fallback.
if curl -s --max-time 30 "$BASE/fhir/metadata" | grep -q 'IMPLEMENTED TODAY'; then
  echo "PASS capability statement is the facade's"
else
  echo "FAIL capability statement is not the facade's (HAPI's fallback was served)"; fail=1
fi

[ "$fail" = 0 ] && echo "All route checks passed." || echo "Some route checks failed."
exit "$fail"
