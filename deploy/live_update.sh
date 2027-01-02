#!/usr/bin/env bash
# Updates a server that teams use: backup, a try on a copy, the update, and the way back. The guide is
# docs/setup-and-operations/UPDATE_LIVE_SERVER.md. It stops at the first problem and says what it left as it was.
#   bash live_update.sh backup | copy | copy-remove | update | back | restore
set -euo pipefail
# Settings that this terminal exported earlier would win over .env, also over the copy's. Start without them.
if [ -z "${LIVE_UPDATE_CLEAN:-}" ]; then
  keep=(LIVE_UPDATE_CLEAN=1)
  for v in HOME PATH USER TERM LANG DOCKER_HOST DOCKER_CONTEXT DOCKER_CONFIG XDG_RUNTIME_DIR HTTP_PROXY HTTPS_PROXY NO_PROXY http_proxy https_proxy no_proxy; do
    [ -z "${!v:-}" ] || keep+=("$v=${!v}")
  done
  exec env -i "${keep[@]}" bash "$0" "$@"
fi
LIVE=~/ohia-fhir-test-server COPY=~/ohia-copy BACKUP=~/ohia-backup
CASES="baseline patient-access payer-notice hie-referral closing-loop"
stop() { echo "STOP: $*" >&2; exit 1; }
# However it ends, also by an error or a closed terminal: say so, and start what the backup stopped.
paused="" down="" command=${1:-}
ended() {
  local code=$?
  [ -z "$paused" ] || (cd "$LIVE/deploy" && docker compose start facade)
  [ -z "$down" ] || echo "STOP: THE LIVE SERVER IS DOWN. Run this again: bash live_update.sh restore" >&2
  [ "$code" = 0 ] || echo "STOP: '$command' did not finish. Keep the lines above." >&2
}
trap ended EXIT
say() { echo; echo "== $*"; }
with_env() { ( set -a; . "$1/deploy/.env"; set +a; cd "$1/deploy"; shift; "$@" ); }
get() { curl -fsS --max-time 60 -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/$1"; }
db_image() { docker inspect -f '{{.Config.Image}}' "$(docker compose ps -aq hapi-db)"; }
in_volumes_of() { local s=$1; shift; docker run --rm -i --volumes-from "$(docker compose ps -aq "$s")" "$(db_image)" "$@"; }

answers() {     # both parts of the server, through the front door, within ten minutes
  local path code i; echo "Waiting until the server answers. Some minutes are normal."
  for path in "fhir/Patient?_count=1" ode/health; do
    for i in $(seq 1 121); do
      code=$(curl -s -o /dev/null --max-time 20 -w '%{http_code}' -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/$path" || true)
      [ "$code" != 200 ] || break
      [ "$i" -le 120 ] || stop "$PUBLIC_BASE_URL/$path answers $code after ten minutes. See: docker compose ps; docker compose logs --tail 50"
      sleep 5
    done
  done
  echo "PASS the server answers"
}

old_receipts() {     # each receipt of the backup is still there, and the same
  python3 - "$BACKUP/receipts.json" <<'PY'
import json, os, sys, urllib.request
bad, old = 0, json.load(open(sys.argv[1]))
for r in old:
    ask = urllib.request.Request(f"{os.environ['PUBLIC_BASE_URL']}/ode/receipts/{r['id']}", headers={"Authorization": "Bearer " + os.environ["API_TOKEN"]})
    try:
        same = json.load(urllib.request.urlopen(ask, timeout=60)) == r
    except OSError as e:
        same = False
        print("   ", r["id"], e)
    bad += not same
print(f"{'FAIL' if bad else 'PASS'} old receipts: {len(old) - bad} of {len(old)} are there and the same")
sys.exit(1 if bad else 0)
PY
}

tester() {     # $1: the folder for the tester
  if [ -d "$1" ]; then git -C "$1" checkout -q main; git -C "$1" pull -q --ff-only; else git clone -q https://github.com/lp-digitalhealth/ohia-facade-tester.git "$1"; fi
  cd "$1"; python3 -m tester load
  mkdir -p ~/tester-results
  local c failed=""
  for c in $CASES; do
    BASE_URL=$PUBLIC_BASE_URL python3 -m tester run --case "$c" --out ~/tester-results/"$c".json || failed="$failed $c"
  done
  [ -z "$failed" ] || stop "tester cases failed:$failed"
  echo "PASS all tester cases"
}

backup_is_whole() {
  [ -d "$BACKUP" ] || stop "there is no backup in $BACKUP. First: backup"
  local f image; image=$(cd "$LIVE/deploy"; db_image)
  docker run --rm -i "$image" pg_restore -f /dev/null < "$BACKUP/database.dump" || stop "the database in the backup is damaged"
  for f in "$BACKUP"/*.tar.gz; do tar -tzf "$f" >/dev/null || stop "$f is damaged"; done
  tar -tzf "$BACKUP/facade-data.tar.gz" | grep -v '/$' | grep . >/dev/null || stop "the server's own files are not in the backup"
  python3 -m json.tool "$BACKUP/receipts.json" >/dev/null; [ -s "$BACKUP/env" ] && [ -s "$BACKUP/version.txt" ] || stop "the backup misses a file"
  echo "PASS the backup is whole"
}

backup() {
  [ ! -e "$BACKUP" ] || stop "$BACKUP exists. If you no longer need it, rename or delete it first"
  cd "$LIVE"; [ -z "$(git status --porcelain)" ] || { git status --short; stop "these files were changed on the server. Keep them somewhere safe first"; }
  local part=$BACKUP.part s d; rm -rf "$part"; mkdir -m 700 "$part"; umask 077
  git rev-parse HEAD > "$part/version.txt"; cp deploy/.env "$part/env"
  [ ! -f facade/config/clients.json ] || cp facade/config/clients.json "$part/clients.json"
  cd deploy
  with_env "$LIVE" get "ode/receipts?limit=100" > "$part/receipts.json" || stop "the server does not answer from here at the PUBLIC_BASE_URL and API_TOKEN in deploy/.env. Nothing was changed"
  local stores="facade:data"; ! docker compose config --services | grep -x bridge >/dev/null || stores="$stores bridge:data bridge:out"
  say "The server's own part stops for some seconds"
  paused=yes; docker compose stop facade
  docker compose exec -T hapi-db pg_dump -U hapi -Fc hapi </dev/null > "$part/database.dump"
  for s in $stores; do d=${s#*:}; in_volumes_of "${s%:*}" tar -C "/$d" -cz . </dev/null > "$part/${s%:*}-$d.tar.gz"; done
  docker compose start facade; paused=""
  with_env "$LIVE" answers
  with_env "$LIVE" get "ode/receipts?limit=100" > "$part/receipts.json"     # again: a start closes a receipt that was still open
  mv "$part" "$BACKUP"; backup_is_whole; ls -lh "$BACKUP"
  say "THE BACKUP IS MADE"; echo "It holds the server's tokens and private key. Never share it."
}

stores_back() {     # the files of the backup into the volumes of the stack in this folder
  local f s d
  for f in "$BACKUP"/*-*.tar.gz; do
    s=$(basename "$f" .tar.gz); d=${s#*-}; s=${s%-*}
    docker compose config --services | grep -x "$s" >/dev/null || continue
    in_volumes_of "$s" sh -c "find /$d -mindepth 1 -delete && tar -C /$d -xz" < "$f"
  done
}

copy() {
  backup_is_whole
  [ ! -e "$COPY" ] || stop "$COPY exists. First: copy-remove"
  local free disk; free=$(awk '/MemAvailable/ {print int($2/1048576)}' /proc/meminfo); disk=$(df -Pk ~ | awk 'NR==2 {print int($4/1048576)}')
  echo "Free: $free GB of memory, $disk GB of disk"
  [ "$free" -ge 3 ] && [ "$disk" -ge 8 ] || stop "a copy needs about 3 GB of free memory and 8 GB of free disk. It could slow the live server down. Nothing was changed"
  rm -f "$BACKUP/tested.txt"
  umask 077; git clone -q https://github.com/lp-digitalhealth/ohia-fhir-test-server.git "$COPY"; cd "$COPY/deploy"; umask 022
  chmod -R go+rX "$COPY"
  install -m 600 /dev/null .env
  # Its own name, address and secrets. No partner is known to it, it sends no notices, and its images have their own names.
  { grep -vE '^(COMPOSE_[A-Z_]*|SITE_ADDRESS|HTTP_PORT|HTTPS_PORT|PUBLIC_BASE_URL|EHR_DB_PASSWORD|BRIDGE_TOKEN|BRIDGE_CONTEXT)=' "$BACKUP/env"; echo
    printf '%s\n' COMPOSE_PROJECT_NAME=ohia-copy SITE_ADDRESS=:80 HTTP_PORT=127.0.0.1:8081 HTTPS_PORT=127.0.0.1:8444 PUBLIC_BASE_URL=http://localhost:8081 \
      "EHR_DB_PASSWORD=$(openssl rand -hex 32)" "BRIDGE_TOKEN=$(openssl rand -hex 32)"; } > .env
  echo '{"clients":[]}' > ../facade/config/clients.json
  cat > docker-compose.override.yml <<'Y'
services:
  hapi: { environment: { HAPI_FHIR_SUBSCRIPTION_RESTHOOK_ENABLED: "false" } }
  facade: { image: "ohia-facade:copy" }
  bridge: { image: "ode-360x-bridge:copy" }
Y
  say "Build the new version (several minutes)"; docker compose build facade bridge
  say "Put the backup in, and start"
  docker compose up -d --wait hapi-db
  docker compose exec -T hapi-db psql -q -U hapi -d hapi -c 'CREATE ROLE ehr' </dev/null
  docker compose exec -T hapi-db pg_restore -U hapi -d hapi --exit-on-error < "$BACKUP/database.dump"
  docker compose create facade bridge; stores_back
  docker compose up -d
  with_env "$COPY" answers; with_env "$COPY" old_receipts
  say "Routes and data"; with_env "$COPY" bash -c 'BASE=$PUBLIC_BASE_URL TOKEN=$API_TOKEN ./check_routes.sh && ./load_data.sh'
  say "The bridge"; with_env "$COPY" python3 bridge_check.py send; with_env "$COPY" python3 bridge_check.py answer
  say "Tester"; ALLOW_HTTP=1 with_env "$COPY" tester "$COPY/tester"
  git -C "$COPY" rev-parse HEAD > "$BACKUP/tested.txt"
  say "THE COPY PASSED. Next: copy-remove, then update"
}

copy_remove() {
  [ -e "$COPY" ] || stop "there is no copy in $COPY"
  if [ ! -s "$COPY/deploy/.env" ]; then rm -rf "$COPY"; echo "The copy had not started yet. It is gone."; return; fi
  grep -x COMPOSE_PROJECT_NAME=ohia-copy "$COPY/deploy/.env" >/dev/null || stop "$COPY is not a copy that this script made"
  cd "$COPY/deploy"; docker compose -p ohia-copy down -v
  docker image rm ohia-facade:copy ode-360x-bridge:copy || true
  cd ~; rm -rf "$COPY"; echo "The copy is gone."
}

settings() {     # the secrets and the registration that the medical practice (UC08) and the bridge need. Shows no secret.
  cd "$LIVE/deploy"; sed -i -e '$a\' .env
  local v
  for v in EHR_DB_PASSWORD BRIDGE_TOKEN; do
    [ -n "$(with_env "$LIVE" printenv "$v" || true)" ] || { sed -i "/^$v=/d" .env; echo "$v=$(openssl rand -hex 32)" >> .env; echo "$v is new"; }
  done
  with_env "$LIVE" python3 - <<'PY'
import json, os
file, base = "../facade/config/clients.json", os.environ["PUBLIC_BASE_URL"].rstrip("/")
known = json.load(open(file)) if os.path.exists(file) else {"clients": []}
if not base.startswith("https://"):       # one address that is not https makes the server refuse the whole list
    print("The bridge is NOT registered: this server's address is not https.")
elif not any(c["clientId"] == "ode-360x-bridge" for c in known["clients"]):
    known["clients"].append({"clientId": "ode-360x-bridge", "requestingOrganization": "Organization/ode-360x-bridge",
                             "allowedTargetPrefixes": [base + "/360x/inbound"], "jwks": {"keys": []}})
    text = json.dumps(known, indent=2)
    with open(file, "w") as f:
        f.write(text)
print("Registered:", ", ".join(c["clientId"] for c in known["clients"]))
PY
}

update() {
  backup_is_whole
  [ -s "$BACKUP/tested.txt" ] || stop "the new version was not tried on a copy. First: copy"
  cd "$LIVE"; [ -z "$(git status --porcelain)" ] || { git status --short; stop "these files were changed on the server"; }
  git fetch -q origin main; git checkout -q main; git merge -q --ff-only "$(cat "$BACKUP/tested.txt")"; git log -1 --oneline     # exactly what the copy tried
  settings
  say "Build the new version (several minutes). The running server is untouched until it is done"
  docker compose build facade bridge
  docker compose up -d; docker compose up -d --force-recreate caddy
  with_env "$LIVE" answers; with_env "$LIVE" old_receipts
  say "Routes and data"; with_env "$LIVE" bash -c 'BASE=$PUBLIC_BASE_URL TOKEN=$API_TOKEN ./check_routes.sh && ./load_data.sh'
  say "The medical practice pushes a referral to the bridge"
  local pushed=yes
  if grep '^PUBLIC_BASE_URL=.*https://' .env >/dev/null; then
    local code=0
    with_env "$LIVE" bash -c 'set -o pipefail; curl -fsS --max-time 120 -X POST -H "Authorization: Bearer $API_TOKEN" -H "Content-Type: application/json" -d "{}" \
      "$PUBLIC_BASE_URL/ode/ehr/referrals/REF-2027-008/push" | python3 bridge_check.py stored' || code=$?
    if [ "$code" = 3 ]; then       # somebody answered this referral: the bridge rightly refuses to start it again. Try a new one
      echo "The practice's own referral was answered before, so a new one is sent instead."
      with_env "$LIVE" python3 bridge_check.py send || pushed=""
    elif [ "$code" != 0 ]; then pushed=""; fi
  else echo "SKIP the push: it needs an https address"; fi
  say "The dentist accepts a referral, and the practice collects the answer"
  with_env "$LIVE" python3 bridge_check.py answer || pushed=""
  say "Tester"; with_env "$LIVE" tester ~/ohia-facade-tester
  [ -n "$pushed" ] || stop "the update is installed and the other checks passed, but a referral through the bridge failed. See: docker compose logs --tail 50 facade bridge"
  say "THE UPDATE IS DONE"
}

back() {
  [ -s "$BACKUP/version.txt" ] || stop "there is no backup that names the old version"
  cd "$LIVE"; git checkout -q "$(cat "$BACKUP/version.txt")"; git log -1 --oneline; cd deploy
  # shellcheck disable=SC2046
  docker compose build $(docker compose config --services | grep -xE 'facade|bridge')     # an old version may have no bridge
  docker compose up -d --remove-orphans; docker compose up -d --force-recreate caddy
  with_env "$LIVE" answers; with_env "$LIVE" old_receipts
  with_env "$LIVE" ./load_data.sh
  say "THE OLD VERSION RUNS"
}

restore() {
  backup_is_whole
  echo "This replaces ALL data of the live server with the backup. What was stored after $(date -r "$BACKUP/database.dump") is lost."
  local answer=""; read -r -p "Type restore to go on: " answer || true; [ "$answer" = restore ] || stop "nothing was changed"
  cd "$LIVE/deploy"; docker compose create facade; docker compose up -d --wait hapi-db
  # The bridge too: with its old record still open, it would change records that are no longer its own. An old version has none.
  # shellcheck disable=SC2046
  down=yes; docker compose stop caddy hapi facade $(docker compose config --services | grep -x bridge)
  docker compose exec -T hapi-db psql -q -U hapi -d postgres -c 'DROP DATABASE hapi WITH (FORCE)' -c 'CREATE DATABASE hapi' </dev/null
  docker compose exec -T hapi-db pg_restore -U hapi -d hapi --exit-on-error < "$BACKUP/database.dump"
  stores_back
  if [ ! -e "$BACKUP/bridge-data.tar.gz" ] && docker compose config --services | grep -x bridge >/dev/null; then      # a backup from before the bridge
    in_volumes_of bridge sh -c 'rm -f /data/referrals-fhir.sqlite3*' </dev/null
  fi
  docker compose up -d
  with_env "$LIVE" answers; down=""; with_env "$LIVE" old_receipts
  say "THE BACKUP IS BACK"
}

case "${1:-}" in
  backup|copy|update|back|restore) "$1" ;;
  copy-remove) copy_remove ;;
  *) trap - EXIT; sed -n '2,4p' "$0"; exit 2 ;;
esac
