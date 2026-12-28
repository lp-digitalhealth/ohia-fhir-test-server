#!/usr/bin/env bash
# For this pull request only: the update guide's own blocks, on a server that starts as the live one is now (pull request 138).
set -eu
GUIDE="$PWD/docs/setup-and-operations/UPDATE_LIVE_SERVER.md"
git clone -q --bare . "$RUNNER_TEMP/server.git"; git -C "$RUNNER_TEMP/server.git" branch -f main "$(git rev-parse HEAD)"
git config --global url."$RUNNER_TEMP/server.git".insteadOf https://github.com/lp-digitalhealth/ohia-fhir-test-server.git
git clone -q https://github.com/lp-digitalhealth/ohia-fhir-test-server.git ~/ohia-fhir-test-server
cd ~/ohia-fhir-test-server; git checkout -q -B main 26f225d; git branch -q --set-upstream-to origin/main; cd deploy
printf '%s\n' "POSTGRES_PASSWORD=$(openssl rand -hex 16)" "API_TOKEN=$(openssl rand -hex 32)" SITE_ADDRESS=:80 HTTP_PORT=8080 HTTPS_PORT=8443 > .env
printf 'PUBLIC_BASE_URL=http://localhost:8080' >> .env       # no line end, on purpose
echo '{"clients":[{"clientId":"a-partner","requestingOrganization":"Organization/x","allowedTargetPrefixes":["https://partner.example.org/fhir"],"jwks":{"keys":[]}}]}' > ../facade/config/clients.json
docker compose up -d --build > "$RUNNER_TEMP/old-build.log" 2>&1
ready() { ( set -a; . ./.env; for p in "fhir/Patient?_count=1" ode/health; do timeout 400 bash -c 'until curl -fs -o /dev/null -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/$0"; do sleep 3; done' "$p"; done ); }
ready
( set -a; . ./.env; ./load_data.sh; git clone -q https://github.com/lp-digitalhealth/ohia-facade-tester.git "$RUNNER_TEMP/t"; cd "$RUNNER_TEMP/t"; python3 -m tester load
  export BASE_URL=$PUBLIC_BASE_URL ALLOW_HTTP=1; python3 -m tester run --case hie-referral | tail -1; python3 -m tester run --case baseline | tail -1 )
python3 - "$GUIDE" "$RUNNER_TEMP" <<'PY'
import re, sys
guide, out = open(sys.argv[1]).read().split("## Optional")[0], sys.argv[2]
blocks = re.findall(r"^```bash\n(.*?)^```$", guide, re.S | re.M)
back = next(i for i, b in enumerate(blocks) if 'git checkout "$(cat' in b)
# A push needs https, and this server has none; the build's browser check does it with the same bridge.
keep = [b for b in blocks[:back] if "/push" not in b]
print(len(blocks), "blocks,", len(keep), "in the way forward,", len(blocks) - back, "back")
assert len(blocks) - back == 2 and len(blocks[:back]) - len(keep) == 1
for name, part in (("forward", keep), ("back", blocks[back:back + 1]), ("restore", blocks[back + 1:])):
    open(f"{out}/{name}.sh", "w").write("set -e; export ALLOW_HTTP=1\n" + "".join(f"echo '##### {name} {n}'\n{b}" for n, b in enumerate(part, 1)))
PY
set -o pipefail
same() { ( set -a; . ~/ohia-fhir-test-server/deploy/.env; curl -fsS -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/ode/receipts?limit=100" | python3 -c '
import json, os, sys
new = {r["id"]: r for r in json.load(sys.stdin)}; old = json.load(open(os.path.expanduser("~/ohia-backup/receipts.json")))
print("receipts in the backup:", len(old), "now:", len(new)); sys.exit(0 if old and all(new.get(r["id"]) == r for r in old) else "FAIL receipts")' ); }
bash "$RUNNER_TEMP/forward.sh" 2>&1 | tee "$RUNNER_TEMP/forward.log"
! grep -E "^FAIL|exit code [1-9]" "$RUNNER_TEMP/forward.log"
cd ~/ohia-fhir-test-server/deploy; same
python3 -c 'import json; c = [x["clientId"] for x in json.load(open("../facade/config/clients.json"))["clients"]]; assert c == ["a-partner", "ode-360x-bridge"], c'
docker compose exec -T bridge python -c 'import ode_adapter; print("bridge", ode_adapter.__version__)'
docker volume ls -q | grep ohia-copy && { echo "FAIL the copy left something"; exit 1; }
echo "##### BACK"; bash "$RUNNER_TEMP/back.sh" 2>&1 | tail -15; ready; same; git log -1 --oneline; ( set -a; . ./.env; ./load_data.sh )
echo "##### RESTORE"; bash "$RUNNER_TEMP/restore.sh" 2>&1 | tail -15; ready; same
echo "REHEARSAL PASSED"
