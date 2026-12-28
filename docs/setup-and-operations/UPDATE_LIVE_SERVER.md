# Update the live server and run every tester case

For the **organizer**. Run these on the server (your cloud VM), in order, in one terminal session. Each block can be pasted as it is: the server's address and token are read from `deploy/.env`, so there is nothing to type in.

**Before you start:** the pull requests you want for `ohia-test-data`, `ohia-facade-tester` and `ohia-fhir-test-server` must be merged. The server takes what is on `main`.

`arex-callback` is left out: it needs a public receiver.

**What the tester writes:** `payer-notice`, `hie-referral` and `closing-loop` store test records on the server. `hie-referral` overwrites the UC03 sample records.

**The order:** a backup, a try on a copy, then the live server. The live server is away for a few seconds during the backup, and for some minutes during the update. Do it when no team is testing.

**Your terminal:** read this page on GitHub, not on the server: the server still has the old page. If you close the terminal, go on in a new one, at the start of a step.

## 1. Make a backup

```bash
cd ~/ohia-fhir-test-server
git status --short
```

This should print nothing. If it lists files, stop and keep them somewhere safe before going on.

```bash
df -h ~ && free -h
```

The copy in step 2 needs about 4 GB of free memory ("available") and 10 GB of free disk. With less, stop here and ask: the copy could slow down the live server.

```bash
mkdir -m 700 ~/ohia-backup
git rev-parse --short HEAD | tee ~/ohia-backup/version.txt
cp -p deploy/.env ~/ohia-backup/env
cp -p facade/config/clients.json ~/ohia-backup/clients.json
```

If it says that `ohia-backup` exists, an earlier backup is there: rename that one first.

```bash
cd ~/ohia-fhir-test-server/deploy
( set -a; . ./.env; curl -fsS -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/ode/receipts?limit=100" ) > ~/ohia-backup/receipts.json
docker compose stop facade
docker compose exec -T hapi-db pg_dump -U hapi -Fc hapi > ~/ohia-backup/database.dump
docker run --rm --volumes-from "$(docker compose ps -aq facade)" postgres:16-alpine tar -C /data -cz . > ~/ohia-backup/facade.tar.gz
docker compose start facade
```

```bash
docker compose exec -T hapi-db pg_restore -l < ~/ohia-backup/database.dump | grep -c "TABLE DATA"
tar -tzf ~/ohia-backup/facade.tar.gz | grep -c .
ls -lh ~/ohia-backup
```

Both numbers should be more than 0, and no file should be empty. **The folder holds the server's tokens and its private key.** Never share it.

## 2. Try the update on a copy

The copy runs beside the live server, with the new version and the data from your backup. It answers only on this machine, at port 8081. It knows no partner and sends no notices.

```bash
git clone -q https://github.com/lp-digitalhealth/ohia-fhir-test-server.git ~/ohia-copy
cd ~/ohia-copy/deploy
( umask 077
  grep -vE '^(COMPOSE_PROJECT_NAME|SITE_ADDRESS|HTTP_PORT|HTTPS_PORT|PUBLIC_BASE_URL|EHR_DB_PASSWORD|BRIDGE_TOKEN)=' ~/ohia-backup/env > .env
  printf '\n%s\n' COMPOSE_PROJECT_NAME=ohia-copy SITE_ADDRESS=:80 HTTP_PORT=127.0.0.1:8081 HTTPS_PORT=127.0.0.1:8444 PUBLIC_BASE_URL=http://localhost:8081 \
    "EHR_DB_PASSWORD=$(openssl rand -hex 32)" "BRIDGE_TOKEN=$(openssl rand -hex 32)" >> .env )
echo '{"clients":[]}' > ../facade/config/clients.json
printf 'services:\n  hapi:\n    environment:\n      HAPI_FHIR_SUBSCRIPTION_RESTHOOK_ENABLED: "false"\n' > docker-compose.override.yml
docker compose build facade bridge
```

The build takes several minutes. Then put the backup in, and start the copy:

```bash
cd ~/ohia-copy/deploy
docker compose up -d --wait hapi-db
docker compose exec -T hapi-db pg_restore -U hapi -d hapi --exit-on-error < ~/ohia-backup/database.dump
docker compose create facade
docker run --rm -i --volumes-from "$(docker compose ps -aq facade)" postgres:16-alpine tar -C /data -xz < ~/ohia-backup/facade.tar.gz
docker compose up -d
```

Wait until it answers. This can take some minutes:

```bash
( cd ~/ohia-copy/deploy; set -a; . ./.env
  for path in "fhir/Patient?_count=1" ode/health; do until curl -fs -o /dev/null -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/$path"; do sleep 5; done; done; echo "The copy answers." )
```

Check it. The brackets keep the copy's settings out of your terminal, so paste each block whole:

```bash
( cd ~/ohia-copy/deploy; set -a; . ./.env
  curl -fsS -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/ode/receipts?limit=100" | cmp - ~/ohia-backup/receipts.json && echo "PASS the old receipts are the same"
  BASE=$PUBLIC_BASE_URL TOKEN=$API_TOKEN ./check_routes.sh
  ./load_data.sh
  curl -fsS -o /dev/null -X POST -H "Authorization: Bearer $BRIDGE_TOKEN" -H 'Content-Type: application/zip' \
    --data-binary @../facade/src/test/resources/uc08-kidney/01-request-coded/package.zip "$PUBLIC_BASE_URL/360x/inbound"
  docker compose exec -T bridge cat /out/REF-2027-008.json | grep -q '"ServiceRequest"' && echo "PASS the bridge wrote its file" )
```

Every line should say `PASS`, and ten data sets should load.

```bash
( cd ~/ohia-copy && git clone -q https://github.com/lp-digitalhealth/ohia-facade-tester.git tester && cd tester && python3 -m tester load
  set -a; . ../deploy/.env; export BASE_URL=$PUBLIC_BASE_URL ALLOW_HTTP=1
  for c in baseline patient-access payer-notice hie-referral closing-loop; do python3 -m tester run --case "$c"; echo "== $c: exit code $?"; done )
```

Each case should end with exit code 0. **If anything fails, stop here** and keep the output: the live server is untouched.

Then remove the copy. The name `ohia-copy` keeps this away from the live server:

```bash
cd ~/ohia-copy/deploy && docker compose -p ohia-copy down -v
cd ~ && rm -rf ~/ohia-copy
```

## 3. Update the live server

```bash
cd ~/ohia-fhir-test-server
git checkout main && git pull
git log -1 --oneline
```

The medical practice (UC08) and the 360X bridge each need a secret. This makes the ones that are missing and shows none of them:

```bash
cd ~/ohia-fhir-test-server/deploy
sed -i -e '$a\' .env
for v in EHR_DB_PASSWORD BRIDGE_TOKEN; do
  grep -q "^$v=." .env || { sed -i "/^$v=/d" .env; echo "$v=$(openssl rand -hex 32)" >> .env; echo "$v is new"; }
done
```

This registers the server's own bridge, so that the page may push a referral to it. The other entries stay:

```bash
cd ~/ohia-fhir-test-server/deploy
( set -a; . ./.env; python3 - <<'PY'
import json, os
file = "../facade/config/clients.json"
known = json.load(open(file))
if not any(c["clientId"] == "ode-360x-bridge" for c in known["clients"]):
    known["clients"].append({"clientId": "ode-360x-bridge", "requestingOrganization": "Organization/ode-360x-bridge",
                             "allowedTargetPrefixes": [os.environ["PUBLIC_BASE_URL"] + "/360x/inbound"], "jwks": {"keys": []}})
    json.dump(known, open(file, "w"), indent=2)
print([c["clientId"] for c in known["clients"]])
PY
)
```

```bash
cd ~/ohia-fhir-test-server/deploy
docker compose build facade bridge
```

The build takes several minutes. If it fails, stop here: the running server is untouched.

```bash
docker compose up -d
docker compose up -d --force-recreate caddy
```

Wait until it answers, some minutes:

```bash
( cd ~/ohia-fhir-test-server/deploy; set -a; . ./.env
  for path in "fhir/Patient?_count=1" ode/health; do until curl -fs -o /dev/null -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/$path"; do sleep 5; done; done; echo "The server answers." )
docker compose ps
```

`facade` and `hapi-db` should say `healthy`.

## 4. Check the routes and the old receipts

```bash
cd ~/ohia-fhir-test-server/deploy
set -a; . ./.env; set +a
BASE=$PUBLIC_BASE_URL TOKEN=$API_TOKEN ./check_routes.sh
```

Every line should say `PASS`.

```bash
curl -fsS -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/ode/receipts?limit=100" | cmp - ~/ohia-backup/receipts.json && echo "PASS the old receipts are the same"
```

If a team sent something after your backup, this says that the files differ. Then look at the receipts on the page.

## 5. Reload the test data

The new release reads new data, so load all of it again.

```bash
cd ~/ohia-fhir-test-server/deploy
set -a; . ./.env; set +a
./load_data.sh
```

Ten lines should say `PASS`, or nine and one `SKIP` if `EHR_DB_PASSWORD` is not set in `.env` (the medical practice's records are then off). A line that says `FAIL` gives the reason. The data comes from the public `ohia-test-data` repository, at the one version this release was tested with.

Receipts stored before this update keep the old addresses. They are not converted.

## 6. Push a referral to the bridge

```bash
cd ~/ohia-fhir-test-server/deploy
set -a; . ./.env; set +a
curl -fsS -H "Authorization: Bearer $API_TOKEN" "$PUBLIC_BASE_URL/ode/ehr/bridge"; echo
curl -fsS -X POST -H "Authorization: Bearer $API_TOKEN" -H 'Content-Type: application/json' -d '{}' "$PUBLIC_BASE_URL/ode/ehr/referrals/REF-2027-008/push" | grep -o '"outcome":"[a-z]*"'
docker compose exec -T bridge cat /out/REF-2027-008.json | grep -q '"ServiceRequest"' && echo "PASS the bridge wrote its file"
```

It should say `"outcome":"delivered"` and `PASS`. The page shows the same under **Medical practice (EHR)**. A push needs an `https` address, so it can not be tried on the copy.

## 7. Get the tester

```bash
if [ -d ~/ohia-facade-tester ]; then
  git -C ~/ohia-facade-tester checkout main && git -C ~/ohia-facade-tester pull
else
  git clone https://github.com/lp-digitalhealth/ohia-facade-tester.git ~/ohia-facade-tester
fi
cd ~/ohia-facade-tester && python3 -m tester load
```

The last line loads the published use cases that the cases need. It writes nothing to the server.

The five cases below need only Python 3, with no packages to install.

## 8. Run the cases

```bash
cd ~/ohia-facade-tester
set -a; . ~/ohia-fhir-test-server/deploy/.env; set +a
export BASE_URL=$PUBLIC_BASE_URL
mkdir -p ~/tester-results
for c in baseline patient-access payer-notice hie-referral closing-loop; do
  python3 -m tester run --case "$c" --out ~/tester-results/"$c".json
  echo "== $c: exit code $?"
done
```

Expected, with exit code 0 for each:

| Case | Steps that should pass |
|---|---:|
| `baseline` | 15 of 15 |
| `patient-access` | 15 of 15 |
| `payer-notice` | 7 of 7 |
| `hie-referral` | 7 of 7 |
| `closing-loop` | 9 of 9 |

The reports are in `~/tester-results/`. They hide the token, so they are safe to share for diagnosis; they do name your server.

If `BASE_URL` does not start with `https://`, the tester stops: this server is not set up with a public address.

## 9. If something fails

| What you see | What to do |
|---|---|
| Routes answer 401 or 404 | `docker compose up -d --force-recreate caddy`, from `deploy/` |
| A data load answers 502 | The server could not fetch the data. Run it again; then `docker compose logs facade --tail 50` |
| `patient-access` says the data is not loaded | Repeat step 5 |
| Every tester step fails to connect | The VM may not reach its own public address. Run the tester from your own computer instead |

To go back to the version you had. The data stays:

```bash
cd ~/ohia-fhir-test-server
git checkout "$(cat ~/ohia-backup/version.txt)"
cd deploy
docker compose build $(docker compose config --services | grep -xE 'facade|bridge')
docker compose up -d --remove-orphans && docker compose up -d --force-recreate caddy
```

Then load the data again with `./load_data.sh`. The new settings in `.env` can stay.

**Only if the data itself is damaged,** put the backup back. Everything stored after the backup is lost:

```bash
cd ~/ohia-fhir-test-server/deploy
docker compose stop caddy hapi facade
docker compose exec -T hapi-db psql -U hapi -d postgres -c 'DROP DATABASE hapi WITH (FORCE)' -c 'CREATE DATABASE hapi'
docker compose exec -T hapi-db pg_restore -U hapi -d hapi --exit-on-error < ~/ohia-backup/database.dump
docker run --rm -i --volumes-from "$(docker compose ps -aq facade)" postgres:16-alpine sh -c 'find /data -mindepth 1 -delete && tar -C /data -xz' < ~/ohia-backup/facade.tar.gz
docker compose up -d
```

When all is well for some days, delete `~/ohia-backup`: it holds secrets.

## Optional: try the newest test data

GitHub already does this every Monday on a temporary server and opens an issue if it fails (the "Newest test data" workflow). Do it here only to see the newest data on your own server. The server's code does not change.

```bash
cd ~/ohia-fhir-test-server/deploy
set -a; . ./.env; set +a
./load_data.sh latest
```

The `PASS` lines are the main check: the server refuses a set whose files are missing, malformed or fail their digests. Then run step 8 and open the page to see that the screens still look right. The tester's `patient-access` case reads the data you loaded; the other cases mostly send the tester's own samples.

If something fails, keep the output: the data and the server no longer agree.

**Go back to the tested version when you finish:**

```bash
cd ~/ohia-fhir-test-server/deploy
./load_data.sh
```

A record that exists only in the newest data stays in the FHIR database after you go back.

Not covered by `latest`: the prior-authorization sample, the closed-referral sample, the UC03 sample sent through Connie, and the practice records. They always use the tested version. Pressing a **Load** button on the page also loads the tested version.
