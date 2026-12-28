#!/usr/bin/env bash
# For this pull request only: the update script and the guide's commands, on a server that starts as the live one is now.
set -euo pipefail
T=$RUNNER_TEMP LIVE=~/ohia-fhir-test-server; GUIDE="$PWD/docs/setup-and-operations/UPDATE_LIVE_SERVER.md"
fail() { echo "REHEARSAL FAILED: $*"; exit 1; }
git clone -q --bare . "$T/server.git"; git -C "$T/server.git" branch -f main "$(git rev-parse HEAD)"
real=https://github.com/lp-digitalhealth/ohia-fhir-test-server.git
git config --global url."$T/server.git".insteadOf $real
git clone -q $real $LIVE; cd $LIVE; git checkout -q -B main 26f225d; git branch -q --set-upstream-to origin/main; cd deploy
printf '%s\n' "POSTGRES_PASSWORD=$(openssl rand -hex 16)" "API_TOKEN=$(openssl rand -hex 32)" SITE_ADDRESS=:80 HTTP_PORT=8080 HTTPS_PORT=8443 ALLOW_HTTP=1 > .env
printf 'PUBLIC_BASE_URL=http://localhost:8080' >> .env       # no line end, on purpose
echo '{"clients":[{"clientId":"a-partner","requestingOrganization":"Organization/x","allowedTargetPrefixes":["https://partner.example.org/fhir"],"jwks":{"keys":[]}}]}' > ../facade/config/clients.json
for i in 1 2 3; do docker compose up -d --build > "$T/old-build.log" 2>&1 && break; echo "the old version did not build, try $i:"; tail -15 "$T/old-build.log"; [ $i -lt 3 ]; sleep 20; done
api() { ( set -a; . $LIVE/deploy/.env; curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $API_TOKEN" "$@" ); }
for i in $(seq 120); do [ "$(api 'http://localhost:8080/fhir/Patient?_count=1') $(api http://localhost:8080/ode/health)" = "200 200" ] && break; sleep 3; done
( set -a; . ./.env; ./load_data.sh; git clone -q https://github.com/lp-digitalhealth/ohia-facade-tester.git "$T/t"; cd "$T/t"; python3 -m tester load
  export BASE_URL=$PUBLIC_BASE_URL; for c in hie-referral closing-loop; do python3 -m tester run --case $c | tail -1; done )
state() { docker ps --no-trunc --filter label=com.docker.compose.project=deploy --format '{{.Names}} {{.ID}} {{.Image}}' | sort; md5sum $LIVE/deploy/.env $LIVE/facade/config/clients.json; git -C $LIVE rev-parse HEAD; docker image inspect -f '{{.Id}}' ohia-facade:local; }
refuses() { local why=$1; shift; "$@" > "$T/no.log" 2>&1 < /dev/null && fail "not refused: $*"; grep -q "$why" "$T/no.log" || { tail -20 "$T/no.log"; fail "wrong reason: $*"; }; echo "ok      refused: $why"; }
# The guide's own commands, in order
mapfile -t G < <(sed '/^## Optional/,$d' "$GUIDE" | sed -n '/^```bash$/,/^```$/p' | grep -v '^```'); printf 'guide: %s\n' "${G[@]}"; [ ${#G[@]} = 7 ] || fail "seven commands expected"
eval "${G[0]}"; U=~/live_update.sh
# What a terminal may still have from before
export COMPOSE_PROJECT_NAME=deploy PUBLIC_BASE_URL=http://localhost:8080 HTTP_PORT=8080 API_TOKEN=wrong SITE_ADDRESS=:99
echo "##### BEFORE THERE IS A BACKUP"; before=$(state)
for c in copy update restore back; do refuses "there is no backup" bash $U $c; done
echo "##### BACKUP"; (cd /; eval "${G[1]}") 2>&1 | tee "$T/backup.log"; tail -3 "$T/backup.log" | grep -q "THE BACKUP IS MADE"
refuses "ohia-backup exists" bash $U backup; refuses "was not tried on a copy" bash $U update
[ "$(state)" = "$before" ] || fail "the backup changed the live server"
echo "##### DAMAGED BACKUPS"
cp ~/ohia-backup/database.dump "$T/d"; head -c 100000 "$T/d" > ~/ohia-backup/database.dump; refuses "database in the backup is damaged" bash $U copy; echo restore | bash $U restore > "$T/no.log" 2>&1 && fail "restored a damaged dump"; cp "$T/d" ~/ohia-backup/database.dump
cp ~/ohia-backup/facade-data.tar.gz "$T/f"; : > ~/ohia-backup/facade-data.tar.gz; echo restore | bash $U restore > "$T/no.log" 2>&1 && fail "restored an empty archive"; cp "$T/f" ~/ohia-backup/facade-data.tar.gz
echo "##### NO DOWNLOAD"; mv "$T/server.git" "$T/away"; (cd $LIVE/deploy; refuses "server.git" bash $U copy); mv "$T/away" "$T/server.git"; mkdir -p ~/ohia-copy; bash $U copy-remove; [ ! -e ~/ohia-copy ]
[ "$(state)" = "$before" ] || fail "a refused command changed the live server"
echo "##### COPY"; (cd $LIVE/deploy; eval "${G[2]}") 2>&1 | tee "$T/copy.log"; grep -q "THE COPY PASSED" "$T/copy.log"
[ "$(state)" = "$before" ] || { state; echo "$before"; fail "the copy changed the live server"; }
docker inspect -f '{{json .Config.Env}}' "$(docker ps -q --filter label=com.docker.compose.project=ohia-copy --filter label=com.docker.compose.service=hapi)" | grep -q 'RESTHOOK_ENABLED=false' || fail "the copy may send notices"
refuses "ohia-copy exists" bash $U copy
eval "${G[3]}"; [ ! -e ~/ohia-copy ]; [ -z "$(docker volume ls -q | grep ohia-copy)" ] || fail "the copy left something"; [ "$(state)" = "$before" ] || fail "copy-remove changed the live server"
echo "##### UPDATE"; eval "${G[4]}" 2>&1 | tee "$T/update.log"; grep -q "THE UPDATE IS DONE" "$T/update.log"; grep -q "SKIP the push" "$T/update.log"
cd $LIVE/deploy; env -u COMPOSE_PROJECT_NAME docker compose exec -T bridge python -c 'import ode_adapter as o; assert o.__version__ == "1.0.1"; print("bridge", o.__version__)'
grep -cE '^(EHR_DB_PASSWORD|BRIDGE_TOKEN)=.{64}$' .env | grep -qx 2; now=$(md5sum .env)
echo "##### UPDATE AGAIN"; bash $U update > "$T/again.log" 2>&1 || { tail -30 "$T/again.log"; fail "a second update"; }; [ "$now" = "$(md5sum .env)" ] || fail "new secrets the second time"
echo "##### BACK"; eval "${G[5]}" 2>&1 | tail -25; [ "$(git rev-parse HEAD)" = "$(git rev-parse 26f225d)" ]
echo "##### RESTORE"; refuses "nothing was changed" bash $U restore; 
# A restore that breaks half-way says so, and a second one repairs it
mkdir "$T/bin"; printf '#!/bin/sh\ncase "$*" in *"pg_restore -U hapi"*) exit 1;; esac\nexec %s "$@"\n' "$(command -v docker)" > "$T/bin/docker"; chmod +x "$T/bin/docker"
echo restore | PATH="$T/bin:$PATH" bash $U restore > "$T/no.log" 2>&1 && fail "a broken restore passed"; grep "THE LIVE SERVER IS DOWN" "$T/no.log"
echo restore | eval "${G[6]}" 2>&1 | tee "$T/restore.log" | tail -8; grep -q "THE BACKUP IS BACK" "$T/restore.log"; grep -q "PASS old receipts" "$T/restore.log"
echo "REHEARSAL PASSED"
