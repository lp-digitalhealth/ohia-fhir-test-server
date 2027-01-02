# Install the OHIA FHIR test server

For the **organizer**: the person who installs and runs the server. You need a Linux host and basic command-line skills. At the end you will have the server running with HTTPS, protected by one shared access token, with the test data loaded, ready for testers (see [`../docs/setup-and-operations/ONBOARDING_TESTERS.md`](../docs/setup-and-operations/ONBOARDING_TESTERS.md)).

**Synthetic data only. Do not put real patient data in this server.** Access is one shared bearer token (section 11).

## What you are installing

Five containers (and one that prepares the database and ends, `ehr-db-init`), started by one Compose file ([`docker-compose.yml`](docker-compose.yml)):

| Container | What it is | Reachable from outside? |
|---|---|---|
| `caddy` | HTTPS front door; enforces the shared token | yes (ports 80 and 443) |
| `hapi` | HAPI FHIR JPA server (R4), the FHIR store | only through Caddy |
| `hapi-db` | PostgreSQL 16, the store's database | no |
| `facade` | Java 21 service built from [`../facade`](../facade): referral sender and receiver (UC03, UC04a, UC07), ARex content server, payer stub, Provider Access and patient-app FHIR bases, the `/viewer/` page | only through Caddy |
| `bridge` | the 360X bridge, [`ode-360x-adapter`](https://github.com/lp-digitalhealth/ode-360x-adapter) (Python), built from the commit that the Compose file pins: takes a referral as a 360X package, as a C-CDA alone or as an HL7 v2 message alone, and stores it on the FHIR server | only `POST /360x/inbound`, through Caddy |

Six named volumes hold state: `pgdata` (the database), `facade_data` (the facade's stored data and signing key), `bridge_out` (the bridge's FHIR files from before it stored on the FHIR server), `bridge_data` (the bridge's record of each referral, and its audit log), `caddy_data` (certificates) and `caddy_config`.

### What Caddy exposes

Routes are defined in [`Caddyfile`](Caddyfile). The facade handlers are declared before the `/fhir` handlers, so a facade fault never opens or breaks `/fhir`.

| Path | Goes to | Token at Caddy? |
|---|---|---|
| `GET`/`HEAD /fhir/metadata` | facade (CapabilityStatement); falls back to HAPI's if the facade is down | no |
| `OPTIONS` (browser CORS preflight) on `/fhir` paths | HAPI | no |
| `/fhir/ExplanationOfBenefit` and below (any method but `OPTIONS`) | facade (read and search; writes refused with 405) | yes |
| `/fhir/*` (everything else) | HAPI | yes |
| `/ode/*` and `/hie/*` (seeding, send, receipts, tests, identity, health, HIE seat) | facade | yes |
| `/arex/*` (ARex content, OAuth token endpoint, JWKS) | facade | no: the facade enforces its own ARex tokens |
| `POST /360x/inbound` (a 360X package, a C-CDA alone, or an HL7 v2 message alone) | bridge | no: the bridge checks its own token (`BRIDGE_TOKEN`), which is not the shared one |
| `GET /360x/outbox/<referral number>` (the dentist's answers, for the practice that sent the referral) | bridge | no: the same `BRIDGE_TOKEN` |
| `/viewer/*` (the static page) | facade | no: the page asks you for the token |
| `/patient-access/fhir/metadata` and `OPTIONS` below `/patient-access/fhir` | facade | no |
| `/patient-access/fhir/*` (patient-app base) | facade | yes |
| `/patient-data/fhir/metadata` and `OPTIONS` below `/patient-data/fhir` | facade | no |
| `/patient-data/fhir/*` (two US Core patient charts, read-only) | facade | yes |
| `/provider-access/fhir/metadata` | facade | no |
| `/provider-access/fhir/*` (plan's Provider Access base) | facade | yes, plus an `X-Requesting-Provider-NPI` header checked by the facade |
| `GET /cds-services` and `GET /payer/fhir/metadata` | facade (payer stub) | no |
| `/cds-services/*`, `/payer/fhir/*`, `/payer/benecare/*`, `/payer/gainwell/*` | facade (payer stub) | yes |
| anything else, including `/` | none | 401 |

## Prerequisites

- A Linux host, x86_64 or arm64, with Docker Engine and the Compose v2 plugin (`docker compose version` must work).
- About 2 GiB of RAM or more. Idle use of the four containers was measured at about 1.5 GiB (HAPI is the largest); peak use during the first image build and under load has not been measured.
- Outbound HTTPS from the host and from the containers to the container registries, Maven Central (the facade is built from source) and `raw.githubusercontent.com` (the facade downloads its test data from the `ohia-test-data` repository, section 8).
- For a public install: inbound TCP 80 and 443, and a DNS name (section 2).

## 1. Prepare the host

Any Linux host works. Create it with your provider, give it a public IPv4 address, and open inbound TCP 80 and 443 from anywhere and TCP 22 from your own address. Check the host's own firewall as well as the provider's network rules.

Example, Oracle Cloud (console wording changes): Compute, Instances, Create instance; image Canonical Ubuntu; a public subnet with a public IPv4 address; an SSH key; then open the subnet's security list for TCP 80, 443 and 22 as above. If the console says "Out of host capacity", retry later, try another availability domain, or choose a smaller shape.

## 2. A hostname for HTTPS (public install only)

Caddy obtains a certificate automatically, but needs a DNS name that points at the host's public IP:

- a name you own (an `A` record to the IP), or
- a free wildcard name such as `<ip-with-dashes>.sslip.io` (for example `203-0-113-7.sslip.io`). Shared free services can hit certificate rate limits.

For a local or private install, skip this section and use `SITE_ADDRESS=:80` (plain HTTP).

## 3. Install Docker

On Ubuntu or Debian either of these works. Check with `docker compose version` afterwards.

```bash
sudo apt-get update && sudo apt-get install -y docker.io
```

If `docker compose` is then missing, install the Compose plugin package your distribution offers (search with `apt search docker-compose`). Alternatively use Docker's own installer:

```bash
curl -fsSL https://get.docker.com | sudo sh
```

Let your user run Docker:

```bash
sudo usermod -aG docker $USER && newgrp docker
```

## 4. Get the code and configure it

```bash
git clone https://github.com/lp-digitalhealth/ohia-fhir-test-server.git
```

```bash
cd ohia-fhir-test-server/deploy
```

```bash
cp .env.example .env
```

Edit `.env`. It is git-ignored: never commit it, never paste it into chat or an issue.

| Variable | Required | Meaning |
|---|---|---|
| `POSTGRES_PASSWORD` | yes | a long random password |
| `API_TOKEN` | yes | the shared bearer token; generate with `openssl rand -hex 32` (hex only, no spaces or quotes) |
| `EHR_DB_PASSWORD` | no | the password of the database user `ehr`, for the medical practice's own records (UC08); hex only. Empty: that seat answers 503 and everything else works |
| `BRIDGE_TOKEN` | no | the token that the server and the 360X bridge share; make one as for `API_TOKEN`, and not the same one. Empty: the bridge refuses every push |
| `BRIDGE_KEEP_DAYS` | no | how many days the bridge keeps its record of a referral after it closes. Default 90 |
| `BRIDGE_CONTEXT` | no | where the bridge is built from, if not the pinned commit (a folder, or another commit) |
| `SITE_ADDRESS` | no (default `:80`) | your hostname for HTTPS, or `:80` for plain HTTP |
| `PUBLIC_BASE_URL` | no (default `http://localhost`) | `https://<server-host>`, or `http://localhost[:port]` locally; no trailing slash, no `/fhir`. Used in links HAPI and the facade return, including ARex image URLs |
| `HTTP_PORT`, `HTTPS_PORT` | no | host ports (default 80 and 443); change them if those are taken |
| `HAPI_IMAGE`, `POSTGRES_IMAGE`, `CADDY_IMAGE` | no | image overrides (a mirror or a pinned tag) |
| `MAVEN_IMAGE`, `JRE_IMAGE` | no | the facade's two **build** base images; set them to build behind a Docker Hub rate limit or a mirror |

`docker compose` refuses to start without `POSTGRES_PASSWORD` or `API_TOKEN` and says which one is missing, so the server cannot come up open by accident.

## 5. Build and start

```bash
docker compose build
```

The first build downloads Maven dependencies and takes several minutes.

```bash
docker compose up -d
```

```bash
docker compose ps
```

Wait until `hapi-db` and `facade` say `healthy`. HAPI can take a couple of minutes on its first start.

On an existing install, build the facade **before** restarting (`docker compose build facade`, then `up -d`), so a build problem cannot touch the running stack.

If the Maven stage fails with a certificate error (`PKIX path building failed`), the network between the build container and Maven Central intercepts TLS with a certificate the container does not trust. Build on an unintercepted network. Do not turn off certificate checking. See [`../docs/setup-and-operations/FACADE_BUILD_GUIDE.md`](../docs/setup-and-operations/FACADE_BUILD_GUIDE.md), "Pitfalls", for a workaround that builds the jar on the host.

## 6. Verify it

Load your settings into the shell once, then every command below can use `$BASE` and `$TOKEN`. If you changed `HTTP_PORT` and `SITE_ADDRESS` is `:80`, set `BASE` to match instead (for example `BASE=http://localhost:8080`).

```bash
cd ohia-fhir-test-server/deploy
```

```bash
set -a; . ./.env; set +a
```

```bash
BASE=$PUBLIC_BASE_URL
```

```bash
TOKEN=$API_TOKEN
```

```bash
code() { curl -s -o /dev/null -w '%{http_code}\n' "$@"; }
```

The script `check_routes.sh` runs every check in this section and says which failed:

```bash
BASE=$BASE TOKEN=$TOKEN ./check_routes.sh
```

The same checks by hand follow. Each line below is one check. The expected answer is on the right of the table.

| Command | Expect |
|---|---|
| `code $BASE/fhir/metadata` | 200 (open) |
| `code $BASE/fhir/Patient` | 401 (no token) |
| `code -H "Authorization: Bearer $TOKEN" $BASE/fhir/Patient` | 200 |
| `code -X POST -H 'Content-Type: application/fhir+json' -d '{}' $BASE/fhir/Patient` | 401 (a write needs the token) |
| `code $BASE/` | 401 (even HAPI's home page) |
| `code -H "Authorization: Bearer $TOKEN" $BASE/ode/health` | 200 (facade) |
| `code $BASE/ode/identity` | 401 |
| `code -H "Authorization: Bearer $TOKEN" $BASE/ode/identity` | 200 |
| `code $BASE/arex/jwks.json` | 200 (open) |
| `code $BASE/arex/.well-known/smart-configuration` | 200 (open) |
| `code $BASE/viewer/` | 200 (open page) |
| `code $BASE/viewer` | 302 (sent to `/viewer/`) |
| `code $BASE/cds-services` | 200 (open discovery) |
| `code $BASE/payer/fhir/metadata` | 200 (open) |
| `code $BASE/payer/fhir/Questionnaire` | 401 |
| `code $BASE/patient-access/fhir/metadata` | 200 (open) |
| `code $BASE/patient-access/fhir/Patient` | 401 |
| `code $BASE/provider-access/fhir/metadata` | 200 (open) |
| `code $BASE/provider-access/fhir/Patient` | 401 |
| `code $BASE/patient-data/fhir/metadata` | 200 (open) |
| `code $BASE/patient-data/fhir/Patient` | 401 |
| `code -X POST -H 'Content-Type: application/fhir+json' -d '{}' $BASE/hie/connie/fhir` | 401 |

Also read the capability statement:

```bash
curl -s $BASE/fhir/metadata | head -c 400
```

You should see a CapabilityStatement with `fhirVersion` 4.0.1 from the facade (not HAPI's own default statement).

A wrong token, an extended token, a lowercase `bearer` and the path trick `/fhir/metadata/../Patient` all return 401. A CORS preflight (`OPTIONS` with `Origin` and `Access-Control-Request-Method`, no token) returns 200; a bare `OPTIONS` without those headers returns 400 from HAPI, which is not a token failure.

## 7. Open the page

Go to `$BASE/viewer/`, paste the token and click **Load**. The page is static and holds no data; the token stays in that browser tab. A walkthrough of every workspace is in [`../docs/setup-and-operations/TOUR_OF_THE_PAGE.md`](../docs/setup-and-operations/TOUR_OF_THE_PAGE.md).

## 8. Load the test data

The facade downloads its test data from the `ohia-test-data` repository **at pinned commits** and loads it. Nothing loads by itself: run these after a fresh install, after changing a pin, and whenever you want to restore the sample data. All need the token and outbound HTTPS from the facade container to `raw.githubusercontent.com`. The page's **Load** buttons call the same endpoints.

| Call (all `POST`, token required) | What it loads | Where it goes | Pin in `application.yml` |
|---|---|---|---|
| `/ode/admin/seed` or `?useCase=uc07` | UC07 interaction 1: the pediatric root-canal referral package and its two radiographs | HAPI, plus the facade's own stored copy | `facade.seed.data-ref` (and `package-path`) |
| `/ode/admin/seed?useCase=uc04a` | UC04a interaction 1: the teledentistry referral and its two intraoral photos | HAPI, plus the facade's own stored copy | `facade.use-cases.uc04a.data-ref` |
| `/ode/admin/load-sample?useCase=uc07` (or `uc04a`) | Files this server's own copy of that referral as a received one, so the practice and plan views have a full record (seeds first if needed). Not a real exchange | HAPI and a receipt | the seed pin of that use case |
| `/ode/admin/load-sample?useCase=uc07&interaction=4` (or `uc04a`) | The closed-referral sample of that use case (the treating practice reports back, with a post-treatment radiograph) | a receipt | `facade.outcome.data-ref` |
| `/ode/admin/load-sample-pa` (add `?plan=ctdhp` for Connecticut) | A sample prior-authorization request, with its documents, into the payer stub | facade data volume | `facade.payer.data-ref` |
| `/ode/admin/seed-patient-access` | The payer's view of the UC07 member for the patient-app base (nine files) | facade data volume, not HAPI | `facade.patient-access.data-ref` |
| `/ode/admin/seed-provider-access` | The plan's attribution list and member data for the Provider Access base | facade data volume, not HAPI | `facade.provider-access.data-ref` |
| `/ode/admin/seed-patient-data` | The two US Core patient charts (Joe Castle, Sarah Okonkwo) served at `/patient-data/fhir` | facade data volume, not HAPI | `facade.patient-data.data-ref` |
| `/ode/admin/seed-eob` | Five oral claims-sharing ExplanationOfBenefit resources served at `/fhir/ExplanationOfBenefit` | facade data volume, not HAPI | `facade.eob.data-ref` |
| `/ode/admin/seed-story/uc03` | The five UC03 interaction Bundles replayed in the Physician and Family workspaces | facade data volume, not HAPI | `facade.story.data-ref` |
| `/ode/admin/seed-interactions/uc05` | UC05 (sleep apnea, Maya Torres): the four interactions in story order. The referral task keeps its history. The data's Subscriptions are stored switched off, because their addresses are made up | HAPI | `facade.interactions.data-ref` |
| `/ode/admin/seed-interactions/uc08` | UC08 (oral evaluation before kidney transplant, Angela Brooks): interactions 2 to 6, in the same way | HAPI | `facade.interactions.data-ref` |
| `/ode/admin/seed-ehr?useCase=uc08` | The kidney practice's own records (UC08, plain tables, no FHIR). Needs `EHR_DB_PASSWORD` | PostgreSQL, schema `ehr`; not HAPI's tables | `facade.ehr.data-ref` |
| `/ode/admin/route-sample?useCase=uc03` | Sends this server's UC03 sample referral through its own HIE seat (`/hie/connie/fhir`) | HAPI via the receiving side, plus a custody log | `facade.story.data-ref` (file: `facade.hie.sample-bundle`) |

Two things load on first use without an admin call: the treating practice's own visit record (`GET /ode/practice/uc07/record`, pin `facade.practice-record.data-ref`) and the UC03 practice record (`GET /ode/practice/uc03/record`, pin `facade.story.data-ref`).

An example, with `$BASE` and `$TOKEN` set as in section 6:

```bash
curl -s -X POST -H "Authorization: Bearer $TOKEN" "$BASE/ode/admin/seed?useCase=uc07"
```

To load all ten sets at once and see which failed, run `./load_data.sh` from `deploy/`. To try the newest data on the `main` branch of `ohia-test-data` before pinning it, run `./load_data.sh latest`, then `./load_data.sh` to go back. The ten `seed` calls take the same choice as `data=latest`; the server looks up the newest commit itself (it needs outbound HTTPS to `api.github.com` for this) and names it in the reply. The other calls in the table always use their pin.

Each loader checks the whole set first and changes nothing if anything is wrong (for example a digest that does not match), and is safe to run again.

**Pins.** Each data source is pinned to one commit of `ohia-test-data` in [`../facade/src/main/resources/application.yml`](../facade/src/main/resources/application.yml), never to a branch, so the data cannot change underneath you. To load newer data, change the `data-ref` for that source and rebuild the facade (`docker compose build facade && docker compose up -d`). The `FACADE_*_DATA_REF` environment variables named in that file exist, but `docker-compose.yml` does not pass them to the container; add them under the facade's `environment:` if you want to override a pin without editing the file. Bump a pin deliberately: the facade's tests carry copies of the data.

**Shared store.** What a tester sends and the data this server sends from share one HAPI. A tester who sends the sample under the same resource ids overwrites our copy; reload the data before sending.

## 9. Register a tester

Copy `facade/config/clients.example.json` to `facade/config/clients.json` (git-ignored) and fill in the tester's client id, organization, allowed target URL prefixes and public key. No restart is needed; the file is re-read when it changes. The full procedure for both directions is in [`../docs/setup-and-operations/ONBOARDING_TESTERS.md`](../docs/setup-and-operations/ONBOARDING_TESTERS.md).

Give a tester this server's identity (client id, algorithm, key address) with:

```bash
curl -s -H "Authorization: Bearer $TOKEN" $BASE/ode/identity
```

The public key is open at `$BASE/arex/jwks.json`. Guides for testers are in [`../docs/using-the-reference-server/`](../docs/using-the-reference-server/CONNECTING.md). See received referrals at `$BASE/viewer/` or with `curl -s -H "Authorization: Bearer $TOKEN" $BASE/ode/receipts`.

### The 360X bridge

To push the kidney practice's referral (UC08) from the page, the bridge must be registered like any other target. Add this entry to `clients.json`, with your own address. It has no key, because it fetches nothing from this server:

```json
{
  "clientId": "ode-360x-bridge",
  "requestingOrganization": "Organization/ode-360x-bridge",
  "allowedTargetPrefixes": ["https://<server-host>/360x/inbound"],
  "jwks": { "keys": [] }
}
```

Set `EHR_DB_PASSWORD` and `BRIDGE_TOKEN` in `.env`, run `docker compose up -d`, and load the practice's records. `GET /ode/ehr/bridge` says whether the entry and the token are in place. Then on the page: **Medical practice (EHR)**, open the order, **Push referral**. The page then names the Task that the bridge stored on the FHIR server. To see all that have the order's number:

```bash
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/fhir/Task?identifier=urn:ohia:referral-id%7CREF-2027-008"
```

- The bridge stores what it receives as new records, with its own patient. It changes only records that it stored itself. UC08's published records have the same number and stay as they are, so the search finds both. The bridge's also have the practice's own number (`urn:oid:2.999.360.8.1.2`).
- To play a practice that sends to this server from its own computer, use the medical record screen of the [facade tester](https://github.com/lp-digitalhealth/ohia-facade-tester). Each send has a new number.
- The server calls the bridge at its **public** address, so the host must be able to reach its own public name, and the address must be `https`. A push from a plain-HTTP install is refused (the same rule as for sending a referral).
- The bridge keeps a small record of each referral in the volume `bridge_data`. It survives a restart. A record is deleted `BRIDGE_KEEP_DAYS` days after its referral closes.
- Before it pushes an order a second time, the page asks. A second push stores the order anew and closes the first one (`cancelled` and `revoked`). If the bridge answered 502 because the FHIR server was very slow (more than 30 seconds), the first one may have been stored all the same and stays open.
- Who has `BRIDGE_TOKEN` can add referrals to the FHIR server without the shared token, up to 25 MB each. Give it only to those who should.
- **The dentist answers** on the page: **Receiving practice**, open the referral, **Accept referral**. The bridge makes the 360X answer, and the referral's Task becomes `accepted`. The answer waits at `/360x/outbox/<referral number>` until the practice collects it. That stands for the practice's secure mailbox. It has clinical content, and is deleted with the bridge's record of the referral. If two practices use the same referral number, the bridge refuses to guess: the referral can not be opened on the page, and the answer can not be collected.
- The bridge takes ZIP packages and C-CDA documents. The JSON form that it took before (`ODE_ADAPTER_IHE_CODEC=json-envelope`) is refused since its answers are real packages.
- Who has `BRIDGE_TOKEN` can also read every answer that waits there. So it is for test data only.
- The push is HTTPS with a shared token. That step is not 360X, which uses Direct secure email.

## 10. Day to day and updating

Useful commands, from `deploy/`:

| Command | What it does |
|---|---|
| `docker compose ps` | status |
| `docker compose logs -f facade` | follow logs (also `hapi`, `caddy`) |
| `docker compose down` | stop; data stays in the volumes |
| `docker compose down -v` | stop **and delete** the database, the facade's key and data, and Caddy's certificate |

### Updating

For a server that teams use, follow [`UPDATE_LIVE_SERVER.md`](../docs/setup-and-operations/UPDATE_LIVE_SERVER.md): it starts with a backup. In short, the same way for every release, whatever changed:

```bash
git pull
```

```bash
docker compose build facade bridge
```

```bash
docker compose up -d
```

If `deploy/Caddyfile` changed in the pull, also recreate Caddy:

```bash
docker compose up -d --force-recreate caddy
```

```bash
docker compose ps
```

The facade should be `healthy`. Then re-run any loaders from section 8 whose pin changed, and the checks in section 6.

- **When `deploy/Caddyfile` changes, recreate Caddy.** `git pull` replaces the file, but the container keeps the old copy mounted, so a reload re-reads the old file and new routes keep returning 401 or 404 until Caddy is recreated. Only Caddy restarts; the certificate stays in the `caddy_data` volume and HAPI and the database are untouched. Releases that added routes (patient-app base, Provider Access, payer stub, HIE seat, EOBs) all needed this.
- **A `.env` from before the practice's records existed** works as it is. To switch them on, add `EHR_DB_PASSWORD`, run `docker compose up -d`, then the loader. For the 360X bridge, also add `BRIDGE_TOKEN` and register it (section 9), and recreate Caddy: its file has a new route.
- **Keep the `facade_data` volume.** The facade creates its own signing key there on first use (`keys/server-key.json`); losing the volume changes the key testers have registered. It also holds the facade's stored data, receipts and the delivery log.
- A change to `PUBLIC_BASE_URL` recreates HAPI.
- If the facade is down, only `/ode`, `/hie`, `/arex`, `/viewer`, the payer, patient-access, patient-data and provider-access paths and `/fhir/ExplanationOfBenefit` return 502. The rest of `/fhir` keeps working, and `/fhir/metadata` falls back to HAPI's own statement.

## 11. The access token (interim)

The shared token is a stopgap until a real design (SMART backend services) replaces it.

- **What it does:** Caddy rejects with `401` any request that lacks `Authorization: Bearer <API_TOKEN>`, except the open routes in the table at the top. The facade checks the token again on `/ode/**`, `/hie/**` and the payer, patient-access, patient-data, provider-access and EOB paths.
- **Where it lives:** `deploy/.env` on the host only. Never commit it or paste it into chat or an issue.
- **Rotating it:** put a new value in `.env`, run `docker compose up -d`, and give the new token to your testers. Caddy and the facade restart; HAPI and the database keep their data. The old token stops working at once.
- **Limits:** everyone shares one secret; there are no scopes, no per-user audit and no expiry. A leak gives full read and write access. The match is case-sensitive: the header must say `Bearer` exactly.

## 12. If something goes wrong

| Symptom | Likely cause and what to do |
|---|---|
| `docker compose build` fails with `429 Too Many Requests` from `registry-1.docker.io` | Docker Hub's rate limit. Set `MAVEN_IMAGE` and `JRE_IMAGE` (and `HAPI_IMAGE`, `POSTGRES_IMAGE`, `CADDY_IMAGE`) to a mirror in `.env`, for example `mirror.gcr.io/library/maven:3.9-eclipse-temurin-21` and `mirror.gcr.io/library/eclipse-temurin:21-jre` |
| The build or a seed call fails with `PKIX path building failed` / `unable to find valid certification path` | The network intercepts TLS with a certificate the container does not trust. Use an unintercepted network. Do not turn off certificate checking |
| `Bind for 0.0.0.0:80 failed: port is already allocated` | Something else holds the port. Set `HTTP_PORT` / `HTTPS_PORT` in `.env` and keep `PUBLIC_BASE_URL` consistent |
| `docker compose` says `required variable ... is missing a value` | `POSTGRES_PASSWORD` or `API_TOKEN` is not set in `.env` |
| Times out from outside but works on the host | The host firewall or the provider's network rules. Some cloud images ship restrictive firewall rules; check ports 80 and 443 |
| Certificate errors | The name does not resolve to the host's IP yet, or port 80 is blocked (Caddy needs it to validate) |
| A new route returns 401 or 404 after an update (`/viewer/`, `/hie/...`, `/payer/...`, `/provider-access/...`, `/arex/jwks.json`) | Caddy still has the old Caddyfile: `docker compose up -d --force-recreate caddy` |
| `facade` shows `unhealthy` | Rebuild and restart: `docker compose build facade && docker compose up -d`; then `docker compose logs facade` |
| `/ode/*`, `/arex/*` or another facade path returns 502 | The facade is down; `docker compose logs facade`. `/fhir` keeps working |
| A seed call returns 502 with a fetch error | The facade container cannot reach `raw.githubusercontent.com`, or the pinned commit does not exist there |
| A tester gets 502 on a receive endpoint | Read the reply's `"error"` text and `docker compose logs --since 30m -t hapi`. `docker-compose.yml` declares this server's own addresses as local and accepts references to other servers, so `HAPI-0507 ... external reference` means the running `hapi` container lacks those settings: `docker compose up -d` |
| `GET /fhir/metadata` shows HAPI's own statement, not the OHIA one | The facade is down (Caddy falls back on purpose), or Caddy was not recreated after a Caddyfile change |
| `docker compose logs hapi` shows startup errors | HAPI's own messages; the first start is slower than later ones |

## What has been tested

- The Compose file refuses to start without `POSTGRES_PASSWORD` or `API_TOKEN`.
- On x86_64, from a clean clone, all four containers start, `hapi-db` and `facade` reach `healthy`, and the token and routing checks in section 6 for `/fhir`, `/ode`, `/arex` and `/viewer` return the codes shown.
- The facade image builds from source on arm64 (Ubuntu); the x86_64 build was only run with the jar built outside the container; certificates for a real hostname (Let's Encrypt, including `sslip.io`) were issued on a live host.
- Substituting `MAVEN_IMAGE` and `JRE_IMAGE` gets the build past Docker Hub rate limits.

## Not yet verified

- The newer Caddy routes (`/hie`, `/payer/*`, `/cds-services`, `/provider-access`, `/patient-access`, the EOB route) have not been run through a real Caddy in this documentation pass; the table in section 6 is the check to run after install.
- Browser CORS behavior from a real page, load, and concurrency.
- The facade's own unit and end-to-end tests: run `mvn test` in `facade/` (section "Build and test" of [`../facade/README.md`](../facade/README.md)).
