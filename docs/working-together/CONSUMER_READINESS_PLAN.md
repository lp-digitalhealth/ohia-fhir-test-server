# Consumer readiness plan

**Status:** proposal, written 2026-12-09 for the product owner. Nothing here is decided until the owner says so; decisions it needs are listed in section 6 and, once made, belong in [`PLAN.md`](PLAN.md).

**Goal:** make the test server something an outside team can pick up and build against the Oral Health Data Exchange (ODE) **without an organizer at their elbow**: they find it, get their own access, run a use case in the seat they chose, and get a result that says whether their system follows the guide.

Today the server is a connectathon tool: it works for testers the organizer onboards by hand. This plan covers the distance between the two.

## 1. What "suitable" means (exit criteria)

A consumer can do all of the following from the public documentation alone:

| # | The consumer can | Today |
|---|---|---|
| E1 | Reach a server whose address, version and loaded data are stated and stable | One VM on a free hostname, running a build well behind `main`; no releases |
| E2 | Get credentials of their own through sign-in that conforms to the SMART App Launch specification, so a standard SMART client works unchanged | One shared token for everyone; the ARex part issues SMART-style tokens with choices of its own |
| E3 | Work without another tester's data changing theirs, and start again from clean | One shared store; use cases share resource ids |
| E4 | Learn which version of the ODE guide the server implements, and fetch it | The guide repository holds only a starter template; the data cites profile addresses that are published nowhere we can point to |
| E5 | Send something and be told whether it **conforms**, not only whether it has the right shape | All checks are structural |
| E6 | Play any one seat of a supported use case while the harness plays the others, including the unhappy paths | Happy paths only; the plan side approves everything |
| E7 | Run the test suites themselves and keep a report | Suites exist on the page; the tester's cases have mostly not been run against the live server |
| E8 | Know what is supported, what changed, and who to ask | Good guides exist; no change log for callers, no support route, no terms of use |

## 2. Where things stand

Taken from [`CURRENT_STATE.md`](CURRENT_STATE.md) (as of 2026-12-02), [`TRANSITION.md`](TRANSITION.md), the guides in [`../using-the-reference-server/`](../using-the-reference-server/README.md), and a reading of the five repositories on 2026-12-09. Nothing was run for this plan.

**Already in place**

- Seats for UC07, UC04a and UC03, a token-protected FHIR store, an ARex content server and client, plan stand-ins (CRD, DTR, PAS), Provider Access, patient access, and a page with role views, test suites and CSV export.
- Caller documentation by audience: quick start, full API reference, two use-case guides, an onboarding guide for organizers.
- One real partner has completed UC04a against the live server (2026-11-23 and 2026-12-01).
- Contribution rules, issue templates and a pull-request policy check.

**Gaps that block the goal**

| Gap | Evidence |
|---|---|
| The live server runs the build as of pull request 50. Everything since (HIE seat, plan routes, role screens, attachment fix, the fix for use cases overwriting each other) has never run there | `CURRENT_STATE.md`, "Where things stand" |
| Access is one shared token. Any tester can read and change any other tester's data and can call the organizer-only routes | `CONNECTING.md` section 8; `API_REFERENCE.md`, "Who may call what" |
| Registering a tester to be sent to is a hand edit of `clients.json` by the organizer | `ONBOARDING_TESTERS.md` |
| Use cases share resource ids in the one HAPI store, so reading over `/fhir` can return another use case's resource | `CURRENT_STATE.md`, defect 2 |
| No profile validation anywhere. Decision F13 ("validate, but accept; return the feedback") is not built | `README.md`, "Status and limits"; `PLAN.md` F13 |
| The `ode-ig` repository contains only the starter template (one placeholder Patient profile). The guide's real source is in another repository (`ohia-fhirr4-scratchpad`, per `ode-ig/docs/ODE-COW-CLAIMS-IMPLEMENTATION-PLAN.md`), and that plan **removes** `ode-dental-claim`, which the test data and the server's EOBs still declare | `ode-ig/input/fsh/`; a search of `ohia-test-data` for `oralhealthalliance.net/fhir` addresses |
| The server's wire formats for sending are "the server's reading of the draft guide" | `CONNECTING.md` section 7; `PLAN.md` S4 |
| The plan stand-ins approve every well-formed request. No denial, pend or request for more information | `README.md`; `TRANSITION.md` |
| ARex manifest signatures are not verified; the server identifies as one organization whichever seat it plays | `PLAN.md` S6; `TRANSITION.md` |
| No automated build or test on pull requests (only the policy check); no release tags; the HAPI image is `latest` | `.github/workflows/`; `deploy/docker-compose.yml` |
| The tester's `arex-callback`, `payer-notice` and `hie-referral` cases have not been run against the live server; its public receiver, teaching site and automation are not built | `ohia-facade-tester/README.md` |
| Open questions on licences for wider access: CDT (O8), the radiograph dataset's ethics statement, the UC04a placeholder photos | `PLAN.md` O8; `CURRENT_STATE.md` |

## 3. Work streams and tasks

Size is a rough guide: **S** a day or two, **M** about a week, **L** more than a week. "Repo" says where the work lands: **server** (`ohia-fhir-test-server`), **tester** (`ohia-facade-tester`), **data** (`ohia-test-data`), **ig** (`ode-ig`).

### A. A stable, current, repeatable server (E1)

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| A1 | Roll `main` out to the VM and watch the first run; reseed UC07; load samples | server | S | The checks in `deploy/README.md` section 6 pass on the VM, and a fresh UC07 sample is Joe's referral |
| A2 | Run every tester case against the live server and record the results | tester | S | Each case has a dated live result in the tester's README |
| A3 | Build and test on every pull request (`mvn test`, the browser checks, the tester against the built jar) | server, tester | M | A pull request cannot merge with a failing test |
| A4 | Versioned releases: tags, a caller-facing change log, the version reported by a health or identity route, pinned image versions (HAPI is `latest` today) | server | S | A caller can read the running version and look up what changed |
| A5 | Operations: backup and restore, restart behaviour, log retention, an uptime check, a documented way to rotate secrets | server | M | A written runbook, each step tried once |
| A6 | A stable address (custom domain is on hold) and a decision on hosting beyond the single VM | server | S | The owner's decision is recorded; callers have an address that will not change |

### B. Access a consumer can obtain alone (E2)

**Owner decision, 2026-12-09: sign-in in this milestone conforms to the SMART specification.** It is not enough to resemble it. A consumer's off-the-shelf SMART client must work against the server with no server-specific code, and the server must pass an independent SMART test. The version to conform to is decision D6.

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| B1 | SMART Backend Services at the FHIR base, the read-only bases and the facade routes, to the specification: discovery at `/.well-known/smart-configuration` with the required fields; `client_credentials` with a signed `private_key_jwt` assertion (RS384 and ES384); client keys by `jwks_uri` as well as registered JWKS; assertion checks (`iss`, `sub`, `aud`, `exp` no more than five minutes ahead, `jti` not reused); `system/` scopes in the SMART v2 form, granted and enforced per resource type and action; the token response and the error responses as specified; short-lived tokens (decision S2) | server | L | A standard SMART backend client obtains a token and calls the server with no server-specific code; the shared token is retired or organizer-only |
| B1a | Bring the ARex token endpoint into line with B1, or document each place it differs and why. Today its `authorization_details` type, opaque tokens and static registry are this server's own choices (`PLAN.md` S5) | server | M | One sign-in behaviour across the server, or a published list of the differences |
| B1b | Declare it: the capability statements carry the SMART security service and the token address (today the FHIR base declares none, `PLAN.md` S12) | server | S | `GET /fhir/metadata` and the discovery document agree |
| B1c | Prove it: run an independent SMART test (ONC's Inferno SMART tests) against the server in the automated build, and add SMART steps to the tester's `baseline` case, including the refusals (expired or replayed assertion, wrong audience, scope not granted) | server, tester | M | The independent test passes and its report is published with each release |
| B1d | SMART standalone launch for the patient-access base (authorization code with PKCE, patient-scoped tokens, decision F9), if the owner puts it in this milestone (D6) | server | L | A SMART patient app signs in and reads only its member's data |
| B2 | A real lock on organizer-only routes (seed, send, retract, client registry) | server | S | A participant's credential gets `403` on them |
| B3 | Self-service registration: a consumer submits a client id, key, organization and endpoint, with organizer approval, and no file edit or restart | server | M | A new consumer is registered without anyone opening a shell on the VM |
| B4 | Per-client audit: who called what, visible to that client | server | S | A consumer can list their own exchanges only |
| B5 | Update the guides and the tester for the new sign-in, with a published cut-over date | server, tester | S | `CONNECTING.md` and the `baseline` case match the live behaviour |

### C. Isolation and reset (E3)

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| C1 | Choose the isolation model (owner decision D3) and build it: one workspace per client, or one store per use case, or a short-lived private instance | server | L | Two clients running the same use case at once never see each other's data |
| C2 | Remove the shared resource ids between use-case packages, or scope them | data, server | M | Seeding UC04a and UC07 into one store leaves both intact |
| C3 | Reset: a consumer returns their own workspace to the seeded state | server | S | One documented call; other clients unaffected |
| C4 | Limits: request rate, body size per client, automatic expiry of old receipts and uploads | server | S | Stated in the API reference and enforced |

### D. A guide to build against (E4)

This stream is the one the others cannot finish without. A consumer "building against ODE" needs a published guide; the server can only be as definite as that guide.

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| D1 | Bring the guide's real source into `ode-ig` and get a clean build | ig | L | `sushi .` is clean and the publisher's QA page has no errors |
| D2 | Publish a versioned package and site that consumers can fetch | ig | M | A package with a version number exists at a stable address |
| D3 | Reconcile the data with the guide: every `meta.profile` in `ohia-test-data` and in the server's built-in resources names a profile that exists in that version (the `ode-dental-claim` EOBs first) | data, server | M | A search for guide addresses finds none that the package lacks |
| D4 | Add a UC07 page to the guide, or record that UC07's Bundle shape is the server's convention | ig, server | M | `CONNECTING.md` section 7 no longer says "the server's reading" |
| D5 | Point the server's capability statement at the guide's capability statements and state the guide version it implements | server | S | `GET /fhir/metadata` names them |
| D6 | State how ARex (draft 0.2.0), the interim oral prior-authorization profile and the Da Vinci guides are pinned, and what happens when each moves | server | S | A "versions we implement" table in the caller docs |

### E. Conformance results (E5)

Depends on D2.

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| E1 | Load the guide package and its dependencies into a validator (re-verify F10 on HAPI: load by address and version; and O6: two drafts sharing an address) | server | M | The package loads and a known-good example validates with no errors |
| E2 | Validate on receive and return the feedback, accepting the submission anyway (F13) | server | M | A receipt carries an `OperationOutcome` with profile findings |
| E3 | A standalone "check my resource" route that stores nothing | server | S | A consumer can post a Bundle and read the findings |
| E4 | Validate everything the server sends and every data package, in the automated build | server, data | M | The build fails if the server's own output stops conforming |
| E5 | Separate "shape" from "conformance" in the suites, the page and the CSV, so a pass says which it is | server, tester | S | No result can be read as conformance when it is not |

### F. Use-case coverage a consumer needs (E6)

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| F1 | Publish a support matrix: use case by interaction by seat, each marked live, stand-in or not built | server | S | One table, linked from the README, kept by the build log |
| F2 | Unhappy paths the consumer chooses: plan denies, pends or asks for more; receiver declines a referral; expired or retracted manifest | server, data | M | Each is a named scenario a consumer can trigger |
| F3 | Referral status over time: accept, schedule, complete, close the loop, as live exchanges (the screens are read-only today) | server | L | A consumer in either seat sees and causes each status change |
| F4 | Finish the listed "not built" items consumers will meet: the tester sending UC03 records and summaries, later UC04a interactions, a separate signing identity per seat | server, tester | L | Each has a tester case |
| F5 | ARex manifest signature verification, once the draft says how | server | M | A tampered manifest is a finding |
| F6 | Decide whether the guide's claims-submission interface and the 360X bridge are in this server's scope (owner decision D5) | — | S | Recorded in `PLAN.md` |

### G. Self-run tests and reports (E7)

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| G1 | A hosted public receiver for the tester, so a consumer need not stand one up to test the callback direction | tester | M | `arex-callback` runs against the live server |
| G2 | Suites for both directions per supported seat, runnable by the consumer from the page and from the command line | server, tester | M | Each row of the support matrix (F1) has a suite |
| G3 | A report a consumer can keep and share: versions of the server, guide and data; each step; shape and conformance results (CSV exists; add the versions and the conformance column) | server, tester | S | The report alone says what was tested against what |
| G4 | The tester's teaching site (listed as not built) | tester | M | The step explanations are readable without running anything |

### H. Documentation, support and terms (E8)

| ID | Task | Repo | Size | Done when |
|---|---|---|---|---|
| H1 | A "start here" for consumers that needs no organizer: get access, pick a seat, run the first exchange, read the result | server | S | Someone outside the project follows it unaided (see H5) |
| H2 | A machine-readable description of the facade routes (OpenAPI), generated or checked in the build so it cannot drift from the code | server | M | Published with each release |
| H3 | Ready-made request collections and sample clients for each supported seat | server | S | In the examples folder, exercised by the build |
| H4 | Terms of use, a support route, and the licence questions settled: CDT for a wider audience (O8), the radiograph dataset's ethics statement, real UC04a sample photos | server, data | S | Linked from the README; the three open items closed |
| H5 | A trial with one or two outside teams, start to finish, with what they tripped on fed back into the guides | all | M | Their findings are issues, and the blocking ones are closed |

## 4. Order of work

Four milestones. Each leaves the server more useful to a consumer than the one before, so the work can stop after any of them.

| Milestone | Contains | Result for a consumer |
|---|---|---|
| **M1. Current and trustworthy** | A1, A2, A3, A4, F1, E5, H1 | The public server matches the documentation; every claim says "shape" or "conformance"; the supported seats are listed |
| **M2. Safe to share** | B1, B1a, B1b, B1c, B2, B3, B5, C1, C2, C3, C4, A5, A6 | SMART-conformant sign-in with their own credentials, their own data, a reset, a stable address |
| **M3. Conformance** | D1 to D6, E1 to E4, G3 | A result that says whether they follow a named version of the guide |
| **M4. Complete and self-serve** | F2 to F5, G1, G2, G4, B4, H2, H3, H4, H5 | Every supported seat, unhappy paths, self-run suites, proven with outside teams |

Dependencies that shape this order:

- **D before E.** Validation needs a published guide package. D1 and D2 are in another repository and can start now, alongside M1 and M2; they are the longest lead item in the plan.
- **B1 before B3, B4 and C1.** Workspaces and audit need to know who is calling.
- **A3 before B1c.** The independent SMART test runs in the automated build.
- **C2 before C1 is finished**, unless the isolation model chosen makes shared ids harmless.
- **A3 before everything in M2 onward**, so that later changes cannot silently break what a consumer relies on.

## 5. Risks

| Risk | Effect | What reduces it |
|---|---|---|
| The guide stays unpublished or keeps changing shape | No conformance results; consumers build to the server's behaviour instead of the guide | Start D1 now; publish early numbered drafts; make the server say which draft it implements |
| ARex stays a draft | Signature verification and some error handling cannot be finished | Keep reporting gaps as findings; pin the draft version in the caller docs |
| Changing sign-in breaks the partner already connected | Lost trust with the first real integrator | Run both for a published period; tell them first (B5) |
| One free-tier VM | Outage or reclamation while consumers depend on it | A5 and A6; a restore that has been tried |
| CDT permission covers OHIA connectathon testing only | Opening the server more widely may exceed it | Settle O8 before M2 is announced |
| A structural pass is read as conformance | Consumers ship non-conforming systems | E5 in the first milestone |

## 6. Decisions needed from the owner

| # | Question | Needed before | Options |
|---|---|---|---|
| D1 | Who is a "consumer": OHIA members only, or anyone | M2 (and O8) | Members with approval; open with terms of use |
| D2 | Which use cases and seats are in the first consumer release | M1 (F1) | UC04a and UC07 only (most exercised); add UC03 |
| D3 | The isolation model | M2 (C1) | Workspace per client in one server (cheapest to run, most code); a store per use case (little code, does not separate clients); a private short-lived instance per consumer (cleanest, needs more hosting) |
| D4 | Which guide version the first consumer release targets, and whether the guide's source moves into `ode-ig` now | M3 (D1) | Current draft as it stands; the revision in the guide's implementation plan (COW basing, claims submission, EOB removal) |
| D5 | Whether claims submission (`$submit` in the guide's plan) and the 360X bridge belong on this server | M4 (F6) | In; out, with the boundary stated in the support matrix |
| D6 | SMART conformance is decided (2026-12-09). Still open: which SMART App Launch version (recommended: 2.0.0, the version US Core 6.1.0 builds on; to be confirmed against the specification text before building); whether patient standalone launch (B1d) is in M2 or later; and whether the work moves ahead of its January 2027 slot | M2 | Backend Services only in M2, standalone launch in M4; both in M2 |
| D7 | Hosting beyond the single VM, and the custom domain | M2 (A6) | Stay and add a tried restore; move to paid hosting |

## 7. Not covered by this plan

- Authoring the guide's content itself (profiles, value sets): that is the guide's own plan.
- Translating FHIR claims to X12 837, and production use of any kind. The server stays synthetic-data only.
- Estimates in calendar dates. The sizes above are for ordering; dates need the owner's answers to D1 to D7 and a view of who is doing the work.

## 8. Not verified

- Nothing was run. Every statement about behaviour comes from the repositories' documents and a reading of the files named in section 2.
- The SMART requirements listed under B1 are written from memory of the specification, not from a reading of it for this plan. Read the specification text before building or testing against that list.
- The guide's real source repository was not available to read; what it contains is taken from the implementation plan in `ode-ig/docs/`.

## 9. Issues

Each task has an issue, filed 2026-12-09 in the repository where most of its work lands. Issues in this repository carry the milestone from section 4. An issue that waits on an owner decision says so.

| Task | Issue |
|---|---|
| A1 | [ohia-fhir-test-server#70](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/70) |
| A2 | [ohia-facade-tester#8](https://github.com/lp-digitalhealth/ohia-facade-tester/issues/8) |
| A3 | [ohia-fhir-test-server#71](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/71) |
| A4 | [ohia-fhir-test-server#72](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/72) |
| A5 | [ohia-fhir-test-server#73](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/73) |
| A6 | [ohia-fhir-test-server#74](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/74) |
| B1 | [ohia-fhir-test-server#75](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/75) |
| B1a | [ohia-fhir-test-server#76](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/76) |
| B1b | [ohia-fhir-test-server#77](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/77) |
| B1c | [ohia-fhir-test-server#78](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/78) |
| B1d | [ohia-fhir-test-server#79](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/79) |
| B2 | [ohia-fhir-test-server#80](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/80) |
| B3 | [ohia-fhir-test-server#81](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/81) |
| B4 | [ohia-fhir-test-server#82](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/82) |
| B5 | [ohia-fhir-test-server#83](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/83) |
| C1 | [ohia-fhir-test-server#84](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/84) |
| C2 | [ohia-test-data#55](https://github.com/lp-digitalhealth/ohia-test-data/issues/55) |
| C3 | [ohia-fhir-test-server#85](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/85) |
| C4 | [ohia-fhir-test-server#86](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/86) |
| D1 | [ode-ig#1](https://github.com/lp-digitalhealth/ode-ig/issues/1) |
| D2 | [ode-ig#2](https://github.com/lp-digitalhealth/ode-ig/issues/2) |
| D3 | [ohia-test-data#56](https://github.com/lp-digitalhealth/ohia-test-data/issues/56) |
| D4 | [ode-ig#3](https://github.com/lp-digitalhealth/ode-ig/issues/3) |
| D5 | [ohia-fhir-test-server#87](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/87) |
| D6 | [ohia-fhir-test-server#88](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/88) |
| E1 | [ohia-fhir-test-server#89](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/89) |
| E2 | [ohia-fhir-test-server#90](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/90) |
| E3 | [ohia-fhir-test-server#91](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/91) |
| E4 | [ohia-fhir-test-server#92](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/92) |
| E5 | [ohia-fhir-test-server#93](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/93) |
| F1 | [ohia-fhir-test-server#94](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/94) |
| F2 | [ohia-fhir-test-server#95](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/95) |
| F3 | [ohia-fhir-test-server#96](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/96) |
| F4 | [ohia-fhir-test-server#97](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/97) |
| F5 | [ohia-fhir-test-server#98](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/98) |
| F6 | [ohia-fhir-test-server#99](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/99) |
| G1 | [ohia-facade-tester#9](https://github.com/lp-digitalhealth/ohia-facade-tester/issues/9) |
| G2 | [ohia-fhir-test-server#100](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/100) |
| G3 | [ohia-fhir-test-server#101](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/101) |
| G4 | [ohia-facade-tester#10](https://github.com/lp-digitalhealth/ohia-facade-tester/issues/10) |
| H1 | [ohia-fhir-test-server#102](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/102) |
| H2 | [ohia-fhir-test-server#103](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/103) |
| H3 | [ohia-fhir-test-server#104](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/104) |
| H4 | [ohia-fhir-test-server#105](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/105) |
| H5 | [ohia-fhir-test-server#106](https://github.com/lp-digitalhealth/ohia-fhir-test-server/issues/106) |
