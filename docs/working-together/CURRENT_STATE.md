# Current state

What is built, what is deployed, and what is waiting on a decision. Written for developers and coding assistants who pick the work up. **As of 2026-12-29.**

Facts are labelled **VERIFIED** (run and observed, with where) or **UNVERIFIED**. The slice-by-slice record is in [`BUILD_LOG.md`](BUILD_LOG.md); where to start is [`TRANSITION.md`](TRANSITION.md); decisions are in [`PLAN.md`](PLAN.md).

## Where things stand

**What is live on the VM:** `main` at `60056d9` (pull request 203), with everything up to the end of sprint 6, and for the first time the medical practice's records and the 360X bridge (version 1.0.1). The owner updated it on 2026-12-29 with [`UPDATE_LIVE_SERVER.md`](../setup-and-operations/UPDATE_LIVE_SERVER.md), first on a copy. **VERIFIED** by the update script, which stops if one of these fails: the routes, the old receipts, all ten sets of test data, a push from the practice to the bridge over the public `https` address with the file that the bridge wrote, and five tester cases: `baseline`, `patient-access`, `payer-notice`, `hie-referral` and `closing-loop`. `arex-callback` was not run. Statements further down that something was "not deployed" or not checked "on the VM" date from before this update.

**The bridge as a download (sprint 6; 2026-12-28):** a team outside OHIA installs the [bridge 1.0.1](https://github.com/lp-digitalhealth/ode-360x-adapter/releases/tag/v1.0.1), and OHIA's tester shows pass or fail for each of 16 steps. **VERIFIED** in the bridge's build on Windows, macOS, Linux and Docker, and from the published release on Linux: [`SPRINT_6_PLAN.md`](SPRINT_6_PLAN.md#sprint-done-when). **UNVERIFIED:** a FHIR server other than HAPI behind the bridge. On `main`, the bridge beside this server is a newer commit than 1.0.1: `deploy/docker-compose.yml` names it. Changes since 2026-12-29 are in the [build log](BUILD_LOG.md), which also says what was not deployed when it was written.

**VERIFIED on the live VM, from the owner's own receipt list (2026-12-02):** a real partner system has sent UC04a to this server since 2026-11-05 and reached success on 2026-11-23 and 2026-12-01: the referral stored in real HAPI (37 entries) and all three attachments collected with matching checksums (two JPEG photos and **one PDF**). Earlier attempts show the partner fixing its side (`invalid_scope`, then `invalid_grant`). This is the first evidence of the receive path working with a real partner and real HAPI.

**Defects found from that list:**
1. **Attachments were assumed to be images (FIXED in this build, not deployed).** The partner's PDF was stored but reported as a finding, counted under Imaging and offered only as a download. See "Attachments are not all images" below.
2. **Use cases overwrote each other in the shared HAPI (FIXED 2026-12-02, merged, not deployed).** On the VM the UC07 sample receipt of 2026-11-30 carries referral id `REF-2026-UC04A-001`. Cause: UC07 and UC04a share resource ids (for example `ServiceRequest/servicerequest-referral`), everything a partner posts lands in the same HAPI, and the sample loader and the sender read each prepared referral **back out of HAPI**, so they could pick up another use case's resource. **Fix:** at seed time the server now keeps its own copy of the package Bundle on the data volume (`package/<use case>-i1-bundle.json`), and `seed/PackageReader` builds every send, sample and troubleshoot preview from that copy. HAPI is still loaded at seed time but is no longer read back. **This reverses the earlier rule "what is sent must come from HAPI, not from files"** (plan item S4, `FACADE_BUILD_GUIDE.md`); the control test that enforced it now enforces the opposite. **After rollout nothing needs doing by hand for this:** a package seeded by an older build has no stored Bundle, counts as not seeded, and is fetched again on first use. **The symptom itself was not confirmed on the VM**, and existing receipts there are not repaired: the 2026-11-30 sample keeps the wrong referral until a new sample is loaded. HAPI itself still holds one copy of each shared id, so reading those resources directly over `/fhir` can still return another use case's; the data repository's guide says scenarios need isolated servers.
3. **The partner's and our own sample images were placeholders.** The partner's photos are 287 bytes; ours were 8 by 8 pixels. Ours are replaced for UC07 and UC04a (see below); the partner has been told nothing by this project yet.

**Sample images (2026-12-02, owner decision):** the UC07 radiographs are now real, de-identified radiographs from the DenPAR dataset (CC BY 4.0), watermarked "SAMPLE" (`ohia-test-data` pull request 54, merged as commit `483377a`). The server's pins have since moved on (see "Data pins"); the images are unchanged. **OPEN:** the dataset article's ethics and consent statement was not read; the "bitewing" is a periapical standing in (the only bitewing dataset found is non-commercial); the UC04a photos are real sample photographs since 2026-12-29 (MIO dataset, CC BY 4.0), and they show healthy teeth.

**Owner decisions since 2026-11-30, in one place:** D1110 stays on Joe's recall visits. UC07's guardian, Linda, gets three messages: referral sent, approved and booked, treatment complete (2026-12-27; it was none before). Between two dentists, radiographs go as DICOM by SMART Imaging Access, with ARex as the fallback; ARex carries images to the payer (2026-12-27). Joe has asthma (fluticasone, montelukast, albuterol rescue inhaler), carried on the referral. Eligibility in UC07 interaction 3 is kept as FHIR records with synthetic amounts and limits. BeneCare and Gainwell are separate parties: BeneCare assigns, Gainwell approves. De-identified, openly licensed research radiographs marked "SAMPLE" may be used. Dentists do not assign diagnosis codes (2026-12-17; recorded in the data repository's `CLAUDE.md`; the data follows it since 2026-12-26). The bridge is Python only (2026-12-26).

**Waiting on the owner:**
- Confirm what "BeneCare does the assignment" means: assigning the request to Gainwell (built) or assigning the member to a dentist (not built).
- Review the Story screen's "Without the exchange" column, written by the assistant.
- UC03: where each summary's recipient should be recorded in the data; whether Connie should send each recipient only its own summary; where the two doctors' views should live.
- Whether the periapical stand-in is acceptable as the bitewing.
- Someone at OHIA to read the DenPAR article's ethics statement.

**UC08 as a 360X exchange (sprint 4, issue 152; 2026-12-24):** a kidney practice without FHIR has its own records in PostgreSQL (schema `ehr`), and a workspace on the page that builds its referral as a 360X package and pushes it to the bridge (`ode-360x-adapter`), which now runs beside this server. It wrote an ODE FHIR file; since issue 210 it stores on this FHIR server (on the live VM: after its next update). **VERIFIED** in the build: `facade/e2e/ehr_e2e.sh` with a real PostgreSQL 16, the real bridge and a browser; the file equals the one made from the reference package, apart from ids and the time of conversion. On the live VM, a push over its public `https` address was delivered (2026-12-29). Quality: [`SPRINT_4_AUDIT.md`](SPRINT_4_AUDIT.md); what it left open: [`SPRINT_5_PLAN.md`](SPRINT_5_PLAN.md), which is done. The bridge's own build runs the HL7 validator on the referrals it writes, and tests it against a real HAPI server. Open: neither a nephrologist nor a dentist has reviewed the clinical content ([backlog](BACKLOG.md#clinical-review)). **Not in this sprint:** the dentist's answer coming back to this server, and Direct secure email.

**Not built:** a DICOMweb service with SMART authorization, and messages to a patient app (both in [sprint 8 (was 7)](SPRINT_8_PLAN.md)); the tester sending UC03 records and summaries; later UC04a interactions as live exchanges; a stand-in plan for Aetna; separate signing identities per seat; profile validation (all checks are structural); SMART sign-in (it comes with the DICOM service, for UC07's radiographs first; replacing the shared token is separate, see below); any action on the screens (they are read-only). Also not built: SMART App Launch for the patient-data base, `Patient/$everything`, bulk export. For UC08 only the referral request is built.

## Automated build

Every pull request and every push to `main` runs the `Build and test` workflow (`.github/workflows/ci.yml`): `Unit tests` (`mvn verify`), `Whole server and tester cases` (the stack installed from `deploy/` as the guide says, on a real HAPI behind Caddy), and `End-to-end and browser checks` (`facade/e2e/run_all.sh`, real jar against a real HAPI).

- **VERIFIED from the workflow record (read 2026-12-21):** the run on `main` at commit `0ca858f` (2026-12-17, pull request 116) succeeded in all three jobs. That run includes the route checks (`deploy/check_routes.sh`), the patient-data step (seed, then four searches through Caddy), the tester's `baseline`, `patient-access`, `payer-notice` and `hie-referral` cases, and every group in `facade/e2e/run_all.sh`. This is an x86 build machine, not the VM.
- **No open defect in the build.** The two groups that failed on a real HAPI in the first builds (`referring_check.js` and `hie_check.js`, `HAPI-0931`, `ohia-test-data` issue 59, now closed) pass since the data was repaired and the pins moved; see "Data pins" below.
- **Not in the build:** the tester's `arex-callback` case (it needs a receiver the server can reach), anything on the VM or on arm64, profile validation, and a pinned HAPI version (the build uses `latest`, as `deploy/` does).
- **Not re-run for this page:** the test counts quoted in `BUILD_LOG.md` (351 unit tests on 2026-12-17) were not recounted; the workflow record says only that the job succeeded.

## Read-only patient-data base

- **BUILT:** `/patient-data/fhir`, a read-only US Core 6.1.0 base serving two synthetic charts (Joe Castle, Sarah Okonkwo) from `g10-patient-api` in the data repository (pinned commit). 25 resource types, the (g)(10) search parameters, `_include` for medication, `_revinclude` of Provenance, paging with `next`. Loaded by `POST /ode/admin/seed-patient-data`. Caller documentation: [`API_REFERENCE.md`, section 7a](../using-the-reference-server/API_REFERENCE.md).
- **VERIFIED in the build (run of 2026-12-17 on `main`):** the Caddy routes for this base (in `deploy/check_routes.sh`), the seed from the pinned commit on GitHub, and four searches against the loaded charts.
- **NOT built:** SMART App Launch / OAuth (the shared test token is used), `$everything`, bulk export, write.
- **NOT verified:** anything on the VM; no Inferno (g)(10) run; HL7's validator checks the data in the data repository's build (0 errors), not the served resources.

## Data pins

A data pin (`*_DATA_REF` in `facade/src/main/resources/application.yml`) is a commit of `ohia-test-data`. **Every pin is the same commit, `b8ae5b8`**, `ohia-test-data` after its pull requests 159 and 161. Newest in it: UC04a's sample photos, and its radiograph after the root canal. `application.yml` lists what each pin loads. It must be merged in the data repository with a merge commit, so that the pinned commit is on its `main`.

- **VERIFIED on a real, empty HAPI (2026-12-17, recorded then):** the UC07 interaction 4 and 5 and the UC03 interaction 4 and 5 Bundles load; all 40 data Bundles (excluding the g10 charts) at data commit `c3ecef1` load.
- **VERIFIED in the data repository's build:** HL7's validator on every file under `fhir-resources/`. The known errors, with the reason, are in its `validation/accepted.json`. None is open.
- **Not run:** Inferno.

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
- **Planned in [sprint 7](SPRINT_7_PLAN.md) (2027-01-02):** replace the shared token with the real design (SMART backend services and standalone launch, F9 and M1). O1 is resolved (S3), so the facade exists and could take this over.

## Where to read next

| You want | Read |
|---|---|
| To connect to the server as a tester | [`../using-the-reference-server/`](../using-the-reference-server/README.md) |
| To install, run or update the server, or onboard a tester | [`../../deploy/README.md`](../../deploy/README.md), [`../setup-and-operations/`](../setup-and-operations/README.md) |
| The decisions behind the design | [`PLAN.md`](PLAN.md) |
| What each slice of work changed | [`BUILD_LOG.md`](BUILD_LOG.md) |
