#!/usr/bin/env bash
# Loads all ten sets of test data and says which failed. From deploy/, after: set -a; . ./.env; set +a
#   ./load_data.sh          the version this release was tested with (the pinned commit)
#   ./load_data.sh latest   the newest version on the test data's main branch, to see whether it still works
set -u
: "${PUBLIC_BASE_URL:?load deploy/.env first: set -a; . ./.env; set +a}" "${API_TOKEN:?load deploy/.env first: set -a; . ./.env; set +a}"
version=${1:-pinned}
case "$version" in pinned|latest) ;; *) echo "Use: ./load_data.sh [latest]"; exit 2 ;; esac
reply=$(mktemp); trap 'rm -f "$reply"' EXIT
failed=0
sets=10
# The practice's records (seed-ehr) need EHR_DB_PASSWORD in .env. Without it that seat is off, and the set is skipped.
[ -n "${EHR_DB_PASSWORD:-}" ] || { sets=9; echo "SKIP seed-ehr: EHR_DB_PASSWORD is not set, so the medical practice's records are off"; }
for set in "seed?useCase=uc07" "seed?useCase=uc04a" seed-eob seed-patient-data seed-patient-access seed-provider-access seed-story/uc03 seed-interactions/uc05 seed-interactions/uc08 ${EHR_DB_PASSWORD:+"seed-ehr?useCase=uc08"}; do
  case "$set" in *\?*) join='&' ;; *) join='?' ;; esac
  code=$(curl -s -o "$reply" -w '%{http_code}' -X POST -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/ode/admin/$set${join}data=$version")
  if [ "$code" = 200 ]; then
    echo "PASS $set (test data commit $(sed -n 's/.*"ref":"\([^"]\{1,7\}\)[^"]*".*/\1/p' "$reply"))"
  else
    failed=$((failed + 1)); echo "FAIL $set: $code $(head -c 400 "$reply")"
  fi
done
[ "$failed" = 0 ] && echo "All $sets sets loaded." || { echo "$failed of $sets sets failed. A set that fails is left as it was."; exit 1; }
