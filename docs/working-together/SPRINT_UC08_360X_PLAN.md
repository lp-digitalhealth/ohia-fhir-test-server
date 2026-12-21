# Sprint plan: UC08 as a 360X exchange (a non-FHIR EHR pushes to the bridge)

**Status:** plan, written 2026-12-21. Tracked in issue 119. Nothing here is built. Items marked **OPEN** need the owner's decision before they are built.

## Goal

The kidney use case (UC08A, interaction 2: the nephrology practice's initial referral for an oral evaluation) runs end to end with a medical sender that does **not** speak FHIR:

```
ohia-test-data            ohia-fhir-test-server                ode-360x-adapter              flat file
360X source files  --->   "EHR" seat: PostgreSQL tables  --->  accepts the 360X message --->  ODE FHIR Bundle,
(non-FHIR)                builds and pushes a 360X             converts it to ODE FHIR        conformant to the
                          referral request (PCC-55)                                           redesigned ode-ig
```

## Definition of done (owner, 2026-12-21)

1. `ohia-test-data` has a folder for the non-FHIR data in 360X formats: all supported formats.
2. The test server plays the "EHR". That seat is **not FHIR**. New PostgreSQL tables hold its data so a 360X message can be built from them.
3. The test server has an interface to push to the 360X-ODE bridge.
4. The bridge accepts the message, converts it to FHIR and writes the ODE message to a flat file that conforms to the redesigned `ode-ig`.

Done when:

1. The data is loaded in the server.
2. The initial referral can be pushed to the 360X-ODE bridge. **OPEN:** the owner's sentence ended at "using"; what it is pushed *using* (a screen, a command, a named transport or format) is not recorded yet.

## What exists today (read 2026-12-21, nothing run)

| Area | Today | Source |
|---|---|---|
| UC08 data | FHIR only, interaction 2 only (one 30-entry Bundle, draft). No 360X or HL7 v2 files for UC08. The only HL7 v2 file in the data repository is UC01's `OMG^O19` | `ohia-test-data`, `purpose-built/uc08-kidney/`, `hl7v2/uc01-medical-to-dental/` |
| Server and UC08 | No UC08 code, seed step or seat | `facade/` |
| Server and PostgreSQL | PostgreSQL holds HAPI's database only. The facade keeps its own data as files on a volume and has no database connection | `deploy/docker-compose.yml`, `facade/pom.xml` |
| Server and the bridge | The server never calls the bridge. The bridge can call the server (its `ohia-test-server` backend) | `ode-360x-adapter`, `spec/contract/ohia-test-server.md` |
| Bridge, inbound | `POST /360x/inbound` accepts the bridge's own JSON envelope (the `json-envelope` codec): the 360X transaction, the HL7 v2 message and the documents, already unpacked. The endpoint has no authentication | `python/ode_adapter/app.py` |
| Bridge, 360X packages | The `xdm-zip` codec (a real IHE XDM package) is a scaffold: both directions raise "not yet implemented". Transports registered: `http`, `direct`, `capture` | `python/ode_adapter/plugins/ihe/` |
| Bridge, output | FHIR backends: `ohia-test-server`, `generic-r4`, `onyx`, `medplum`. None writes a file | `python/ode_adapter/plugins/fhir/` |
| The guide | `ode-ig` holds scaffolding only. The redesigned guide is separate sprint work and this plan depends on it | `ode-ig` |

## Work, by repository

### A. `ohia-test-data`: the non-FHIR source data

| ID | Task | Done when |
|---|---|---|
| A1 | A folder for 360X-format data, per use case and interaction. Proposed: `2026-CMS-Connectathon/360x/uc08-kidney/interaction-02/`. **OPEN:** the folder name, and whether the existing `hl7v2/` folder moves under it | The folder and a README that says what each file is |
| A2 | The referral request (PCC-55) for UC08A interaction 2 in each format: the HL7 v2 `OMG^O19` message; the C-CDA Referral Note; the bridge's JSON envelope that wraps both; and the IHE XDM package (ZIP) | Each file parses with a standard parser for its format; the values match the UC08A narrative and the existing FHIR fixtures (same patient, referral id `REF-2027-008`, diagnoses, allergies, coverage) |
| A3 | The EHR's own records as plain data files (patient, coverage, problems, allergies, clinician, practice, visit, referral order, note) for the server to load into its tables. Proposed: one JSON file per table | The server's seed step loads them (B2) |
| A4 | UC08 wording: the ADA recommends removing the word "clearance". The request is for an oral evaluation; the answer is a report of findings, including "no findings" | Narrative, fixtures and the new files use the agreed wording. **OPEN:** the replacement wording |

"All supported formats" (definition of done, item 1) is read as the four in A2. **OPEN:** the XDM package cannot be accepted by the bridge until C2 is built; confirm it is in this sprint.

### B. `ohia-fhir-test-server`: the EHR seat

| ID | Task | Done when |
|---|---|---|
| B1 | A database for the EHR seat: a separate schema (`ehr`) in the existing PostgreSQL, created by versioned migrations; the facade gets a database connection. Tables for patient, coverage, problem, allergy, clinician, practice, visit, referral order, document, and outbound message (what was built, where it was sent, the answer). No FHIR resources are stored in it. **OPEN:** same PostgreSQL instance with its own schema and user (proposed), or a second instance | A fresh install creates the schema; HAPI's database is untouched; the unit tests run against a real PostgreSQL in the build |
| B2 | Seed step: `POST /ode/admin/seed-ehr?useCase=uc08` loads A3 from a pinned commit of the data repository | The tables hold Angela Brooks's record; a second call changes nothing |
| B3 | Message builder: builds the PCC-55 referral request (the `OMG^O19` message and the C-CDA Referral Note) **from the tables**, not from a stored file | The built message equals the reference files in A2, apart from message ids and timestamps |
| B4 | Push interface: `POST /ode/ehr/referrals/{id}/push` sends the built message to a registered bridge address and records the answer. Preview without sending, as the Referring practice workspace already offers for FHIR. The same safety rules as `/ode/send` (https, public address, registered target only) | A push to a bridge returns the bridge's answer; the outbound-message table shows it |
| B5 | A "Medical practice (EHR)" view on the page: the referral worklist, the record the message is built from, the built message, Push and Preview. Own look, as for the other role views | A person can push the UC08 referral from the page |
| B6 | The build starts a bridge beside the server and runs the push end to end | The `Build and test` workflow fails if the push or the conversion breaks |
| B7 | Documents: API reference, install guide (bridge address, database settings), `CURRENT_STATE.md`, `PLAN.md` (the decisions below) | In the same pull requests as the code |

### C. `ode-360x-adapter`: accept, convert, write

| ID | Task | Done when |
|---|---|---|
| C1 | Accept the server's push at `POST /360x/inbound`. Add authentication to that endpoint (it has none). **OPEN:** shared token, as the server uses today, or signed client assertions | An unauthenticated push is refused |
| C2 | The `xdm-zip` codec: unpack a real XDM package into the envelope (only if confirmed in scope, see A2) | The XDM file from A2 converts to the same Bundle as the JSON envelope |
| C3 | A file backend: a new `FhirBackend` plugin that writes the ODE transaction Bundle to a directory as one JSON file per referral, instead of calling a server | A push produces one file, named by referral id |
| C4 | Mapping to the redesigned guide: the output declares the redesigned profiles (medical-to-dental referral, referral Task), carries the referral id on both, and gives the requested service as text where 360X carries no code. Coverage, billing rail and linkage do not travel in 360X; the output notes the loss and does not invent them | The file validates against the redesigned `ode-ig` package with the HL7 validator, in the bridge's build |
| C5 | Diagnosis mapping port (new scope from the guide work): where a dental-authored message has no diagnosis code and the receiver needs one, the bridge calls a mapping service. This sprint: the port and a stub that stands in for the ADA product | Not needed for UC08 interaction 2, whose diagnoses are medical-authored; listed so the port is designed once |
| C6 | .NET and Java parity for C1, C3 and C4, or a recorded decision that Python alone is in scope. **OPEN** | Recorded in the bridge's status documents |

### D. `ode-ig`: dependency

The redesigned guide must publish a package that C4 can validate against. It is built in separate work; this plan needs its medical-to-dental referral profile, its referral Task profile and its terminology.

## Order of work

| Slice | Contains | Result |
|---|---|---|
| 1 | A1, A2 (v2, C-CDA, JSON envelope), A3 | The source data exists and is reviewed against the narrative |
| 2 | B1, B2 | **Done-when 1:** the data is loaded in the server |
| 3 | B3, and the Preview half of B4 | The server shows the 360X message it would send |
| 4 | C1, C3, C4 (needs D) | The bridge turns the reference message into a conformant file |
| 5 | B4, B5, B6 | **Done-when 2:** the referral is pushed from the server and the file appears |
| 6 | C2 and the XDM file, C6, A4, B7 | All formats; wording; documents |

## Decisions needed from the owner

1. What the initial referral is pushed "using" (the unfinished sentence in the definition of done).
2. Whether the IHE XDM package is in this sprint (A2, C2), given the bridge cannot read one today.
3. The folder name for 360X data, and the fate of the existing `hl7v2/` folder.
4. One PostgreSQL instance with a separate schema, or a second instance.
5. How the server authenticates to the bridge.
6. Which bridge implementations are in scope (Python only, or all three).
7. The wording that replaces "clearance" in UC08.
8. Where the bridge runs when deployed (beside the server in `deploy/`, or separately).

## Risks

- **The guide is a dependency.** Slice 4 cannot finish until the redesigned `ode-ig` publishes a package.
- **Field-level 360X bindings.** The bridge's mapping says its HL7 v2 bindings must still be validated against 360X Volume 2. A message built here is only as right as that mapping.
- **A first database for the facade.** It adds migrations, a connection and a failure mode the facade does not have today. Keeping `/fhir` independent of a facade fault (decision S3) must still hold.
- **The interaction after this one** (acceptance, the report back) is not in this plan. It needs the bridge's outbound direction and the server's EHR seat to receive.

## Not verified

Nothing was run for this plan. The statements about the bridge and the server come from reading the files named in "What exists today". The UC08A narrative was not re-read line by line.
