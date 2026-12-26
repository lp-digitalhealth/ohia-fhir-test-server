# End-to-end checks

For developers. These runs exercise the facade against a **real HAPI** and the real data repository at its pinned commits, with stand-in testers written independently of the facade (Python and PyJWT, where the facade uses Java and Nimbus), plus browser checks of the `/viewer/` page (Playwright, Chromium).

They are not part of `mvn test` because they need Docker, the network and Python. Install: `pip install PyJWT cryptography`; the browser checks also need Node.js and Playwright. The unit and in-process tests are separate: run `mvn test` in `facade/`.

## What is here

| Script | What it checks |
|---|---|
| `run_all.sh` | runs everything below, in order (see "Run them all") |
| `gen_registry.py` | writes a throwaway tester key and the registry entry for it |
| `hapi_docker.sh` | starts an empty HAPI in Docker, replacing the previous one |
| `accept_stub.py` | a stand-in partner on port 9300 that accepts whatever the page sends |
| `run_e2e.py` | UC07 send: seed into real HAPI, send to a stand-in tester, the tester fetches images with ARex (token, replay refused, digests, retraction, delivery log) |
| `run_uc04a_e2e.py` | the facade receives a UC04a payload and pulls its images from `uc04a_sender_stub.py` (independent sender) |
| `run_uc04a_two_manifests_e2e.py` | one UC04a payload with two ARex manifests, each served by its own stand-in sender |
| `run_uc07_receive_e2e.py` | the facade receives a UC07 referral and pulls its radiographs |
| `viewer_check.js`, `ui_check.js`, `roles_check.js` | the page: received receipts and a hostile receipt, Send and Sent tabs, role workspaces |
| `ehr_e2e.sh` | not in `run_all.sh`; needs no HAPI. A practice without FHIR: records in a real PostgreSQL, a push from the page (`ehr_check.js`) to the real 360X bridge, and its FHIR file compared with the one from the reference package (`ehr_compare.py`). Then an invented record with a value in every column (`ehr_full_record.sql`), and each value is looked for in the file (`ehr_full_record.py`). Needs a checkout of `ode-360x-adapter`; its opening comment says what else |
| `suite_check.js`, `referring_check.js`, `uc04a_check.js` | the Developer Tests tab, the Referring practice workspace, UC04a on the workspaces |
| `hie_check.js`, `uc03_pa_check.js`, `story_check.js` | the HIE seat (UC03), UC03 prior authorization, the Story workspace |
| `attachments_check.js`, `first_run_check.js` | non-image attachments; one-click first run from an empty server |

Each script's opening comment says which environment variables it reads and what state it needs.

## Run them all

`run_all.sh` runs every check in this folder in the order and state each needs: it starts the facade on a new, empty data folder for each group, writes the tester registry, starts the stand-in partner the page checks send to, and prints which checks passed. The automated build (`.github/workflows/ci.yml`, job "End-to-end and browser checks") runs exactly this against a real HAPI.

```bash
cd facade
```

```bash
mvn -q package -DskipTests
```

```bash
e2e/hapi_docker.sh
```

```bash
HAPI_RESET_CMD=$PWD/e2e/hapi_docker.sh e2e/run_all.sh
```

`hapi_docker.sh` starts an empty HAPI in Docker on port 8090, replacing the one it started before. With `HAPI_RESET_CMD` set, each group of checks gets an empty HAPI, so one group's stored data cannot change another's result; without it they share one HAPI and some page checks will fail.

Exit code 0 means every check passed. Logs and screenshots are left in the folder the last line names. The sections below run the checks one at a time.

## UC07 send

```bash
cd facade
mvn -q package -DskipTests                       # builds target/ohia-facade-0.1.0.jar
docker run -d --name e2e-hapi -p 8090:8080 -e HAPI_FHIR_FHIR_VERSION=R4 hapiproject/hapi:latest
mkdir -p /tmp/e2e/data && python3 e2e/gen_registry.py /tmp/e2e          # tester key + registry
export API_TOKEN=any-long-test-value
API_TOKEN=$API_TOKEN FACADE_HAPI_BASE_URL=http://localhost:8090/fhir FACADE_DATA_DIR=/tmp/e2e/data \
  FACADE_PUBLIC_BASE_URL=http://localhost:8091 FACADE_CLIENTS_FILE=/tmp/e2e/e2e-clients.json SERVER_PORT=8091 \
  java -jar target/ohia-facade-0.1.0.jar --facade.send.allow-http=true --facade.send.allow-private-targets=true &
# wait until http://localhost:8091/internal/health answers, then:
python3 e2e/run_e2e.py /tmp/e2e                  # prints PASS/FAIL per check; exit 0 = all passed
docker rm -f e2e-hapi
```

## UC04a receiver and viewer

`run_uc04a_e2e.py` sends the real UC04a bundle to `/ode/receive/uc04a?wait=true` with an independent Python sender (`uc04a_sender_stub.py`, PyJWT) that verifies the facade's signed assertion with the key from `/arex/jwks.json`. (The scripts ask for the finished receipt with `wait=true`; without it the server answers at once with a FHIR transaction-response and finishes the callback afterwards.) Start HAPI and the facade as above (no clients file needed), then:

```bash
API_TOKEN=$API_TOKEN E2E_PAYLOAD=authored python3 e2e/run_uc04a_e2e.py      # authored | no-subscription | no-filter
API_TOKEN=$API_TOKEN FACADE_DATA_DIR=/tmp/e2e/data SHOTS=/tmp/shots node e2e/viewer_check.js   # needs Playwright
```

`authored` is the data as published: real HAPI refuses its Subscription, so the Subscription is not stored and `SUBSCRIPTION_NOT_STORED` is reported. Run the browser check after the Python runner (it opens a receipt that run leaves).

`run_uc07_receive_e2e.py` does the same for a UC07 referral (`POST /ode/receive/uc07`).

## Page checks that need extra setup

- `ui_check.js` drives the Send, Sent and Received tabs against the real facade with a stand-in tester on port 9300. Start the facade with a registry that lists a tester `tester-ui` whose `allowedTargetPrefixes` is `http://127.0.0.1:9300/fhir` and whose `organizationsByUseCase` maps `uc04a` to `Organization/org-barton-springs-dental`; run `run_uc07_receive_e2e.py` first (it leaves a UC07 receipt); and start from an empty data folder (the check begins with "data not loaded").
- `suite_check.js` and `referring_check.js` need the same `tester-ui` registry entry and something on port 9300 that answers a POST with 200.
- `hie_check.js`, `uc03_pa_check.js`, `uc04a_check.js`, `attachments_check.js` and `first_run_check.js` start from an empty data folder; the facade must be able to reach the data repository.
- `roles_check.js` needs a UC07 receipt and a UC04a receipt: run `run_uc07_receive_e2e.py` and `run_uc04a_e2e.py` first.

## Notes

- The two `--facade.send.*` flags exist for tests only (the stand-in receiver is plain http on 127.0.0.1). Never set them on a real deployment.
- If a proxy intercepts localhost traffic, set `no_proxy=localhost,127.0.0.1`.
- If a build or seed call fails with a certificate error (`PKIX`), the network intercepts TLS; do not disable verification, use an unintercepted network.

## Not yet verified

The page-check scripts were reviewed for this README by reading their headers, not re-run. Run them against your own build before relying on a result.
