# Current state

What is built, what is deployed, and what is waiting on a decision. Written for developers and coding assistants who pick the work up. **As of 2026-12-02.**

Facts are labelled **VERIFIED** (run and observed, with where) or **UNVERIFIED**. The slice-by-slice record is in [`BUILD_LOG.md`](BUILD_LOG.md); where to start is [`TRANSITION.md`](TRANSITION.md); decisions are in [`PLAN.md`](PLAN.md).

## Automated build (2026-12-09)

Every pull request now runs the `Build and test` workflow (`.github/workflows/ci.yml`). What its first runs showed:

- **VERIFIED in the build, on a real HAPI behind Caddy, installed from `deploy/` as the guide says:** all 25 route checks (`deploy/check_routes.sh`), including the proxy routes `/hie`, `/payer/fhir`, `/cds-services`, `/patient-access/fhir` and `/provider-access/fhir` that had never been run through Caddy; and the tester's `baseline` (15 of 15), `patient-access` (15 of 15), `payer-notice` (7 of 7) and `hie-referral` (7 of 7) cases. This is an x86 build machine, not the VM.
- **VERIFIED in the build, real jar against a real HAPI:** 14 of the 16 groups in `facade/e2e/run_all.sh`, among them `roles_check.js`, `ui_check.js` and `viewer_check.js`, which had not been re-run since Sprint 1. Five checks had expectations older than the code and were corrected; three acted on the page while it was still redrawing and now wait.
- **DEFECT, open:** two groups fail on a real HAPI: loading the UC07 closed-referral sample (`referring_check.js`) and sending the UC03 dentist's summaries (`hie_check.js`). HAPI refuses both Bundles (`HAPI-0931`): the closing summary's `ClinicalImpression.investigation.item` points at `Procedure` resources, which FHIR R4 does not allow there. The same pattern is in six use cases' data. The fix is in the data and needs the owner's decision: `ohia-test-data` issue 59. Until then the `End-to-end and browser checks` job fails, and those two features do not work on any real HAPI, the VM included.
- **Not in the build:** the tester's `arex-callback` case (it needs a receiver the server can reach), anything on the VM or on arm64, and a pinned HAPI version (the build uses `latest`, as `deploy/` does).

## Where things stand (2026-12-02)

**What is live on the VM:** only the build as of pull request 50 (early Sprint 1: Developer, Receiving practice, Dental plan notices, Physician and Family replay, Provider Access, the UC07 sample button). Everything in the sections from "Sprint 1, slice 3 (second part)" upward is merged to `main` but **has never run on the VM**.

**VERIFIED on the live VM, from the owner's own receipt list (2026-12-02):** a real partner system has sent UC04a to this server since 2026-11-05 and reached success on 2026-11-23 and 2026-12-01: the referral stored in real HAPI (37 entries) and all three attachments collected with matching checksums (two JPEG photos and **one PDF**). Earlier attempts show the partner fixing its side (`invalid_scope`, then `invalid_grant`). This is the first evidence of the receive path working with a real partner and real HAPI.

**Defects found from that list:**
1. **Attachments were assumed to be images (FIXED in this build, not deployed).** The partner's PDF was stored but reported as a finding, counted under Imaging and offered only as a download. See "Attachments are not all images" below.
2. **Use cases overwrote each other in the shared HAPI (FIXED 2026-12-02, merged, not deployed).** On the VM the UC07 sample receipt of 2026-11-30 carries referral id `REF-2026-UC04A-001`. Cause: UC07 and UC04a share resource ids (for example `ServiceRequest/servicerequest-referral`), everything a partner posts lands in the same HAPI, and the sample loader and the sender read each prepared referral **back out of HAPI**, so they could pick up another use case's resource. **Fix:** at seed time the server now keeps its own copy of the package Bundle on the data volume (`package/<use case>-i1-bundle.json`), and `seed/PackageReader` builds every send, sample and troubleshoot preview from that copy. HAPI is still loaded at seed time but is no longer read back. **This reverses the earlier rule "what is sent must come from HAPI, not from files"** (plan item S4, `FACADE_BUILD_GUIDE.md`); the control test that enforced it now enforces the opposite. **After rollout nothing needs doing by hand for this:** a package seeded by an older build has no stored Bundle, counts as not seeded, and is fetched again on first use. **The symptom itself was not confirmed on the VM**, and existing receipts there are not repaired: the 2026-11-30 sample keeps the wrong referral until a new sample is loaded. HAPI itself still holds one copy of each shared id, so reading those resources directly over `/fhir` can still return another use case's; the data repository's guide says scenarios need isolated servers.
3. **The partner's and our own sample images were placeholders.** The partner's photos are 287 bytes; ours were 8 by 8 pixels. Ours are replaced for UC07 (see below); the partner has been told nothing by this project yet.

**Sample images (2026-12-02, owner decision):** the UC07 radiographs are now real, de-identified radiographs from the DenPAR dataset (CC BY 4.0), watermarked "SAMPLE" (`ohia-test-data` pull request 54, merged as commit `483377a`). The server's UC07 seed, closed-referral sample, practice record and payer sample are pinned to that commit. **OPEN:** the dataset article's ethics and consent statement was not read; the "bitewing" is a periapical standing in (the only bitewing dataset found is non-commercial); the UC04a photos are still 8 by 8 placeholders.

**Owner decisions since 2026-11-30, in one place:** D1110 stays on Joe's recall visits. UC07 sends the guardian no notifications. Joe has asthma (fluticasone, montelukast, albuterol rescue inhaler), carried on the referral. Eligibility in UC07 interaction 3 is kept as FHIR records with synthetic amounts and limits. BeneCare and Gainwell are separate parties: BeneCare assigns, Gainwell approves. De-identified, openly licensed research radiographs marked "SAMPLE" may be used.

**Waiting on the owner:**
- Roll out to the VM (steps in [`../setup-and-operations/TOUR_OF_THE_PAGE.md`](../setup-and-operations/TOUR_OF_THE_PAGE.md) and [`../../deploy/README.md`](../../deploy/README.md); recreate Caddy for `/hie`, `/payer/*` and the payer routes; reseed UC07 afterwards).
- Confirm what "BeneCare does the assignment" means: assigning the request to Gainwell (built) or assigning the member to a dentist (not built).
- Review the Story screen's "Without the exchange" column, written by the assistant.
- UC03: where each summary's recipient should be recorded in the data; whether Connie should send each recipient only its own summary; where the two doctors' views should live.
- Whether the periapical stand-in is acceptable as the bitewing, and whether to source UC04a photos the same way.
- Someone at OHIA to read the DenPAR article's ethics statement.

**Not built:** the tester sending UC03 records and summaries; later UC04a interactions as live exchanges; a stand-in plan for Aetna; separate signing identities per seat; profile validation (all checks are structural); SMART sign-in (deferred to January 2027); any action on the screens (they are read-only).

## Deployed server
- **VERIFIED:** the generic stack in `deploy/` (HAPI FHIR JPA, PostgreSQL 16, Caddy) runs on an Oracle Cloud Arm VM (`VM.Standard.A2.Flex`, a paid shape, because Always Free A1 capacity was unavailable). OS Ubuntu 26.04.1 aarch64. Docker is Ubuntu's `docker.io` 29.1.3 with the Compose plugin 5.7.0.
- **VERIFIED:** `GET /fhir/metadata` over HTTPS returned a `CapabilityStatement` (FHIR 4.0.1), through a free `sslip.io` hostname. The arm64 images pulled and started.
- **VERIFIED:** the live server now **enforces the interim bearer token** (rolled out 2026-11-04, section "Authentication" below).
- Before auth, the log showed internet scanners probing the server within minutes of going public.
- The hostname and IP are deliberately not recorded here (public repo).
- A custom domain is **on hold** (owner, 2026-11-04). Nothing depends on it.

## Authentication (decision S1, open item S2)
- **In the repo:** interim shared bearer token enforced by `deploy/Caddyfile`; `API_TOKEN` is passed by `deploy/docker-compose.yml`, documented in `deploy/.env.example` and [`deploy/README.md`](../../deploy/README.md).
- **VERIFIED on the live server (real HAPI, rolled out 2026-11-04):** `GET /fhir/metadata` without a token returned 200; `GET /fhir/Patient` without a token returned 401; the same read with the token returned 200; `POST /fhir/Patient` without a token returned 401. From outside the VM, the no-token requests gave 200 (metadata), 401 (`/fhir/Patient`), 401 (the HAPI home page `/`) and 401 (the POST). HAPI and PostgreSQL did not restart; only Caddy was recreated.
- **VERIFIED earlier on a stand-in upstream (not real HAPI):** a wrong, shortened or extended token gives 401; lowercase `bearer` gives 401 (the match is case-sensitive); `OPTIONS` is open; writes to `/fhir/metadata` need the token; path tricks such as `metadata/../Patient` are rejected; Compose refuses to start without `API_TOKEN`.
- **UNVERIFIED:** browser CORS behavior against real HAPI, the case-sensitivity and wrong-token cases on the live server, and load.
- **Operations:** the token lives only in the VM's `deploy/.env` (never in git) and with the organizer. To roll out or rotate it, edit `API_TOKEN` in `.env` and run `docker compose up -d` (see [`deploy/README.md`](../../deploy/README.md)).
- **Revisit in January 2027:** replace the shared token with the real design (SMART backend services and standalone launch, F9 and M1). O1 is resolved (S3), so the facade exists and could take this over.

## Where to read next

| You want | Read |
|---|---|
| To connect to the server as a tester | [`../using-the-reference-server/`](../using-the-reference-server/README.md) |
| To install, run or update the server, or onboard a tester | [`../../deploy/README.md`](../../deploy/README.md), [`../setup-and-operations/`](../setup-and-operations/README.md) |
| The decisions behind the design | [`PLAN.md`](PLAN.md) |
| What each slice of work changed | [`BUILD_LOG.md`](BUILD_LOG.md) |

## Read-only patient-data base (2026-12-17)

- **BUILT, unit-tested (351 tests, 0 failures):** `/patient-data/fhir`, a read-only US Core 6.1.0 base serving two synthetic charts (Joe Castle, Sarah Okonkwo) from `g10-patient-api` in the data repository (pinned commit). 25 resource types, the (g)(10) search parameters, `_include` for medication, `_revinclude` of Provenance, paging with `next`. Loaded by `POST /ode/admin/seed-patient-data`.
- **NOT built:** SMART App Launch / OAuth (the shared test token is used), `$everything`, bulk export, write.
- **NOT verified:** the Caddy routes for this base and the new CI step ran only after this was pushed (see the pull request checks); no Inferno (g)(10) run; the data was checked with the HL7 validator against US Core 6.1.0 (Joe 0 errors, Sarah 2 from existing source data), not the served resources.

## The ClinicalImpression data defect is fixed in the data (2026-12-17)

- The closing-summary `ClinicalImpression.investigation.item` pointed at `Procedure`, which HAPI rejects (HAPI-0931). The data repository's branch now moves those links to `supportingInfo` (ohia-test-data, 18 files). This server's pins for the UC07 outcome sample, the UC07 practice record, the UC03 story and the patient charts now point at that commit, and the two test copies of the UC07 bundles carry the same repair.
- **VERIFIED on a real, empty HAPI:** the UC07 interaction 4 and 5 and the UC03 interaction 4 and 5 Bundles now load (66, 72, 78 and 79 entries).
- **Other data defects, since fixed (data commit c3ecef1):** telecom `extension`, `Observation.derivedFrom` to DiagnosticReport/Procedure, duplicate UC02a Task entries, and UC05 `SupplyDelivery`/`Claim` reference-type errors. All 40 data Bundles (excluding the g10 charts) were loaded into an empty HAPI R4 server and all succeeded. The server's pins stay at e7218b9 because none of the files it loads changed after that. Not run: the HL7 validator on these files, Inferno.

