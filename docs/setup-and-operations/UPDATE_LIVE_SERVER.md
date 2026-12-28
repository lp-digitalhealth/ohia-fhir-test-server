# Update the live server and run every tester case

For the **organizer**. Run these on the server (your cloud VM), in order, in one terminal session. Each block can be pasted as it is: the server's address and token are read from `deploy/.env`, so there is nothing to type in.

**Before you start:** the pull requests you want for `ohia-test-data`, `ohia-facade-tester` and `ohia-fhir-test-server` must be merged. The server takes what is on `main`.

`arex-callback` is left out: it needs a public receiver.

**What the tester writes:** `payer-notice`, `hie-referral` and `closing-loop` store test records on the server. `hie-referral` overwrites the UC03 sample records.

## 1. Update the server

```bash
cd ~/ohia-fhir-test-server
git status --short
```

This should print nothing. If it lists files, stop and keep them somewhere safe before going on.

Note the version you have now, in case you need to go back:

```bash
git rev-parse --short HEAD | tee ~/ohia-previous-version.txt
```

```bash
git checkout main && git pull
git log -1 --oneline
```

```bash
cd deploy
docker compose build facade bridge
```

The build takes several minutes. If it fails, stop here: the running server is untouched.

```bash
docker compose up -d
docker compose up -d --force-recreate caddy
```

Wait two or three minutes, then:

```bash
docker compose ps
```

`facade` and `hapi-db` should say `healthy`.

## 2. Check the routes

```bash
set -a; . ./.env; set +a
BASE=$PUBLIC_BASE_URL TOKEN=$API_TOKEN ./check_routes.sh
```

Every line should say `PASS`.

## 3. Reload the test data

The new release reads new data, so load all of it again.

```bash
./load_data.sh
```

Ten lines should say `PASS`, or nine and one `SKIP` if `EHR_DB_PASSWORD` is not set in `.env` (the medical practice's records are then off). A line that says `FAIL` gives the reason. The data comes from the public `ohia-test-data` repository, at the one version this release was tested with.

Receipts stored before this update keep the old addresses. They are not converted.

## 4. Get the tester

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

## 5. Run the cases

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

## 6. If something fails

| What you see | What to do |
|---|---|
| Routes answer 401 or 404 | `docker compose up -d --force-recreate caddy`, from `deploy/` |
| A data load answers 502 | The server could not fetch the data. Run it again; then `docker compose logs facade --tail 50` |
| `patient-access` says the data is not loaded | Repeat step 3 |
| Every tester step fails to connect | The VM may not reach its own public address. Run the tester from your own computer instead |

To go back to the version you had:

```bash
cd ~/ohia-fhir-test-server
git checkout "$(cat ~/ohia-previous-version.txt)"
cd deploy
docker compose build facade bridge && docker compose up -d && docker compose up -d --force-recreate caddy
```

If it says that there is no service `bridge`, the old version has none: run the last line again without the word `bridge`.

Then load the data again. An older version may not have `load_data.sh`; if so, use the page's **Load** buttons.

## Optional: try the newest test data

GitHub already does this every Monday on a temporary server and opens an issue if it fails (the "Newest test data" workflow). Do it here only to see the newest data on your own server. The server's code does not change.

```bash
cd ~/ohia-fhir-test-server/deploy
set -a; . ./.env; set +a
./load_data.sh latest
```

The `PASS` lines are the main check: the server refuses a set whose files are missing, malformed or fail their digests. Then run step 5 and open the page to see that the screens still look right. The tester's `patient-access` case reads the data you loaded; the other cases mostly send the tester's own samples.

If something fails, keep the output: the data and the server no longer agree.

**Go back to the tested version when you finish:**

```bash
cd ~/ohia-fhir-test-server/deploy
./load_data.sh
```

A record that exists only in the newest data stays in the FHIR database after you go back.

Not covered by `latest`: the prior-authorization sample, the closed-referral sample, the UC03 sample sent through Connie, and the practice records. They always use the tested version. Pressing a **Load** button on the page also loads the tested version.
