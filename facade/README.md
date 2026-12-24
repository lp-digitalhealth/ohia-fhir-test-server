# OHIA facade (Java)

A Java service that runs **beside** HAPI in the OHIA FHIR test server. HAPI stores FHIR resources; the facade adds the behavior HAPI does not have: it sends and receives referrals, serves ARex image content, plays the dental plan (prior authorization, Provider Access, patient-app data), runs the HIE seat for UC03, judges what testers send, and serves the `/viewer/` page.

For developers working on the service. To install and run the whole server, see [`../deploy/README.md`](../deploy/README.md). To see what it does from a browser, see [`../docs/setup-and-operations/TOUR_OF_THE_PAGE.md`](../docs/setup-and-operations/TOUR_OF_THE_PAGE.md).

- Java 21, Spring Boot 3.5, Jackson for JSON, Nimbus for JWTs.
- Caddy routes `/ode/*`, `/hie/*`, `/arex/*`, `/viewer/*`, `/payer/*`, `/cds-services*`, `/patient-access/fhir*`, `/patient-data/fhir*`, `/provider-access/fhir*`, `/fhir/ExplanationOfBenefit*` and `GET`/`HEAD /fhir/metadata` here. The rest of `/fhir` never passes through it, so a facade problem cannot break or open the FHIR API (the full route table is in the install guide).
- Data stores are plain files on the `facade_data` volume (`FACADE_DATA_DIR`). Nothing is stored in a database of its own.
- How the core was built, step by step: [`../docs/setup-and-operations/FACADE_BUILD_GUIDE.md`](../docs/setup-and-operations/FACADE_BUILD_GUIDE.md). How a tester retrieves images: [`../docs/using-the-reference-server/AREX_RETRIEVAL_GUIDE.md`](../docs/using-the-reference-server/AREX_RETRIEVAL_GUIDE.md). End-to-end runs against real HAPI: [`e2e/README.md`](e2e/README.md).

## Build and test

```bash
cd facade
```

```bash
mvn test
```

Unit and in-process tests; no network or Docker needed.

```bash
mvn package
```

This builds `target/ohia-facade-0.1.0.jar`. With Docker, as Compose does it: `docker compose build facade` from `deploy/`. Run the end-to-end checks in [`e2e/README.md`](e2e/README.md) after any change to sending, receiving or ARex.

Remember that `mvn test` does not rebuild the jar, and `mvn clean` deletes it.

## Configuration

All settings are in [`src/main/resources/application.yml`](src/main/resources/application.yml), each with an environment-variable override where one exists (the exception is `facade.arex.scope`, whose default is in `ArexClient`). `docker-compose.yml` passes only `FACADE_HAPI_BASE_URL`, `FACADE_PUBLIC_BASE_URL` and `API_TOKEN` to the container; add others under the facade's `environment:` if you need them.

| Variable | Meaning |
|---|---|
| `API_TOKEN` | the shared bearer token; empty means every protected path is refused (fails closed) |
| `FACADE_HAPI_BASE_URL` | where HAPI is (default `http://hapi:8080/fhir`) |
| `FACADE_PUBLIC_BASE_URL` | the public base, no path; used in ARex image URLs and receipt links |
| `FACADE_DATA_DIR` | the data volume (default `/data`) |
| `FACADE_CLIENTS_FILE` | the tester registry (default `/config/clients.json`); re-read when it changes |
| `FACADE_MANIFEST_TTL_DAYS` | life of a sent ARex manifest (default 30) |
| `FACADE_CLIENT_ID`, `FACADE_CLIENT_KEY_FILE`, `FACADE_CLIENT_ORG`, `FACADE_CLIENT_AD_TYPE` | how this server behaves when it pulls from a sender's ARex server: client id, own key file (created on first use under `FACADE_DATA_DIR/keys`), the organization it plays, the `authorization_details` type |
| `FACADE_UC07_RECEIVER_ORG`, `FACADE_HIE_DENTAL_RECEIVER_ORG` | the organizations this server plays as UC07 and UC03 receiver |
| `FACADE_AREX_SCOPE` | scope requested when pulling (default `system/List.r system/DocumentReference.r system/Provenance.r system/Binary.r`) |
| `FACADE_*_DATA_REF`, `FACADE_*_DATA_BASE_URL` | the pinned commit and raw file host of each data source (see "Data pins") |

`facade.send.allow-http` and `facade.send.allow-private-targets` exist for automated tests only. Leave both `false`.

### Data pins

Each source of test data is read from the `ohia-test-data` repository at a pinned commit (never a branch), so the data cannot change underneath a running server. Bump a pin deliberately; the tests carry copies of the data.

| Config key | Feeds |
|---|---|
| `facade.seed.data-ref`, `facade.seed.package-path` | UC07 interaction-1 package (`POST /ode/admin/seed`) |
| `facade.use-cases.uc04a.data-ref` | UC04a interaction-1 package (`seed?useCase=uc04a`) |
| `facade.eob.data-ref` | the five oral EOBs |
| `facade.patient-access.data-ref` | the patient-app base data |
| `facade.patient-data.data-ref` | the commit of the two US Core patient charts (`FACADE_PATIENT_DATA_REF`) |
| `facade.provider-access.data-ref` | the Provider Access base data |
| `facade.interactions.data-ref` | UC05 (sleep apnea), all four interactions; UC08 (oral evaluation before kidney transplant), interactions 2 to 6 |
| `facade.story.data-ref` | UC03 replay, UC03 HIE sample, UC03 practice record |
| `facade.payer.data-ref` | DTR questionnaires, prior-authorization samples and their documents |
| `facade.outcome.data-ref` | the closed-referral sample |
| `facade.practice-record.data-ref` | the treating practice's UC07 visit record (fetched on first use) |

## Who may call what

| Caller | How it authenticates | Used for |
|---|---|---|
| Organizer or tester with the shared token | `Authorization: Bearer <API_TOKEN>`, checked by Caddy and again by the facade (`OdeTokenFilter`, `PayerTokenFilter`, `PatientAccessTokenFilter`, `ProviderAccessTokenFilter`) | everything below except the open and ARex rows |
| Registered tester pulling images | a SMART Backend Services access token from `/arex/auth/token`; the shared token is not accepted on `/arex` | the ARex content endpoints |
| Anyone | none | discovery and capability statements, `/viewer/`, `/arex/jwks.json` |

## Endpoint reference

"Token" means the shared token. Paths are relative to the server root.

### Health, identity, discovery

| Endpoint | Auth | What |
|---|---|---|
| `GET /internal/health` | none (not routed by Caddy) | container health probe |
| `GET /ode/health` | token | health through the front door |
| `GET /ode/identity` | token | our client id, signing algorithm (RS384) and the address of our public key |
| `GET /arex/jwks.json` | open | our public key |
| `GET /fhir/metadata` | open | the facade's CapabilityStatement (what the server is going for and what is implemented); Caddy falls back to HAPI's own if the facade is down. Source: `src/main/resources/capability/capability-statement.json` |
| `GET /viewer/` | open | the static page; it asks for the token |
| `GET /ode/clients` | token | registered testers (never their keys) |

### Loading data (organizer)

All `POST`, token. Each checks the whole set first and changes nothing if anything is wrong; each is idempotent.

| Endpoint | What it loads |
|---|---|
| `/ode/admin/seed[?useCase=uc07\|uc04a]` | the pinned interaction-1 package into HAPI and the facade's own stored copy; verifies each ARex image digest first (UC07 is the default) |
| `/ode/admin/seed-eob` | the five oral claims-sharing EOBs |
| `/ode/admin/seed-patient-access` | the patient-app base data (nine files) |
| `/ode/admin/seed-patient-data` | the two US Core patient charts (two Bundles) |
| `/ode/admin/seed-provider-access` | the Provider Access Bundle |
| `/ode/admin/seed-story/uc03` | the five cumulative UC03 Bundles |
| `/ode/admin/seed-interactions/uc05` | the four UC05 interactions, in story order; Subscriptions are stored switched off |
| `/ode/admin/seed-interactions/uc08` | UC08 interactions 2 to 6, in the same way |
| `/ode/admin/seed-ehr?useCase=uc08` | the kidney practice's own records, ten tables in PostgreSQL schema `ehr` (migrations in `src/main/resources/ehr-db`) |
| `/ode/admin/load-sample?useCase=uc07\|uc04a` | files this server's own copy of the referral as a received one (seeds first if needed); `&interaction=4` (UC07 only) files the closed-referral sample |
| `/ode/admin/load-sample-pa[?plan=dentaquest\|ctdhp]` | a sample prior-authorization request for a plan, with its documents |
| `/ode/admin/route-sample?useCase=uc03` | sends this server's UC03 referral through its own HIE seat |
| `GET /ode/package[?useCase=]`, `GET /ode/package/bundle[?useCase=]` | what is seeded, and the package from the stored copy |

### Sending a referral (UC07, UC04a)

| Endpoint | Auth | What |
|---|---|---|
| `POST /ode/send` | token | send the referral to a registered tester: one transaction Bundle POSTed to the tester's FHIR base. Body `{"clientId", "targetBaseUrl", "useCase"?, "targetBearerToken"?}` (UC07 if no use case) |
| `POST /ode/send/preview?useCase=` | token | build the referral as it would be sent, send and record nothing; answers with structural checks and the Bundle |
| `POST /ode/send/preview/results.csv?useCase=` | token | the same checks as CSV |
| `GET /ode/sends`, `GET /ode/sends/{id}` | token | delivery log |
| `GET /ode/package/images/{useCase}/{entryId}`, `GET /ode/sends/{sendId}/images/{entryId}` | token | images of the package, or of a past send, for the page's viewer |
| `GET /ode/manifests/{id}`, `POST /ode/manifests/{id}/retract` | token | inspect, or withdraw, a sent ARex manifest |

### A medical practice without FHIR: 360X (UC08)

The practice's records are in PostgreSQL, schema `ehr`. The package `org.ohia.facade.ehr` builds the message from those tables only (`ReferralRequest360x`, `XdmPackage`) and pushes it (`EhrPushService`).

| Endpoint | Auth | What |
|---|---|---|
| `GET /ode/ehr/referrals`, `GET /ode/ehr/referrals/{id}` | token | the worklist, and one order with its records |
| `POST /ode/ehr/referrals/{id}/preview` | token | the message as it would be sent; sends and records nothing |
| `POST /ode/ehr/referrals/{id}/push` | token | send the XDM package to this server's bridge, or to the registered one in the body `{"clientId", "targetUrl", "bearerToken"?}` |
| `GET /ode/ehr/referrals/{id}/messages`, `GET /ode/ehr/bridge` | token | what was sent and answered; the bridge in the settings (`facade.ehr.bridge`) |

`facade.ehr.time-zone` (default `America/New_York`) is the practice's time zone, for the times in its document. `src/test/resources/uc08-kidney/01-request-coded` is a copy of the reference message in `ohia-test-data`; refresh it when that changes.

### Receiving a referral

| Endpoint | Auth | What |
|---|---|---|
| `POST /ode/receive/{uc07\|uc04a\|uc03}[?wait=true]` | token | store a referral Bundle in HAPI and answer at once with HAPI's `transaction-response` (or an `OperationOutcome`); then pull the manifest's images from the sender with ARex and record a receipt. `Link` and `X-Receipt-Id` headers say where. `?wait=true` waits and answers with the receipt as plain JSON |
| `GET /ode/receipts[?useCase=&limit=]`, `GET /ode/receipts/{id}` | token | receipts; `state` is `pending` until the pull ends |
| `GET /ode/receipts/{id}/payload` | token | the Bundle exactly as posted |
| `GET /ode/receipts/{id}/images/{fileKey}`, `.../attachments/{fileKey}` | token | pulled images, and any other attachment |
| `GET /ode/payer/notifications[?referralId=&limit=]` | token | provider-to-payer notices found in received referrals |

### ARex content server

| Endpoint | Auth | What |
|---|---|---|
| `GET /arex/.well-known/smart-configuration` | open | SMART discovery |
| `POST /arex/auth/token` | registered tester | `client_credentials` with a signed `private_key_jwt` assertion, scoped to one manifest |
| `GET /arex/List/{id}`, `GET /arex/List?arex-manifest-transaction-identifier=` | tester with a token | the manifest |
| `GET /arex/Binary/{id}` | tester with a token | a content object (native octets or FHIR `Binary`; `Range` supported) |

### HIE seat and UC03 sender

| Endpoint | Auth | What |
|---|---|---|
| `POST /hie/connie/fhir` | token | takes a referral Bundle, records custody and passes it on unchanged, to this server's own receiving side or to a registered tester |
| `GET /ode/hie/routes[?receiptId=&limit=]` | token | the custody log |
| `GET /ode/hie/sample[?step=]` | token | the UC03 message this server sends |
| `POST /ode/send/uc03` | token | `{via, to, targetBearerToken, step}`: send this server's UC03 referral through its own seat, or to a partner's exchange |

### Payer stub: prior authorization (UC07 interaction 2, UC03)

A fixed-answer stub: it approves every well-formed request in full, at once.

| Endpoint | Auth | What |
|---|---|---|
| `GET /cds-services` | open | CDS Hooks discovery |
| `POST /cds-services/{id}` | token | `order-sign` hook: a card and a coverage-information system action for a covered order (DentaQuest `dentaquest-d3320-d2950-d2740-pa-check`, Connecticut `ctdhp-d4341-pa-check`); no card otherwise |
| `GET /payer/fhir/metadata` | open | the stub's capability statement, which says what is not implemented |
| `GET /payer/fhir/Questionnaire/{id}`, `GET /payer/fhir/Questionnaire?url=`, `POST /payer/fhir/Questionnaire/$questionnaire-package` | token | DTR |
| `POST /payer/fhir/Claim/$submit` | token | PAS: a Bundle with the `Claim`; the answer's first entry is the `ClaimResponse`; header `X-Prior-Authorization-Record` names the plan's record |
| `POST /payer/benecare/fhir/Claim/$submit`, `POST /payer/gainwell/fhir/Claim/$submit` | token | UC03's two Connecticut parties: BeneCare assigns and hands over, Gainwell approves. A tester registered for `uc03` as `Organization/org-gainwell` replaces this server's Gainwell |
| `GET /ode/payer/assignments`, `GET /ode/payer/plans` | token | BeneCare's log; the two stand-in plans (DentaQuest for UC07, Connecticut HUSKY dental for UC03) |
| `GET /ode/payer/prior-authorizations[?memberId=]`, `/{id}`, `/{id}/request`, `/{id}/response`, `/{id}/documents/{key}` | token | the plan's records |
| `GET /ode/practice/uc07/record`, `GET /ode/practice/uc03/record` | token | the treating practice's own record of the visit (eligibility, consent, claims), for the page |

### Provider Access base

`/provider-access/fhir`: this server plays the plan, and a practice reads the plan's record of members on its attribution list. `Group`, `Patient`, `Coverage`, `Organization`, `Practitioner` and `ExplanationOfBenefit`; read and search only.

| Endpoint | Auth | What |
|---|---|---|
| `GET /provider-access/fhir/metadata` | open | capability statement |
| `GET /provider-access/fhir/{type}`, `GET /provider-access/fhir/{type}/{id}` | token plus `X-Requesting-Provider-NPI: <10-digit NPI>` | search and read. A practice sees only its own lists, their members, coverage and claims; anything else is 404; no NPI header is 403. Nothing yet proves the caller is that practice (`ProviderAccessRules`) |

Find a member with `Group?identifier=http://hl7.org/fhir/sid/us-npi|<NPI>`, then `Patient?identifier=`, `Coverage?beneficiary=`, `ExplanationOfBenefit?patient=`. Loading refuses the whole Bundle if any resource carries an amount, a claim does not declare a Basis (non-financial) profile, there is no attribution `Group` with an NPI and a member, or a reference leaves the set.

### Patient-app base

`/patient-access/fhir`: the payer's CARIN Blue Button 2.2.0 view of the UC07 member, for patient-facing apps. `Patient`, `Coverage`, `Organization`, `Practitioner` and `ExplanationOfBenefit`; read (`GET /{type}/{id}`) and search (`GET /{type}`) only; nothing can be written.

| Endpoint | Auth | What |
|---|---|---|
| `GET /patient-access/fhir/metadata` | open | capability statement (`src/main/resources/capability/patient-access-capability-statement.json`), including what is not implemented |
| `GET /patient-access/fhir/{type}`, `GET /patient-access/fhir/{type}/{id}` | token | search and read. `OPTIONS` preflights are open and browser apps are allowed from any origin |

- Find the member: `Patient?identifier=<system>|<value>` (payer member ID or Medicaid beneficiary ID), then `Coverage?beneficiary=`, `ExplanationOfBenefit?patient=`.
- Search parameters: the Blue Button set (EOB: `_id, patient, _lastUpdated, type, identifier, service-date, service-start-date, billable-period-start`; other types `_id, _lastUpdated`) plus `identifier` on all five types, `status`, and Coverage `beneficiary`/`patient`. Dates take `eq, gt, ge, lt, le`. A comma is OR, a repeat is AND. `_count` is 0 to 100; `_format` accepts JSON only. Anything else is a 400 `OperationOutcome`, never a silent empty result.
- Until the data is loaded, a read is 404 and a search is an empty Bundle that says nothing is loaded.

### Patient-data base

`/patient-data/fhir`: two complete US Core 6.1.0 patient charts (Joe Castle, Sarah Okonkwo) for the data side of (g)(10) testing. Read and search only; the same shared token as the other bases (SMART is not built). Code: `patientdata/` (store, seed, search table) and `web/PatientDataController`; the capability statement is generated from the search table, so it cannot list a parameter that is not honoured. The charts come from `g10-patient-api` in the data repository at a pinned commit, loaded by `POST /ode/admin/seed-patient-data`. The seed refuses a set with a duplicate id, a dangling reference, a type that is not served or a resource that names no profile, and leaves the previous set in place. API: `docs/using-the-reference-server/API_REFERENCE.md`, section 7a.

### Oral claims-sharing EOBs

| Endpoint | Auth | What |
|---|---|---|
| `GET /fhir/ExplanationOfBenefit/{id}`, `GET /fhir/ExplanationOfBenefit?patient=&identifier=&status=&_id=&_count=` | token | read and search the five oral claims-sharing EOBs (UC02a, UC02b, UC03, and two of UC04a). `POST`, `PUT` and `DELETE` are 405 |

These are served by the facade, not HAPI (Caddy sends the path here; `OPTIONS` still goes to HAPI). They declare no profile. Search by `patient` (a reference, bare id or full URL), `identifier` (`system|value`, `|value`, `system|` or `value`), `status`, `_id`, `_count` (0 to 100); any other parameter is a 400. The checks at load time (an `ExplanationOfBenefit`, a safe id, the profile declared, claim type `oral`, a `Patient/<id>` reference, no duplicate id) are consistency checks, not profile validation; no published implementation guide defines this profile and the facade publishes no StructureDefinition. The Patient, Organization and other resources the EOBs reference are not served here.

### UC03 replay

| Endpoint | Auth | What |
|---|---|---|
| `GET /ode/story/uc03` | token | what is loaded |
| `GET /ode/story/uc03/steps/{n}` | token | the cumulative Bundle as of step `n` |

The page's Physician and Family workspaces draw from these and are labelled a replay, not a live exchange. Nothing here is written to HAPI.

### Test suites

Structural checks only (no profile validation); running a suite changes nothing, it reads what was recorded.

| Endpoint | Auth | What |
|---|---|---|
| `GET /ode/tests/catalog` | token | both suites as lists of tests |
| `GET /ode/tests/{receiving\|sending}`, `GET /ode/tests/{receiving\|sending}/{id}` | token | recent sessions, and one session judged test by test |
| `GET /ode/tests/{suite}/{id}/results.csv`, `GET /ode/tests/results.csv?suite=` | token | the same as CSV |

## Behavior worth knowing

### What each send does

Every send is a separate referral. The facade takes **its own stored copy** of the seeded package (not a read-back from HAPI, which other use cases and partners also write to), makes a copy for this send, and posts it:

- The interaction resources (referral, task, imaging, notes, communication, provenance, ARex manifest and entries) get new ids ending in a short send id, and the referral id gets the send id appended. The stable resources (organizations, practitioners, patient, coverage, and so on) keep their authored ids.
- ARex content URLs are rewritten to this server (`<PUBLIC_BASE_URL>/arex/Binary/<opaque id>`), and the manifest gets a fresh expiry (default 30 days).
- The manifest is published for **one** registered tester only. Its requesting organization must be an Organization in the package, or the send is refused.
- The target must be on that tester's allow-list **and** resolve to a public address (loopback, private, link-local and similar ranges are refused). Redirects are not followed.
- A tester's own bearer token is used once and never stored or logged.

### ARex rules it enforces

From the ARex v0.2.0 draft (statement ids in brackets).

- Token request needs a signed client assertion: RS384 or ES384 only, issuer = subject = registered client id, audience = the token URL, expiry at most 5 minutes ahead, one-time `jti` [arex-19]. Every failure gives the same `invalid_client`.
- The grant is scoped to one manifest through RFC 9396 `authorization_details`. The `type` value `arex-manifest` is this server's own choice; the spec does not name one.
- The registered organization must match the manifest's requesting organization, at issue and on every retrieval [arex-25].
- No token or a bad token: 401. A valid token that is not entitled (other manifest, other organization, expired, retracted): **404, never 403** [arex-60].
- After the manifest's expiry or retraction, retrieval is refused whatever the token says [arex-26, arex-14, arex-15].
- A token opens only its own manifest and that manifest's content [arex-23]. The access token lasts 300 seconds.
- Each object's digest is checked against the published SHA-256 before it is served.

### Receiving and pulling images

The facade stores the Bundle as received, answers immediately, then does discovery, token and download against the sender's ARex server in the background, saving only files whose size and SHA-256 match the manifest. Report-first: a gap the spec leaves open is a named finding; a retracted manifest or refused token stops the pull. A payload may carry several ARex manifests; each is pulled with its own token. References to the requesting organization and to the manifest a Provenance targets are compared by type and id, so relative and absolute forms match. Non-image files are offered as downloads on the page. Full detail for senders: [`../docs/using-the-reference-server/UC04A_SENDING_GUIDE.md`](../docs/using-the-reference-server/UC04A_SENDING_GUIDE.md).

### Registering a tester

Copy `config/clients.example.json` to `config/clients.json` (git-ignored) and add the tester's `clientId`, the `requestingOrganization` they play (for UC07: `Organization/org-restorative-dental-tx`), `allowedTargetPrefixes` (https URLs), and their public key as a JWK set. A tester that plays a different organization in another use case needs `organizationsByUseCase` (see the example file). The file is re-read when it changes; a malformed file is refused as a whole. The full procedure is in [`../docs/setup-and-operations/ONBOARDING_TESTERS.md`](../docs/setup-and-operations/ONBOARDING_TESTERS.md).

### The page

`/viewer/` has seven workspaces (Developer, Referring practice, Receiving practice, Dental plan, Physician, Family, Story). Every value from a payload is inserted as text, resources are indexed in maps with no prototype, images show inline only if the bytes really are JPEG or PNG, and the page sets strict browser protections (`ViewerSecurityFilter`). Browser checks live in `e2e/` (`viewer_check.js`, `roles_check.js`, `ui_check.js`, `suite_check.js`, `referring_check.js`, `hie_check.js`, `uc03_pa_check.js`, `story_check.js`, `attachments_check.js`, `first_run_check.js`, `uc04a_check.js`). The tour: [`../docs/setup-and-operations/TOUR_OF_THE_PAGE.md`](../docs/setup-and-operations/TOUR_OF_THE_PAGE.md).

## Known limits

- Received payloads and the data this server sends from share one HAPI. A tester who sends the sample referral under the same resource ids overwrites our copy of it. Use the load endpoints (or the page's Load buttons) to restore it.
- Access tokens and replay records are in memory, so a restart ends outstanding ARex tokens. Everything else is files on the data volume.
- DNS rebinding between the address check and the connection is not closed; the per-tester allow-list is the main control.
- Checks are structural. No FHIR profile validation is done, and the HL7 validator has not been run on the served data.
- Not implemented: ARex manifest signature verification and download resume; the PDex bulk export, member opt-out and SMART Backend Services on the Provider Access base; SMART login, `vread`, `_include`/`_revinclude`, paging beyond `_count`, guardian access and writes on the patient-app base; any write on the EOB path. The relevant capability statements say so.
- Sending covers UC07 and UC04a interaction 1 and the UC03 messages that travel through the HIE seat. The UC07 interaction-2 (prior authorization) side is played by the payer stub, and the interaction-4 closed referral exists as a loaded sample, not as a sent exchange.
- Sample images: the UC07 radiographs are real, watermarked sample radiographs; the two UC04a intraoral photos are still placeholders. The ARex Provenance signature in the data is a placeholder.
