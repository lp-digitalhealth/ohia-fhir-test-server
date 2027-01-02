# API reference: every route a caller can reach

This is the complete list of HTTP routes the deployed server exposes through its front door (Caddy). It is for connectathon participants and integrators who need to know exactly what to call, which credential it needs, and what comes back. For a first working call, start with [CONNECTING.md](CONNECTING.md).

The server holds **synthetic test data only**. Which data is loaded depends on what the organizer has loaded; a few routes say "not loaded yet" until then.

Derived from `deploy/Caddyfile`, the controllers under `facade/src/main/java/org/ohia/facade`, the capability statements in `facade/src/main/resources/capability`, and `application.yml`. The server's own `GET /fhir/metadata` is the machine-readable version of the FHIR part.

## Conventions

In every example, `<server-host>` is the address the organizer gave you. All routes are `https` and start at the server root, **not** at `/fhir`.

```bash
export OHIA_BASE="https://<server-host>"       # server root, no /fhir, no trailing slash
export OHIA_TOKEN="<token from the organizer>"
```

### Who may call what

| Auth | What you send | Used by |
|---|---|---|
| **Open** | nothing | discovery documents, capability statements, ARex discovery and public key, the static viewer page |
| **Shared token** | `Authorization: Bearer <token>` (capital `B`, one value shared by all testers) | `/fhir`, `/ode/*`, `/hie/*`, `/payer/*`, `/cds-services/*`, `/provider-access/fhir`, `/patient-access/fhir`, `/patient-data/fhir` |
| **ARex token** | `Authorization: Bearer <access token>` obtained from `/arex/auth/token` with a signed client assertion | `/arex/List`, `/arex/Binary` only |
| **Organizer only** | the shared token, but **not for participants** | `/ode/admin/*`, `/ode/send*`, `/ode/sends*`, `/ode/manifests*`, `/ode/clients`, `/ode/package*` and the other organizer rows marked below |

"Organizer only" is a convention, not a second lock: every `/ode/*` route is protected by the same shared token, so a participant's token would technically work. These routes load data, send referrals to other testers, or retract manifests. Do not call them unless the organizer asks you to.

### Errors you will see everywhere

| Status | Meaning | Body |
|---|---|---|
| `401` | No token, a wrong token, or `bearer` in lowercase. Response has `WWW-Authenticate: Bearer`. | `OperationOutcome` on FHIR paths; plain text on `/ode/*` and `/hie/*` |
| `404` | Not found. On `/arex`, `/provider-access/fhir` also "exists but not yours" (by design). | `OperationOutcome` (FHIR/ARex paths) |
| `405` | A write to a read-only base (`/patient-access/fhir`, `/patient-data/fhir`, `/provider-access/fhir`, `/fhir/ExplanationOfBenefit`). | |
| `413` | Body over the limit on receive and HIE routes (10 MB). Payer routes cap bodies at 5 MB and answer `400` instead. | `OperationOutcome` |
| `415` | Wrong `Content-Type` (receive and HIE need `application/json` or `application/fhir+json`; the ARex token endpoint needs `application/x-www-form-urlencoded`). | |
| `422` | The facade understood the request but the payload is unusable (not a transaction Bundle, unknown use case...). | `OperationOutcome` or `{"error": "..."}` |
| `502` | The server could not complete a hop: HAPI refused your Bundle, or a downstream party refused or was unreachable. | same |

Facade routes under `/ode` report errors as `{"error": "<message>"}`, with `upstreamStatus` when a downstream status is known. Routes that speak FHIR report an `OperationOutcome`.

---

## 1. FHIR store: `/fhir`

HAPI FHIR R4 (4.0.1) with a PostgreSQL store, behind the shared token. This is the one base where you create and change data. **The server is shared**: everyone with the token can read and change everyone's data.

| Method and path | Auth | What it does |
|---|---|---|
| `GET /fhir/metadata` (also `HEAD`) | **Open** | The CapabilityStatement. Served by the facade (a draft statement of the capability this test server is going for; `rest.documentation` says what is implemented today). If the facade is down, HAPI's own statement is returned instead. |
| `GET /fhir/{Type}/{id}` | Shared token | Read. |
| `GET /fhir/{Type}?...` | Shared token | Search. |
| `POST /fhir/{Type}` | Shared token | Create. |
| `PUT /fhir/{Type}/{id}` | Shared token | Create or update with your own id. |
| `POST /fhir` | Shared token | A transaction Bundle. It is stored; it does **not** start an ARex image pull (only `/ode/receive` does that). |
| `OPTIONS /fhir/...` | Open | CORS preflight, passed to HAPI. |

Resource types the capability statement advertises with read, create, update and search: `Communication`, `Condition`, `Coverage`, `DiagnosticReport`, `DocumentReference`, `Encounter`, `Endpoint`, `ImagingStudy`, `InsurancePlan`, `List`, `Location`, `MedicationStatement`, `Observation`, `Organization`, `Patient`, `Practitioner`, `PractitionerRole`, `Procedure`, `Provenance`, `RelatedPerson`, `ServiceRequest`, `Subscription`, `Task`.

Notes:

- **No profile validation.** Resources are stored as sent. There is no ODE validation feedback yet.
- **`Subscription`**: HAPI 8.12 refuses a `Subscription` without the `backport-filter-criteria` extension (`HAPI-0011`).
- Send `Content-Type: application/fhir+json` on writes and `Accept: application/fhir+json` on reads.
- Request bodies up to 100 MB pass the front door.

### Oral `ExplanationOfBenefit` (served by the facade, not HAPI)

Five synthetic oral claims-sharing EOBs (UC02a, UC02b, UC03 and UC04a interaction 5), loaded by the organizer from a pinned commit of the test data. They declare no profile (the guide has none); nothing is validated against one.

| Method and path | Auth | What it does |
|---|---|---|
| `GET /fhir/ExplanationOfBenefit/{id}` | Shared token | Read. `404` if not loaded or unknown. |
| `GET /fhir/ExplanationOfBenefit?...` | Shared token | Search. Parameters: `patient`, `identifier`, `status`, `_id`, `_count` (0 to 100, default 20). Anything else is `400` (`not-supported`), not an empty result. If nothing is loaded the Bundle carries an `information` `OperationOutcome` saying so. |
| `POST`, `PUT`, `DELETE` on this path | Shared token | `405`. |

```bash
curl -s -H "Authorization: Bearer $OHIA_TOKEN" \
  "$OHIA_BASE/fhir/ExplanationOfBenefit?patient=Patient/patient-sarah-okonkwo"
curl -s -H "Authorization: Bearer $OHIA_TOKEN" \
  "$OHIA_BASE/fhir/ExplanationOfBenefit?identifier=urn:ohia:claims-sharing-id%7CCS-2026-UC03-001"
```

If a search says nothing is loaded, ask the organizer to load the EOBs.

---

## 2. Receiving referrals from you

This is where **you send to this server**. The server stores your Bundle in HAPI, then (if the Bundle carries an ARex manifest) calls back to **your** ARex server and pulls the images. Step-by-step: [UC04A_SENDING_GUIDE.md](UC04A_SENDING_GUIDE.md).

| Method and path | Auth | What it does |
|---|---|---|
| `POST /ode/receive/{useCase}` | Shared token | Receive a transaction Bundle. `{useCase}` is `uc04a` or `uc07` (`uc03` is also accepted, but UC03 normally arrives through the HIE seat below). |
| `POST /hie/connie/fhir` (and trailing `/`) | Shared token | The UC03 HIE seat: send a referral Bundle that should travel through the exchange. |
| `GET /ode/receipts` | Shared token | Recent receipts, newest first. Query: `limit` (1 to 100, default 20), `useCase`. |
| `GET /ode/receipts/{id}` | Shared token | One receipt. Check `state` first. |
| `GET /ode/receipts/{id}/payload` | Shared token | Your Bundle exactly as you posted it (`404` for old receipts). |
| `GET /ode/receipts/{id}/images/{fileKey}` | Shared token | A pulled object. Shown inline only if the bytes really are JPEG or PNG; otherwise a download. |
| `GET /ode/receipts/{id}/attachments/{fileKey}` | Shared token | A pulled object of any kind (image, PDF, text, other). The bytes, not the declared type, decide how it is served. |
| `GET /ode/hie/routes` | Shared token | The HIE custody log, newest first. Query: `receiptId`, `limit` (1 to 200, default 50). |
| `GET /ode/payer/notifications` | Shared token | Payer notifications found in received referrals. Query: `referralId`, `limit` (1 to 100, default 50). |
| `GET /viewer/` | Open page | A static page that asks for the shared token and shows receipts, findings and images. It holds no data and no secrets. |

### `POST /ode/receive/{useCase}`

```bash
curl -X POST "$OHIA_BASE/ode/receive/uc04a" \
  -H "Authorization: Bearer $OHIA_TOKEN" \
  -H "Content-Type: application/fhir+json" \
  --data-binary @interaction-01-bundle.json
```

- **Request:** a FHIR `Bundle` of type `transaction` with at least one entry, up to 10 MB, `Content-Type` `application/json` or `application/fhir+json`. Query: `wait=true` (default `false`).
- **Response `200`:** a FHIR `transaction-response` Bundle (HAPI's own). It does not wait for the image callback. Headers: `Link: <$OHIA_BASE/ode/receipts/{id}>; rel="receipt"` and `X-Receipt-Id: {id}`. Then poll `GET /ode/receipts/{id}`.
- **With `?wait=true`:** waits for the pull and answers with the finished receipt as plain JSON (not FHIR). For scripts only.
- **Errors:** `422` not a transaction Bundle or unknown use case (nothing stored); `413` over 10 MB; `502` HAPI refused it (nothing pulled; the `diagnostics` say why); `415` wrong content type; `401`.

**Receipt `state`:** `pending` (callback running), `complete` (finished, successfully or not: read `findings` and `objects`), `failed` (the callback crashed), `interrupted` (the server restarted during it). A failed pull is a result, not an HTTP error. Finding codes are in the [UC04a guide, section 6](UC04A_SENDING_GUIDE.md#6-findings).

**Limits on the pull:** 20 objects, 10 MB per object, 50 MB per receipt; every URL must be `https`, public, and on your ARex base's origin; redirects are never followed.

### `POST /hie/connie/fhir`

- **Request:** a FHIR `Bundle` with entries, up to 10 MB. The seat reads who sent it and who it is for from the Bundle (the referral's `ServiceRequest`, or the `Task` of a records or summary delivery), writes a custody record, and passes the Bundle on **unchanged**.
- **Delivery:** to an organization this server also plays (by default `Organization/org-cornell-scott`, `Organization/org-nemg` and `Organization/org-yale-diabetes`), inside this server; or, for an organization a registered tester plays, to that tester's registered address.
- **Response `200`:** the receiver's `transaction-response` Bundle. Header `X-Route-Id` names the custody record(s).
- **Errors:** `422` the Bundle is not routable (no referral, no recipient, or no registered system plays the recipient); `413`; `502` the receiver refused it or could not be reached (the `OperationOutcome` names the recipient and outcome).

### Receipt fields worth knowing

`id`, `state`, `useCase`, `referralId`, `manifestId`, `accepted`, `hapiEntries`, `sender` (the ARex base we derived), `tokenEndpoint`, `stoppedBecause` (set when the pull stopped early), `steps`, `findings` (code, spec reference, message) and `objects` (per image: `status` such as `saved`, `digest-mismatch`, `size-mismatch`, `refused`, `not-pulled`, `http-<status>`; `viewable`; `kind`).

---

## 3. Sending to you

When **this server sends a referral to your system** (UC07 by default, UC04a also supported), the organizer triggers it. A participant does not call the send routes. What you do is register and then be ready to receive.

### What you give the organizer (once)

| Item | Detail |
|---|---|
| Client id | Letters, digits, `.`, `_`, `-`; up to 64 characters, starting with a letter or digit. |
| Organization you play | `Organization/<id>`, for UC07 `Organization/org-restorative-dental-tx`. If you play a different organization in UC04a, say so (it is stored per use case). |
| Your FHIR base URL(s) | `https://`, public. The server posts the Bundle to this address and **only** to addresses registered for you. Private, loopback and unresolvable addresses are refused. |
| Your public key | A JWK: RSA 2048 bits or more (signs `RS384`) or EC P-384 (signs `ES384`). Never your private key. |
| An access token for your endpoint (optional) | Given to the organizer for the one send; not stored or logged. |

What your endpoint then gets: one `POST <your FHIR base URL>` with `Content-Type: application/fhir+json` and a transaction Bundle of `PUT` entries. Answer with any `2xx` to accept; any other status is recorded as `rejected-by-target` with the start of your response body. The server waits up to 60 seconds.

To fetch the images, use the ARex routes in section 4. A complete walk-through: [AREX_RETRIEVAL_GUIDE.md](AREX_RETRIEVAL_GUIDE.md).

### Organizer-only send routes (not for participants)

| Method and path | What it does |
|---|---|
| `POST /ode/send` | Send the prepared referral to a registered tester. Body `{"clientId", "targetBaseUrl", "targetBearerToken", "useCase"}`. Answers `200` with the delivery record even when the target refuses it (`outcome`: `delivered`, `rejected-by-target`, `unreachable`). `422` unknown client; `403` target not in the client's allowed prefixes or unsafe. |
| `POST /ode/send/preview`, `POST /ode/send/preview/results.csv` | Build and check the referral without sending. Query `useCase`. |
| `POST /ode/send/uc03` | Play the UC03 sender, through this server's HIE seat or a partner's. |
| `GET /ode/sends`, `GET /ode/sends/{sendId}`, `GET /ode/sends/{sendId}/images/{entryId}` | The delivery log and the images a send carried. |
| `GET /ode/manifests/{manifestId}`, `POST /ode/manifests/{manifestId}/retract` | Inspect or retract a sent manifest. Retraction takes effect at once: no token can retrieve it afterwards. |
| `GET /ode/clients` | Registered testers (names, organizations, allowed targets; never keys). |
| `GET /ode/package`, `GET /ode/package/bundle`, `GET /ode/package/images/{useCase}/{entryId}` | The prepared referral packages. |

---

## 4. ARex: image retrieval at `/arex`

ARex is a **draft** specification (v0.2.0). These routes are **not** behind the shared token; they use short-lived tokens issued here. The server implements the draft as it reads it; where the draft is silent (for example the `authorization_details` type) the choices are noted in [AREX_RETRIEVAL_GUIDE.md](AREX_RETRIEVAL_GUIDE.md).

| Method and path | Auth | What it does |
|---|---|---|
| `GET /arex/.well-known/smart-configuration` | **Open** | Discovery: `issuer`, `token_endpoint`, `grant_types_supported` (`client_credentials`), `token_endpoint_auth_methods_supported` (`private_key_jwt`), signing algorithms (`RS384`, `ES384`), `scopes_supported` (`system/Binary.r`, `system/List.rs`), `authorization_details_types_supported` (`arex-manifest`). |
| `GET /arex/jwks.json` | **Open** | This server's own **public** key (`application/jwk-set+json`), for senders who register us before we pull from them. |
| `POST /arex/auth/token` | Signed client assertion | Issue an access token for exactly one manifest. |
| `GET /arex/List/{manifestId}` | ARex token | The manifest, as `application/fhir+json`. |
| `GET /arex/List?arex-manifest-transaction-identifier=<system>\|<value>` | ARex token | Search by business identifier (for example `urn:ohia:referral-id\|<referral id>`). Returns a `searchset` that holds at most your token's own manifest. `400` if the parameter is missing. |
| `GET /arex/Binary/{binaryId}` | ARex token | A content object. Default: the raw bytes with the declared content type. With `Accept: application/fhir+json` (or `application/json`): a FHIR `Binary` with base64 `data`. Supports `Range: bytes=a-b` (`206` with `Content-Range`; `416` if unsatisfiable). |

### `POST /arex/auth/token`

`Content-Type: application/x-www-form-urlencoded` with:

| Field | Value |
|---|---|
| `grant_type` | `client_credentials` |
| `client_assertion_type` | `urn:ietf:params:oauth:client-assertion-type:jwt-bearer` |
| `client_assertion` | A JWT signed with your private key. Header `alg` `RS384` or `ES384` (and `kid`). Claims: `iss` and `sub` = your client id; `aud` = the `token_endpoint` URL **exactly**; `exp` in the future and at most 5 minutes ahead (30 seconds of clock skew tolerated); `jti` unique. Each assertion works **once**. RSA keys under 2048 bits are rejected. |
| `authorization_details` | `[{"type":"arex-manifest","manifest":"<manifest id>"}]`: a JSON array with exactly one such object |
| `scope` (optional) | Space-separated subset of `system/List.rs system/Binary.r`. Default: both. |

**Response `200`:** `access_token`, `token_type: "bearer"`, `expires_in: 300`, `scope`, and your `authorization_details` echoed. `Cache-Control: no-store`.

**Token rules.** A token opens **one manifest** and its images, nothing else, and lasts **300 seconds**. Tokens are held in memory, so a server restart invalidates them: request a new one. Access is checked again on every request: the manifest must exist, be meant for your client, be for an organization you are registered as, not be expired and not be retracted. A manifest (and its images) stays retrievable for **30 days** from the send (the default; the manifest's `arex-expires` states the actual time), or until the organizer retracts it.

### ARex errors

| Where | Status and code | Meaning |
|---|---|---|
| token | `401 invalid_client` | Anything wrong with your assertion (unknown client, key, algorithm, audience, expiry, replayed `jti`), or missing assertion fields. The same answer for every cause, on purpose. |
| token | `400 invalid_request` | `authorization_details` missing, not valid JSON, or not exactly one `arex-manifest` entry with a `manifest`. |
| token | `400 invalid_grant` | The manifest is not available to you: unknown, someone else's, expired or retracted. Identical on purpose. |
| token | `400 invalid_scope` | A scope other than `system/List.rs` or `system/Binary.r`. |
| token | `400 unsupported_grant_type` | `grant_type` is not `client_credentials`. |
| List, Binary | `401` | No token, an unknown token, or one past its 300 seconds. `WWW-Authenticate: Bearer error="invalid_token"`. |
| List, Binary | `404` | Not found **or not yours**, expired, or retracted. It never says which (never `403`). |
| Binary | `416` | Bad or unsatisfiable `Range`. |
| Binary | `500` | The stored object failed its integrity check against the published digest, so it was not served. Tell the organizer. |

---

## 5. Payer stub: prior authorization

This server plays the dental plan for UC07 interaction 2 (and the Connecticut parties of UC03). It is a **fixed-answer stub**: it does not validate profiles, never denies or pends, and does not claim to instantiate the Da Vinci CRD, DTR or PAS server capability statements. Everything except discovery and the capability statement needs the shared token. A CDS Hooks JWT is not required: the shared bearer token stands in for it.

| Method and path | Auth | What it does |
|---|---|---|
| `GET /cds-services` | **Open** | CDS Hooks discovery: the `order-sign` services this server offers. |
| `POST /cds-services/{id}` | Shared token | CRD. `{id}` is a service id from discovery (`dentaquest-d3320-d2950-d2740-pa-check` or `ctdhp-d4341-pa-check`). Body: a CDS Hooks request with `hook: "order-sign"` and `context.draftOrders` (a Bundle with at least one order). Returns `{"cards": [...]}`: a "prior authorization required" card (with a link to the documentation Questionnaire) if an order carries one of the plan's CDT codes, otherwise no cards. When a `Coverage` is prefetched, also a `coverage-information` system action. `400` not `order-sign` or no orders; `404` unknown service id. |
| `GET /payer/fhir/metadata` | **Open** | The payer's CapabilityStatement, with what is and is not implemented. |
| `GET /payer/fhir/Questionnaire/{id}` | Shared token | DTR: read a documentation Questionnaire. |
| `GET /payer/fhir/Questionnaire?url=<canonical>` | Shared token | DTR: search (all, or by canonical `url`). |
| `POST /payer/fhir/Questionnaire/$questionnaire-package` | Shared token | DTR: body is a `Parameters` resource (optionally with `questionnaire` canonicals). Returns a `Parameters` with a `PackageBundle` per Questionnaire held; if none of the requested ones is held, a warning `outcome`. `400` if the body is not a `Parameters`. |
| `POST /payer/fhir/Claim/$submit` | Shared token | PAS: body is a FHIR Bundle with a `Claim` (`use` = `preauthorization`, at least one `item`) and the resources it refers to. Always approves a well-formed request in full, at once. Returns `200` with a response Bundle and header `X-Prior-Authorization-Record`. Afterwards the server retrieves the supporting documents named by the request's ARex manifest. `400` with an `OperationOutcome` if the body is not JSON, has no Claim, or is not a pre-authorization. Body limit 5 MB. |
| `POST /payer/benecare/fhir/Claim/$submit` | Shared token | UC03: BeneCare (the plan's administrator) takes a Connecticut HUSKY dental request in, assigns it (`X-Assignment` header) and hands it to Gainwell; the answer is Gainwell's, relayed. `502` if Gainwell did not accept it. |
| `POST /payer/gainwell/fhir/Claim/$submit` | Shared token | UC03: Gainwell (the state's fiscal agent) approves a Connecticut HUSKY dental request. `400` for a request that belongs to another plan. |

```bash
curl -s "$OHIA_BASE/cds-services"                                   # open discovery
curl -s -H "Authorization: Bearer $OHIA_TOKEN" "$OHIA_BASE/payer/fhir/Questionnaire"
```

The sample requests (the CDS Hooks order and the PAS Bundle) are in the UC07 interaction 2 and UC03 interaction 3 folders of [ohia-test-data](https://github.com/lp-digitalhealth/ohia-test-data).

---

## 6. Provider Access: `/provider-access/fhir`

The plan's record of members on **your practice's attribution list**, read-only (UC07 interaction 2). The standard's bulk export (`Group/[id]/$davinci-data-export`) is **not** implemented.

| Method and path | Auth | What it does |
|---|---|---|
| `GET /provider-access/fhir/metadata` | **Open** | CapabilityStatement. |
| `GET /provider-access/fhir/{Type}/{id}` | Shared token **and** `X-Requesting-Provider-NPI` | Read. |
| `GET /provider-access/fhir/{Type}?...` | Shared token **and** `X-Requesting-Provider-NPI` | Search. |

Types: `Group`, `Patient`, `Coverage`, `ExplanationOfBenefit`, `Organization`, `Practitioner`. Any other type is `404` (`not-supported`).

- **`X-Requesting-Provider-NPI`** must be a 10-digit NPI. Missing or malformed: `403`. Interim rule: nothing proves you are that practice. A practice sees only its own attribution `Group`, the members on it, and their coverage and claims; anything else reads as `404`, so you cannot learn that another member exists. The sample practice's synthetic NPI is in the UC07 interaction 2 test data (`provider-access-bundle.json`).
- **Search parameters:** `Group`: `identifier`, `_id`. `Patient`: `identifier`, `_id`, `_lastUpdated`. `Coverage`: `beneficiary`, `patient`, `status`, `identifier`, `_id`, `_lastUpdated`. `ExplanationOfBenefit`: `patient`, `type`, `identifier`, `status`, `service-date`, `service-start-date`, `billable-period-start`, `_id`, `_lastUpdated`. `Organization`, `Practitioner`: `identifier`, `_id`. Plus `_count` (0 to 100, default 20; no paging beyond it). An unsupported parameter is `400`, never ignored.
- Writes: `405`. The EOBs carry no amounts.

```bash
curl -s -H "Authorization: Bearer $OHIA_TOKEN" -H "X-Requesting-Provider-NPI: <10-digit NPI>" \
  "$OHIA_BASE/provider-access/fhir/Group"
```

---

## 7. Patient access: `/patient-access/fhir`

The payer's CARIN Blue Button 2.2.0 view of the test member, as a patient-facing app would read it (UC07 interaction 6). Read and search only. SMART App Launch is **not** built; the shared token is used instead.

| Method and path | Auth | What it does |
|---|---|---|
| `GET /patient-access/fhir/metadata` | **Open** | CapabilityStatement. |
| `GET /patient-access/fhir/{Type}/{id}` | Shared token | Read. |
| `GET /patient-access/fhir/{Type}?...` | Shared token | Search. |
| `OPTIONS /patient-access/fhir/...` | Open | CORS preflight. |

Types: `Patient`, `Coverage`, `ExplanationOfBenefit`, `Organization`, `Practitioner`. Search parameters: `Patient`, `Organization`, `Practitioner`: `identifier`; `Coverage`: `beneficiary`, `patient`, `status`, `identifier`; `ExplanationOfBenefit`: `patient`, `type`, `identifier`, `status`, `service-date`, `service-start-date`, `billable-period-start`; all types also `_id`, `_lastUpdated`, `_count` (0 to 100, default 20). Unsupported parameters are `400`. Writes are `405`. No `_include`, no history, no guardian or proxy access for a minor.

```bash
curl -s -H "Authorization: Bearer $OHIA_TOKEN" \
  "$OHIA_BASE/patient-access/fhir/Patient?identifier=https://dentaquest.example.org/fhir/online-id%7CDQ-ONLINE-TX-0038211"
```

Then read `Coverage?beneficiary=Patient/<id>` and `ExplanationOfBenefit?patient=<id>`. If a search says the data is not loaded, ask the organizer.

---

## 7a. Patient data: `/patient-data/fhir`

Two complete **US Core 6.1.0** patient charts, Joe Castle and Sarah Okonkwo, for building and testing an application that reads a patient's chart (the data side of the ONC (g)(10) criterion). Read and search only. **SMART App Launch and OAuth are not built yet**; the shared token is used instead, so this is for data testing, not for passing an authorization test. All data is synthetic; what is in each chart is described in plain English in the data repository (`documentation/g10-patient-record-what-we-added.md`).

| Method and path | Auth | What it does |
|---|---|---|
| `GET /patient-data/fhir/metadata` | **Open** | CapabilityStatement, generated from the same table the search uses. |
| `GET /patient-data/fhir/{Type}/{id}` | Shared token | Read. |
| `GET /patient-data/fhir/{Type}?...` | Shared token | Search. `_count` (0 to 100, default 50) and `_offset`, with a `next` link. |
| `OPTIONS /patient-data/fhir/...` | Open | CORS preflight. |

Types: Patient, AllergyIntolerance, CarePlan, CareTeam, Condition, Coverage, Device, DiagnosticReport, DocumentReference, Encounter, Goal, Immunization, Location, Medication, MedicationDispense, MedicationRequest, Observation, Organization, Practitioner, PractitionerRole, Procedure, Provenance, RelatedPerson, ServiceRequest, Specimen. The capability statement lists the search parameters of each (for example Observation: `patient`, `category`, `code`, `date`, `status`, `encounter`). Also supported: `_include=MedicationRequest:medication`, `_include=MedicationDispense:medication`, `_revinclude=Provenance:target`, and the string modifiers `:exact` and `:contains`. A search parameter or modifier the server does not support is refused with `400`, never answered as "no results".

`Goal`, `CareTeam` and `Device` are deliberately empty for both patients: an empty search Bundle there is the right answer. Ids carry a patient prefix, for example `joe-patient-joe-castle` and `sarah-patient-sarah-okonkwo`.

```bash
curl -s -H "Authorization: Bearer $OHIA_TOKEN" \
  "$OHIA_BASE/patient-data/fhir/Observation?patient=joe-patient-joe-castle&category=vital-signs"
```

Not built: `Patient/$everything`, bulk export, history, chained or composite search, and any write (`405`). If a read says the data is not loaded, ask the organizer.

---

## 8. Tests and results (CSV)

The server judges each exchange it recorded, test by test (structural checks only; resources are not validated against profiles). Running these changes nothing; they read what was recorded.

| Method and path | Auth | What it does |
|---|---|---|
| `GET /ode/tests/catalog` | Shared token | The two suites as lists of tests: `receiving` ("you send to us") and `sending` ("we send to you"). |
| `GET /ode/tests/{receiving\|sending}` | Shared token | Recent exchanges of a suite, each judged. Query `limit` (1 to 100, default 25). |
| `GET /ode/tests/{receiving\|sending}/{id}` | Shared token | One exchange (receipt id, or send id). `404` if unknown. |
| `GET /ode/tests/{receiving\|sending}/{id}/results.csv` | Shared token | That exchange as a CSV file. |
| `GET /ode/tests/results.csv` | Shared token | Recent exchanges as one CSV. Query `suite` (`receiving`, `sending`, or `all`, the default) and `limit` (1 to 100, default 100). |

---

## 9. Health and identity

| Method and path | Auth | What it does |
|---|---|---|
| `GET /ode/health` | Shared token | `{"status":"ok","service":"ohia-facade"}`. Confirms the routing and the token check reach the facade. |
| `GET /ode/identity` | Shared token | This server's identity as an ARex client, for you to register before you send a UC04a referral: `client_id`, `kid`, `signing_algorithm` (`RS384`), `jwks_uri`, `requesting_organization`, `authorization_details_type`. Not secret; normally the organizer gives it to you. |
| `GET /fhir/metadata`, `GET /arex/.well-known/smart-configuration` | Open | Cheapest "is it up" checks that need no token. |

The container health route `/internal/health` is not reachable from outside.

---

## 10. Organizer-only routes (not for participants)

Listed so you can recognise them. They load the pinned test data, trigger sends, or expose the organizer's page.

| Path | Purpose |
|---|---|
| `POST /ode/admin/seed` | Load a use case's package into HAPI. This and the seven `seed-…` calls below take `data=latest` to load the newest commit on the `main` branch of `ohia-test-data` instead of the pinned one; any other version is `422`. |
| `POST /ode/admin/seed-eob` | Load the oral EOBs. |
| `POST /ode/admin/seed-patient-access` | Load the patient-access data. |
| `POST /ode/admin/seed-provider-access` | Load the provider-access data. |
| `POST /ode/admin/seed-patient-data` | Load the two patient charts served at `/patient-data/fhir` (section 7a). |
| `POST /ode/admin/seed-story/uc03` | Load the UC03 story. |
| `POST /ode/admin/seed-interactions/uc05` | Load the four UC05 interactions (sleep apnea) into HAPI, in story order. Read them at `/fhir`, for example `/fhir/Observation?patient=patient-maya-torres`. Subscriptions are stored with status `off`. |
| `POST /ode/admin/seed-interactions/uc08` | Load UC08 interactions 2 to 6 (oral evaluation before kidney transplant) in the same way, for example `/fhir/DiagnosticReport?patient=patient-angela-brooks`. |
| `POST /ode/admin/seed-ehr?useCase=uc08` | Load the kidney practice's own records (plain tables, no FHIR). A second call changes nothing. 503 when the practice's database is off. |
| `GET /ode/ehr/referrals`, `/ode/ehr/referrals/{id}` | The kidney practice's referral orders, and one with all its records, by table. |
| `POST /ode/ehr/referrals/{id}/preview` | The 360X message built from those records: `hl7v2` (OMG^O19) and `document` (C-CDA). Nothing is sent or recorded. |
| `POST /ode/ehr/referrals/{id}/push` | Build the 360X package (XDM, `application/zip`) and POST it to a bridge. Empty body: this server's own bridge. Or `{"clientId", "targetUrl", "bearerToken"?}` for another registered one; the token is used once and never stored. The same address rules as `/ode/send`. The answer is the record of the push: `outcome` is `delivered`, `rejected-by-target` or `unreachable`. |
| `GET /ode/ehr/referrals/{id}/messages` | What was sent for an order and what came back, the newest first. |
| `GET /ode/ehr/bridge` | This server's own bridge: its address, whether it is registered, whether a token is set (never the token). |
| `POST /ode/admin/load-sample`, `POST /ode/admin/load-sample-pa` | Put this server's own sample referral or prior-authorization request on the receiving side. |
| `POST /ode/admin/route-sample` | Send the UC03 sample through the HIE seat. |
| `POST /ode/send*`, `/ode/sends*`, `/ode/manifests*`, `/ode/clients`, `/ode/package*` | See section 3. |
| `POST /360x/inbound` | The 360X bridge beside this server: takes a 360X package (`application/zip`), a C-CDA alone (`application/xml`) or an HL7 v2 message alone (`application/hl7-v2`) and stores it on this FHIR server. Its own token. A separate service: see the `ode-360x-adapter` repository. |
| `GET /ode/story/uc03`, `/ode/story/uc03/steps/{n}`, `/ode/practice/uc07/record`, `/ode/practice/uc03/record`, `/ode/hie/sample`, `/ode/payer/plans`, `/ode/payer/assignments`, `/ode/payer/prior-authorizations*` | Read-only views the organizer's web page uses. |

Organizer guides: [ONBOARDING_TESTERS.md](../setup-and-operations/ONBOARDING_TESTERS.md) and [TOUR_OF_THE_PAGE.md](../setup-and-operations/TOUR_OF_THE_PAGE.md). Installing the server: [deploy/README.md](../../deploy/README.md).

---

## Not verified

- Browser CORS behaviour for each base has not been tested end to end.
- HAPI features beyond what the capability statement advertises (delete, history, paging, `_include`) are HAPI defaults and are not covered here.
- Which data is loaded on a given deployment depends on the organizer; routes that need loaded data say so when it is missing.
