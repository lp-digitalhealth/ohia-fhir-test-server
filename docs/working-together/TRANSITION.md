# TRANSITION

Hand-over notes for whoever picks this work up next, newest first. Each note is written at the end of a working session. [`CURRENT_STATE.md`](CURRENT_STATE.md) has the detail; this file says where to start.

## 2026-12-22: sprint 1 of the HL7 scope plan

1. The plan is [`SPRINT_PLAN_HL7_SCOPE.md`](SPRINT_PLAN_HL7_SCOPE.md). Sprint 1 is merged in all five repositories. Sprint 2 waits on the owner's answers about the HL7 names, the code-system address, the status codes and `RCV-5.6`.
2. When data and server change together, merge `ohia-test-data` first, with a merge commit.

## 2026-12-21: documentation brought in line with the code

### Start here

1. Read [`WORKING_AGREEMENT.md`](WORKING_AGREEMENT.md) and [`../../CONTRIBUTING.md`](../../CONTRIBUTING.md).
2. Read "Where things stand" and "Automated build" in [`CURRENT_STATE.md`](CURRENT_STATE.md). It was rewritten on 2026-12-21 as one current statement; the dated history it used to carry is in [`BUILD_LOG.md`](BUILD_LOG.md).
3. The note of 2026-12-02 below still holds for how to run the checks in a sandbox and for "Things that are easy to get wrong". Its "State of the repositories" table and its "never verified" list are superseded by this note.

### What changed since 2026-12-02

| Date | Change | Where recorded |
|---|---|---|
| 2026-12-09 | Documents reorganised by audience; contribution rules, issue templates and the pull-request policy check; the consumer readiness plan and its eight work-stream issues (107 to 114) | [`CONSUMER_READINESS_PLAN.md`](CONSUMER_READINESS_PLAN.md) |
| 2026-12-09 | `Build and test` runs on every pull request and on `main` | `BUILD_LOG.md`, "Build and test on every pull request" |
| 2026-12-17 | Read-only patient-data base, `/patient-data/fhir` | `BUILD_LOG.md`; `API_REFERENCE.md` section 7a |
| 2026-12-17 | The `ClinicalImpression` data defect fixed in the data, and the pins moved | `BUILD_LOG.md`; `ohia-test-data` issue 59 (closed) |

### State of the repositories (read 2026-12-21)

| Repository | Open pull requests | Open issues |
|---|---|---|
| `ohia-fhir-test-server` | none before this documentation change | 107 to 114 (consumer readiness streams), 117 (documentation) |
| `ohia-test-data` | none | 61 (ICD-10 on dental findings), 64 (documentation) |
| `ohia-facade-tester` | 11, draft (run the unit tests on every pull request) | 12 (documentation) |
| `ode-ig` | 5, draft (the referral interface as this server realizes it) | 4, 6 (documentation) |
| `ode-360x-adapter` | none | 4 (documentation) |

### What was verified, and where

- **In the automated build:** the run on `main` at commit `0ca858f` (2026-12-17) succeeded in all three jobs. The proxy routes, the server fetching pinned data from GitHub, and real HAPI with the UC03 and UC07 closing Bundles, all listed as never verified on 2026-12-02, are now exercised there on every pull request.
- **For this documentation change:** every route declared in the facade's controllers was compared with `API_REFERENCE.md` and `deploy/check_routes.sh` by a script reading the source. One route was missing from the reference (`POST /ode/admin/seed-patient-data`) and has been added. Nothing was run against a server; no test was re-run.
- **Still never verified anywhere:** anything after pull request 50 on the VM; arm64; a real partner as HIE, as receiver of a send, as Gainwell or as BeneCare; the HL7 validator on the newer data files; any profile conformance.

### The next piece of work

1. **Rollout to the VM is still the first thing**, and is the owner's to do (task A1 of the readiness plan). The 2026-12-02 list below, items 3 to 6, is otherwise unchanged.
2. Open work is tracked in the issues above. UC08 (kidney transplant dental clearance) has data for interaction 2 in `ohia-test-data` and nothing in this server.

## 2026-12-02: end of the UX build (Sprint 1, Sprint 2, UC03 interaction 3, attachments, sample images)

### Start here

1. Read [`WORKING_AGREEMENT.md`](WORKING_AGREEMENT.md): how we work, and the branch, issue and pull request rules in [`../../CONTRIBUTING.md`](../../CONTRIBUTING.md).
2. Read "Where things stand" at the top of [`CURRENT_STATE.md`](CURRENT_STATE.md). It lists what is live, what is merged but not deployed, the open defect, the owner's decisions and what is waiting on the owner.
3. Read [`UX_PROPOSAL.md`](UX_PROPOSAL.md) for who each screen is for, and [`../setup-and-operations/TOUR_OF_THE_PAGE.md`](../setup-and-operations/TOUR_OF_THE_PAGE.md) for how to roll out and try things.

### State of the repositories at hand-over

| Repository | `main` includes | Open pull requests |
|---|---|---|
| `ohia-fhir-test-server` | Sprint 1 slices 1 to 7, Sprint 2 slices 1 to 5, UC03 interaction 3 with BeneCare and Gainwell as separate parties, attachment handling, image sizes on thumbnails, data pins moved to `ohia-test-data` commit `483377a` (pull requests 62 and 63) | none |
| `ohia-test-data` | UC07 interactions 3 and 5, Joe's asthma and medications on the referral, sample radiographs from DenPAR (pull requests 53 and 54) | none |
| `ohia-facade-tester` | `payer-notice` and `hie-referral` cases (pull requests 6 and 7) | none |

Each change gets its own issue and branch (see [`CONTRIBUTING.md`](../../CONTRIBUTING.md)). Never force-push a shared branch. **Merging on the owner's behalf was authorized per session; ask again in a new session.**

### What was verified, and where

- **Sandbox only, 2026-12-02, with a stand-in HAPI and a stand-in partner:** 336 automated tests pass (after the overwrite fix; `first_run_check.js`, `uc04a_check.js` and `referring_check.js` were re-run after it, the other counts below are from just before it). Browser checks against the real jar from an empty data folder, with the data at commit `483377a`: `first_run_check.js` 13 of 13, `referring_check.js` 27 of 27, `suite_check.js` 13 of 13, `story_check.js` 6 of 6, `hie_check.js` 18 of 18, `uc04a_check.js` 13 of 13, `uc03_pa_check.js` 7 of 7, `attachments_check.js` 8 of 8.
- **Not re-run since they were edited in Sprint 1:** `roles_check.js`, `ui_check.js`, `viewer_check.js`.
- **On the live VM:** only the build as of pull request 50, plus what the owner's receipt list shows (a real partner succeeding with UC04a on 2026-11-23 and 2026-12-01).
- **Never verified anywhere:** this build on the VM; the new proxy routes (`/hie`, `/payer/benecare`, `/payer/gainwell`, `/payer/fhir`, `/cds-services`); the server fetching data commit `483377a` from GitHub; real HAPI with the UC03 Bundles; a real partner as HIE, as receiver of a send, as Gainwell or as BeneCare; the HL7 validator on any new data file; a PDF opening in a real browser's viewer (the check confirms it is served as a PDF, but a headless browser has no viewer).

### How to run the checks in a sandbox

There is no Docker in the sandbox. Start a stand-in HAPI (any small server that accepts a transaction Bundle and stores PUTs), serve a checkout of `ohia-test-data` over plain HTTP under a folder named after each pinned commit, and start the jar with `API_TOKEN`, `FACADE_HAPI_BASE_URL`, `FACADE_DATA_DIR`, `FACADE_PUBLIC_BASE_URL`, `FACADE_CLIENTS_FILE`, every `FACADE_*_DATA_BASE_URL` pointed at the local data host, and the two test-only flags `--facade.send.allow-http=true --facade.send.allow-private-targets=true`. The registry needs a tester `tester-ui` allowed to be sent to `http://127.0.0.1:9300/fhir`, with something on that port answering POST with 200. Each script in `facade/e2e/` says what it needs in its first lines. When killing the jar between runs, match on the jar's file name, not on `ohia-facade`: that also matches the tester repository's folder name and kills the shell.

### The next piece of work, in the order I would do it

1. **Help the owner roll out and watch the first run.** It will be the first time most of this runs on real HAPI behind Caddy. Expect problems with proxy routes and with GitHub fetches before anything else. After rollout: reseed UC07 (`POST /ode/admin/seed?useCase=uc07`), then load the samples.
2. **Done 2026-12-02 (pull request 64):** the cross-use-case overwrite. Sends, samples and previews are built from the server's own stored copy of each package, not read back from HAPI. Still worth doing on the VM after rollout: load a fresh UC07 sample and check it is Joe's referral.
3. **Finish attachment handling** on the Results returned screen and in the Dental plan's request documents.
4. **Sample images:** have an owner read the DenPAR article's ethics statement; find a bitewing under a usable license or get the owner's decision on the periapical stand-in; find intraoral photos for UC04a.
5. **Get the owner's answers** to the open questions listed in "Where things stand", above all what "BeneCare does the assignment" means.
6. **Then, from the "Not built" list:** the tester sending UC03 records and summaries; separate identities per seat; later UC04a interactions.

### Things that are easy to get wrong

- All test suites are **structural**. Nothing validates against a FHIR profile. Do not describe a pass as conformance.
- The plan stand-ins **approve every well-formed request**. No clinical rule runs.
- This server identifies as **one organization** when it collects attachments. A partner's Bundle addressed to another of the story's practices will report a mismatch.
- The UC03 Bundles are **cumulative**; the HIE seat carries the newest kind of message in a Bundle, by time. Read `hie/HieService` before changing routing.
- A data pin (`*_DATA_REF` in `application.yml`) is a commit of `ohia-test-data`. Changing the data does nothing on the server until the pin moves, and a server that already seeded keeps its old copy until reseeded.
- Sample radiographs are **CC BY 4.0, not Apache 2.0**, and are real radiographs marked "SAMPLE". Keep `fhir-resources/sample-images/ATTRIBUTION.md` with them.
- CDT codes are used under ADA permission for OHIA connectathon testing. Do not add new CDT codes without the owner's approval.
