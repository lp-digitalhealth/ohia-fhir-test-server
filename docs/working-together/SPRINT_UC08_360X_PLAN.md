# Sprint plan: UC08 as a 360X exchange (a non-FHIR EHR pushes to the bridge)

**Status:** plan, written 2026-12-21, corrected 2026-12-23 after reading the 360X specification. Tracked in issue 119. Nothing here is built. Items marked **OPEN** need the owner's decision before they are built.

## Goal

The kidney use case (UC08A, interaction 2: the nephrology practice's initial referral for an oral evaluation) runs end to end with a medical sender that does **not** speak FHIR:

```
ohia-test-data          ohia-fhir-test-server             ode-360x-adapter                flat file
source records  --->    "EHR" seat: PostgreSQL     --->   reads the 360X package,  --->   ODE FHIR Bundle that
(non-FHIR)              tables; builds a 360X             converts it, keeps the          validates against
                        package (XDM ZIP)                 original note                   ode-ig
```

## What 360X requires

Read 2026-12-23: the IHE PCC supplement *360 Exchange Closed Loop Referral (360X)*, Rev. 1.2 (2021-04-14), and the 360X implementation guide it links to. Where our bridge's documents disagree with these, these are right.

| Topic | What it says |
|---|---|
| Package | Every transaction is an **IHE XDM package** (a ZIP with metadata) holding one submission set. In the US it travels by Direct secure email. The XDR and MHD transports are options |
| Referral request (PCC-55) | Two documents in the package: an HL7 v2 `OMG^O19^OMG_O19` order and a clinical document. The US extension requires C-CDA |
| First answer | Accept or decline, **part of PCC-55**, as `OSU^O51^OSU_O51` |
| PCC-56 | Only a decline sent **after** an earlier accept |
| Interim (PCC-59) and outcome (PCC-57) | `OSU^O51^OSU_O51` plus a clinical document |
| Appointments (PCC-60) | `SIU^S12` new, `SIU^S13` rescheduled, `SIU^S15` cancelled. No-show (PCC-61) is `SIU^S26` |
| Cancellation (PCC-58) | A **request**. The receiver confirms, or carries on and sends its next message |
| Referral id | `<id>^^<assigning authority OID>^ISO`, in `ORC-2` and `OBR-2`; in `SCH-26` for appointments; also in the package metadata |
| Patient id | The sender's id, in `PID-3` and the metadata, repeated in every later message |
| Insurance | The order message has an optional insurance group (`IN1`). C-CDA has a payers section. So **coverage can travel in 360X** |

Status codes in `ORC-1` and `ORC-5`:

| Message | ORC-1 | ORC-5 | ORC-12 (ordering provider) |
|---|---|---|---|
| Request | `NW` | | Required |
| Accept | `OK` | `IP` | Empty |
| Decline | `UA` | `CA` | Empty; the reason goes in `ORC-16` |
| Interim | `SC` | `A` | Empty |
| Outcome | `SC` | `CM` | Empty |
| Cancel request | `CA` | `CA` | The provider who ordered the referral |
| Cancel confirmation | `CR` | `CA` | Empty |

### Notes that are mostly text

A sender's note may be semi-structured (owner, 2026-12-23). The specification allows part of this:

| Form | In 360X? |
|---|---|
| C-CDA with sections that hold text and no coded entries | Yes |
| C-CDA with one unstructured body | No: marked "not to be used" for requests and results |
| A plain text note, without a C-CDA | No |

The bridge accepts all three, because real senders send them, and records when the input is not standard 360X (proposed).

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
| Bridge, HL7 v2 (run 2026-12-23 on the guide's sample messages) | Sends interim and outcome as `OMG^O19` instead of `OSU^O51`. Sends `SC` in `ORC-1` for accept and decline. Labels the first answer PCC-56. Puts the accepting provider in `ORC-12`. Builds no `PID` or `OBR`. Finds **no referral id and no time** in the sample appointment and no-show messages. Keeps the assigning authority inside the referral id. Treats a cancellation request as final | `python/ode_adapter/hl7v2.py`, `state_machine.py` |
| Bridge, notes that are mostly text (run 2026-12-23 on made-up notes) | Sections with text only: the reason is kept, **problems, medications and allergies are lost with no warning**. An unstructured body: all text is lost with no warning. A plain text note: fails | `python/ode_adapter/ccda_to_fhir.py` |
| Bridge, automated build | Ignores test failures (`|| true`) in all three languages | `.github/workflows/ci.yml` |
| UC01's HL7 v2 sample | Written from the bridge's documents, not from 360X: no OID for the referral id's authority, no `360X` profile in `MSH-21`, and an allergy segment, which 360X leaves to the C-CDA | `ohia-test-data`, `hl7v2/uc01-medical-to-dental/` |
| Bridge, inbound | `POST /360x/inbound` accepts the bridge's own JSON envelope (the `json-envelope` codec): the 360X transaction, the HL7 v2 message and the documents, already unpacked. The endpoint has no authentication | `python/ode_adapter/app.py` |
| Bridge, 360X packages | The `xdm-zip` codec (a real IHE XDM package) is a scaffold: both directions raise "not yet implemented". Transports registered: `http`, `direct`, `capture` | `python/ode_adapter/plugins/ihe/` |
| Bridge, output | FHIR backends: `ohia-test-server`, `generic-r4`, `onyx`, `medplum`. None writes a file | `python/ode_adapter/plugins/fhir/` |
| The guide | Built. 0 errors with HL7's template. It has the referral, Task and document profiles this plan needs | `ode-ig` |

## Work, by repository

### A. `ohia-test-data`: the non-FHIR source data

| ID | Task | Done when |
|---|---|---|
| A1 | A folder for 360X-format data, per use case and interaction. Proposed: `2026-CMS-Connectathon/360x/uc08-kidney/interaction-02/`. **OPEN:** the folder name, and whether the existing `hl7v2/` folder moves under it | The folder and a README that says what each file is |
| A2 | The referral request (PCC-55) for UC08A interaction 2 in each format: the HL7 v2 `OMG^O19` message; the C-CDA Referral Note; the bridge's JSON envelope that wraps both; and the IHE XDM package (ZIP) | The v2 message follows "What 360X requires"; the ZIP opens with a standard XDM reader; each file parses with a standard parser for its format; the values match the UC08A narrative and the existing FHIR fixtures (same patient, referral id `REF-2027-008`, diagnoses, allergies, coverage) |
| A2b | The same referral a second time as a **semi-structured note**: sections with text only. **OPEN:** a de-identified example, or a description of the layout, from the owner | The two versions say the same clinical facts |
| A2c | Correct the UC01 `OMG^O19` sample and the crosswalk summary to 360X | They match "What 360X requires" |
| A3 | The EHR's own records as plain data files (patient, coverage, problems, allergies, clinician, practice, visit, referral order, note) for the server to load into its tables. Proposed: one JSON file per table | The server's seed step loads them (B2) |
| A4 | UC08 wording: the request is for an oral evaluation; the answer is a report of findings, including "no findings", as in the guide's `ODEOralEvaluationReport`. The word "clearance" is not used | Narrative, fixtures and the new files use this wording |

"All supported formats" (definition of done, item 1) is read as the formats in A2 and A2b. The XDM package is **in** the sprint: without it the exchange is not 360X.

### B. `ohia-fhir-test-server`: the EHR seat

| ID | Task | Done when |
|---|---|---|
| B1 | A database for the EHR seat: a separate schema (`ehr`) in the existing PostgreSQL, created by versioned migrations; the facade gets a database connection. Tables for patient, coverage, problem, allergy, clinician, practice, visit, referral order, document, and outbound message (what was built, where it was sent, the answer). No FHIR resources are stored in it. **OPEN:** same PostgreSQL instance with its own schema and user (proposed), or a second instance | A fresh install creates the schema; HAPI's database is untouched; the unit tests run against a real PostgreSQL in the build |
| B2 | Seed step: `POST /ode/admin/seed-ehr?useCase=uc08` loads A3 from a pinned commit of the data repository | The tables hold Angela Brooks's record; a second call changes nothing |
| B3 | Message builder: builds the PCC-55 referral request (the `OMG^O19` message and the C-CDA Referral Note, in an XDM package) **from the tables**, not from a stored file | The built message equals the reference files in A2, apart from message ids and timestamps |
| B4 | Push interface: `POST /ode/ehr/referrals/{id}/push` sends the built message to a registered bridge address and records the answer. Preview without sending, as the Referring practice workspace already offers for FHIR. The same safety rules as `/ode/send` (https, public address, registered target only) | A push to a bridge returns the bridge's answer; the outbound-message table shows it |
| B5 | A "Medical practice (EHR)" view on the page: the referral worklist, the record the message is built from, the built message, Push and Preview. Own look, as for the other role views | A person can push the UC08 referral from the page |
| B6 | The build starts a bridge beside the server and runs the push end to end | The `Build and test` workflow fails if the push or the conversion breaks |
| B7 | Documents: API reference, install guide (bridge address, database settings), `CURRENT_STATE.md`, `PLAN.md` (the decisions below) | In the same pull requests as the code |

### C. `ode-360x-adapter`: accept, convert, write

| ID | Task | Done when |
|---|---|---|
| C0 | Make the automated build fail when a test fails. Do this first | A broken test turns the build red |
| C0b | Correct the HL7 v2 messages and the state mapping to "What 360X requires", including reschedule, appointment cancellation and cancellation confirmation. Correct `transactions.md` and the crosswalk with it. A cancellation request must not cancel the referral by itself; in ODE it is the guide's cancellation Task | The implementation guide's sample messages are tests: each is read correctly, and the bridge's own messages carry the required fields |
| C1 | Accept the server's push at `POST /360x/inbound`. Add authentication to that endpoint (it has none). **OPEN:** shared token, as the server uses today, or signed client assertions | An unauthenticated push is refused |
| C2 | The `xdm-zip` codec: read a real XDM package into the envelope, and write one | The XDM file from A2 converts to the same Bundle as the JSON envelope |
| C2b | **Never lose the note.** Always attach the original document to the ODE referral (`ODEReferralDocumentReference`), whatever its format. Carry text-only problems, medications and allergies as text, marked as not coded. Never guess a code. List what was not coded | A2b converts with every clinical fact present as text, the original attached, and no invented code |
| C2c | Accept an unstructured body or a plain text note when a referral order comes with it, and record that it is not standard 360X | Neither fails and neither loses text |
| C3 | A file backend: a new `FhirBackend` plugin that writes the ODE transaction Bundle to a directory as one JSON file per referral, instead of calling a server | A push produces one file, named by referral id |
| C4 | Mapping to the redesigned guide: the output declares the redesigned profiles (medical-to-dental referral, referral Task), carries the referral id on both, and gives the requested service as text where 360X carries no code. Coverage is carried across when the sender includes it. Billing rail and linkage have no place in 360X; the output notes that and does not invent them | The file validates against the redesigned `ode-ig` package with the HL7 validator, in the bridge's build |
| C5 | Diagnosis mapping port (new scope from the guide work): where a dental-authored message has no diagnosis code and the receiver needs one, the bridge calls a mapping service. This sprint: the port and a stub that stands in for the ADA product | Not needed for UC08 interaction 2, whose diagnoses are medical-authored; listed so the port is designed once |
| C6 | .NET and Java parity for C1, C3 and C4, or a recorded decision that Python alone is in scope. **OPEN** | Recorded in the bridge's status documents |

### D. `ode-ig`: dependency

Met. C4 validates against the package built from `ode-ig`.

## Order of work

| Slice | Contains | Result |
|---|---|---|
| 1 | C0, C0b, A2c | The bridge's messages follow 360X, checked against the published samples |
| 2 | A1, A2, A2b, A3, A4 | The kidney referral exists as a 360X package, coded and semi-structured |
| 3 | C2, C2b, C2c, C3, C4 | The bridge turns both packages into files that validate against the guide, and loses nothing |
| 4 | B1, B2 | **Done-when 1:** the data is loaded in the server |
| 5 | B3, B4, B5, C1, B6 | **Done-when 2:** the referral is pushed from the server and the file appears |
| 6 | C5, C6, B7 | Port for the ADA product; the other languages; documents |

## Not in this sprint (proposed)

- **Direct secure email.** It needs certificates and an email provider. The same XDM package is pushed over the web instead. State plainly that this step is not 360X.
- **The dentist's answer going back.** C0b corrects those messages, but the kidney use case stops at the initial referral.
- **C5, the ADA product.** This referral already has its diagnoses.

## Decisions needed from the owner

| # | Question | Suggestion |
|---|---|---|
| 1 | What the initial referral is pushed "using" (the unfinished sentence in the definition of done) | A 360X package (XDM), from a button on the server's page |
| 2 | An example of the semi-structured note | De-identified, or a description of its layout |
| 3 | Leave out Direct secure email | Yes |
| 4 | What the ADA product takes in and returns (C5) | Move C5 to a later sprint |
| 5 | Which bridge languages are in scope | Python only |
| 6 | How the server signs in to the bridge | A shared token, as the server uses today |
| 7 | Where the bridge runs | Beside the server, in `deploy/` |
| 8 | The folder name for 360X data, and the existing `hl7v2/` folder | `360x/`, and move `hl7v2/` under it |
| 9 | One PostgreSQL instance with a separate schema, or a second instance | One instance |

## Risks

- **Field-level 360X detail.** The full HL7 v2 field definitions (the 360X *HL7 V2 message Payload Definition*), the IHE XDM profile and the C-CDA standard must be read before C0b and C2. Only the parts quoted above were read.
- **Text that is not coded.** A dentist's system may show text-only allergies or medications less clearly than coded ones. The output must say that they were not coded.
- **A first database for the facade.** It adds migrations, a connection and a failure mode the facade does not have today. Keeping `/fhir` independent of a facade fault (decision S3) must still hold.
- **The interaction after this one** (acceptance, the report back) is not in this plan. It needs the bridge's outbound direction and the server's EHR seat to receive.

## Not verified

- The bridge's Python code was run on the implementation guide's sample messages and on three made-up notes. The Java and .NET code was not.
- The UC08A narrative was not re-read line by line.
- No real 360X system was involved.

## Sources

- IHE PCC supplement, 360X, Rev. 1.2: <https://www.ihe.net/uploadedFiles/Documents/PCC/IHE_PCC_Suppl_360X.pdf>
- 360X implementation guide: <https://oncprojectracking.healthit.gov/wiki/display/TechLab360X/360X+Implementation+Guide>
