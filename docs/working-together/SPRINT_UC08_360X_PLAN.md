# Sprint plan: UC08 as a 360X exchange (a non-FHIR EHR pushes to the bridge)

**Status:** built and merged on 2026-12-24, without C5 (moved to a later sprint) and with the bridge in Python only. The items marked **OPEN** below were decided by the owner at the start of the sprint; see decision S13 in [`PLAN.md`](PLAN.md). What was checked: [`SPRINT_4_AUDIT.md`](SPRINT_4_AUDIT.md). What is left: [`SPRINT_5_PLAN.md`](SPRINT_5_PLAN.md). Written 2026-12-21, corrected 2026-12-23 after reading the 360X specification. Tracked in issue 119.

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
| C-CDA with sections that hold text and no coded entries | Yes, as a Progress Note. A Referral Note must have coded problems, medications and allergies |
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

## What exists today (read 2026-12-21; the two `ohia-test-data` rows updated 2026-12-23)

| Area | Today | Source |
|---|---|---|
| UC08 data | FHIR: interaction 2 only (one 30-entry Bundle, draft). 360X: 16 messages, with an automated check | `ohia-test-data`, `purpose-built/uc08-kidney/`, `360x/` |
| Server and UC08 | No UC08 code, seed step or seat | `facade/` |
| Server and PostgreSQL | PostgreSQL holds HAPI's database only. The facade keeps its own data as files on a volume and has no database connection | `deploy/docker-compose.yml`, `facade/pom.xml` |
| Server and the bridge | The server never calls the bridge. The bridge can call the server (its `ohia-test-server` backend) | `ode-360x-adapter`, `spec/contract/ohia-test-server.md` |
| Bridge, HL7 v2 (run 2026-12-23 on the guide's sample messages) | Sends interim and outcome as `OMG^O19` instead of `OSU^O51`. Sends `SC` in `ORC-1` for accept and decline. Labels the first answer PCC-56. Puts the accepting provider in `ORC-12`. Builds no `PID` or `OBR`. Finds **no referral id and no time** in the sample appointment and no-show messages. Keeps the assigning authority inside the referral id. Treats a cancellation request as final | `python/ode_adapter/hl7v2.py`, `state_machine.py` |
| Bridge, notes that are mostly text (run 2026-12-23 on made-up notes) | Sections with text only: the reason is kept, **problems, medications and allergies are lost with no warning**. An unstructured body: all text is lost with no warning. A plain text note: fails | `python/ode_adapter/ccda_to_fhir.py` |
| Bridge, automated build | Ignores test failures (`|| true`) in all three languages | `.github/workflows/ci.yml` |
| UC01's HL7 v2 sample | Corrected to 360X. The order only: no clinical document and no package | `ohia-test-data`, `hl7v2/uc01-medical-to-dental/` |
| Bridge, inbound | `POST /360x/inbound` accepts the bridge's own JSON envelope (the `json-envelope` codec): the 360X transaction, the HL7 v2 message and the documents, already unpacked. The endpoint has no authentication | `python/ode_adapter/app.py` |
| Bridge, 360X packages | The `xdm-zip` codec (a real IHE XDM package) is a scaffold: both directions raise "not yet implemented". Transports registered: `http`, `direct`, `capture` | `python/ode_adapter/plugins/ihe/` |
| Bridge, output | FHIR backends: `ohia-test-server`, `generic-r4`, `onyx`, `medplum`. None writes a file | `python/ode_adapter/plugins/fhir/` |
| The guide | Built. 0 errors with HL7's template. It has the referral, Task and document profiles this plan needs | `ode-ig` |

## Pre-sprint 4: the business messages

Added by the owner, 2026-12-23. It runs before sprint 4 and changes only `ohia-test-data`.

**Status:** P1 to P6 are done and merged on 2026-12-23: the messages and their check ([ohia-test-data#77](https://github.com/lp-digitalhealth/ohia-test-data/pull/77)) and the UC08 wording ([ohia-test-data#79](https://github.com/lp-digitalhealth/ohia-test-data/pull/79)). The messages are in `2026-CMS-Connectathon/360x/`. **Not done:** the clinical review by a nephrologist and a dentist.

**Goal:** a realistic set of 360X messages for the kidney use case, built from published examples and not from our own bridge's documents. Sprint 4 is then tested against them.

### The messages

Dates and facts come from the UC08A narrative. All people are synthetic.

| # | Message | 360X | When | Content |
|---|---|---|---|---|
| M1 | Referral request, coded | PCC-55 | 2027-02-02 11:00 | `OMG^O19` order and a C-CDA Referral Note with coded problems, medications and allergies |
| M2 | The same request, semi-structured | PCC-55 | same | The same facts in a C-CDA Progress Note whose sections hold text only |
| M3 | The same request, unstructured | Not standard 360X | same | The order with (a) one block of text inside a C-CDA, (b) a PDF inside a C-CDA, (c) a plain text letter |
| M4 | Accept | PCC-55 | 2027-02-02 11:30 | `OSU^O51` |
| M5 | Appointment booked | PCC-60 | 2027-02-02 11:30 | `SIU^S12` for the 2027-02-04 visit |
| M6 | Interim result | PCC-59 | 2027-02-04 | `OSU^O51` and a C-CDA Consultation Note: the findings, the treatment plan, and the dentist's questions |
| M7 | Outcome | PCC-57 | 2027-03-16 | `OSU^O51` and a C-CDA Consultation Note: treatment complete, no active oral infection |
| M8 | Variants, one each | PCC-55, 56, 58, 60, 61 | | Decline; decline after accepting; reschedule; appointment cancelled; no-show; cancel request and its confirmation |

Each message is delivered as an XDM package and as its separate parts, so that a person can read it. M3(c) has no package form in 360X; it is an order with a letter beside it.

### Work

| ID | Task | Done when |
|---|---|---|
| P1 | Record the sources used, what was taken from each, and its licence | A sources page in the folder |
| P2 | Read the full HL7 v2 field definitions, the XDM profile and the C-CDA Referral Note and Consultation Note rules | Each field in the messages has a stated rule |
| P3 | Write M1 to M3 (was A1, A2, A2b) | See "Checks" |
| P4 | Write M4 to M8 | See "Checks" |
| P5 | Correct the UC01 sample (was A2c) and the UC08 wording (was A4) | The same checks pass; "clearance" is not used |
| P6 | A check script that runs in the repository's automated build | It fails on a deliberately broken copy of each kind of file |

**Checks:** the C-CDA files pass HL7's C-CDA validation; the v2 messages carry the fields and codes in "What 360X requires"; the packages open, and their metadata matches the files in size, hash, patient and referral id; the facts are the same in M1, M2 and M3, and match the narrative and the FHIR fixtures.

### What was found on the internet (2026-12-23)

| Source | What it gives | Limit |
|---|---|---|
| [360X implementation guide](https://oncprojectracking.healthit.gov/wiki/display/TechLab360X/360X+Implementation+Guide) | Sample HL7 v2 messages | Samples of the messages only, no clinical documents |
| The `ACCEPT_XDM.zip` package attached to that project's [Transaction Contents](https://oncprojectracking.healthit.gov/wiki/spaces/TechLab360X/pages/19267890/Transaction+Contents) page | The only real 360X package found: folder layout and metadata | Its HL7 message is an empty file. The metadata holds placeholders and names an older message type (`O41`). A pattern for the layout, not a file to copy |
| [HL7 C-CDA examples](https://github.com/HL7/C-CDA-Examples) | A complete Referral Note (17 sections) and Consultation Note; unstructured documents holding plain text and PDF; a referral request and its closing | The repository carries a CC0 licence; its README also points to HL7's intellectual property policy. No kidney or dental content |
| [OHSU transplant dental form](https://wwwstg.ohsu.edu/sites/default/files/2023-06/Liver%20Transplant%20Dental%20Clearance%20Website.pdf) | What a transplant program asks a dentist: active infection, recommended treatment, oral cancer screening, bleeding precautions | Liver, not kidney. Used for the questions only; the text is not copied |
| [NIDDK nephrology referral form](https://www.niddk.nih.gov/-/media/Files/Health-Information/Health-Professionals/Kidney-Disease/Nephrology_Referral_Form_508.pdf) | How a kidney referral is laid out in text: labelled fields, with medications as a list or attachment | A referral to a nephrologist, not from one |

No published 360X message for a dental referral was found, and no real nephrology letter to a dentist. The clinical content must therefore be written, and a clinician should review it.

### Decisions for the owner

| # | Question | Suggestion |
|---|---|---|
| 1 | Does the referral note list medications? The narrative leaves them out: they reach the dentist later, from the patient's app and the plan | **Decided 2026-12-23: yes.** The narrative is changed to match |
| 2 | Who reviews the clinical content | A nephrologist and a dentist named by the owner, before the set is called final |
| 3 | The dentist's questions in M6. 360X has no message for asking or answering a clinical question | Put the questions in the interim note as text. The answer stays outside 360X |

No CDT codes are used. The dentist's findings and treatment are sent as text with tooth numbers.

## Work, by repository

### A. `ohia-test-data`: the non-FHIR source data

| ID | Task | Done when |
|---|---|---|
| A1, A2, A2b, A2c | Moved to pre-sprint 4 | See there |
| A3 | The EHR's own records as plain data files (patient, coverage, problems, allergies, clinician, practice, visit, referral order, note) for the server to load into its tables. Proposed: one JSON file per table | The server's seed step loads them (B2) |

"All supported formats" (definition of done, item 1) is read as M1 to M3 of the pre-sprint.

### B. `ohia-fhir-test-server`: the EHR seat

| ID | Task | Done when |
|---|---|---|
| B1 | A database for the EHR seat: a separate schema (`ehr`) in the existing PostgreSQL, created by versioned migrations; the facade gets a database connection. Tables for patient, coverage, problem, allergy, clinician, practice, visit, referral order, document, and outbound message (what was built, where it was sent, the answer). No FHIR resources are stored in it. **OPEN:** same PostgreSQL instance with its own schema and user (proposed), or a second instance | A fresh install creates the schema; HAPI's database is untouched; the unit tests run against a real PostgreSQL in the build |
| B2 | Seed step: `POST /ode/admin/seed-ehr?useCase=uc08` loads A3 from a pinned commit of the data repository | The tables hold Angela Brooks's record; a second call changes nothing |
| B3 | Message builder: builds the PCC-55 referral request (the `OMG^O19` message and the C-CDA Referral Note, in an XDM package) **from the tables**, not from a stored file | The built message equals the reference files in M1, apart from message ids and timestamps |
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
| C2 | The `xdm-zip` codec: read a real XDM package into the envelope, and write one | The XDM file from M1 converts to the same Bundle as the JSON envelope |
| C2b | **Never lose the note.** Always attach the original document to the ODE referral (`ODEReferralDocumentReference`), whatever its format. Carry text-only problems, medications and allergies as text, marked as not coded. Never guess a code. List what was not coded | M2 converts with every clinical fact present as text, the original attached, and no invented code |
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
| Pre-sprint | P1 to P6 | The kidney messages exist, realistic and checked |
| 1 | C0, C0b | The bridge's messages follow 360X, checked against the pre-sprint's messages and the published samples |
| 2 | A3 | The practice's own records exist as data files |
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
| 2 | An example of the semi-structured note | **Settled:** M2 is built. A de-identified real one would still be better |
| 3 | Leave out Direct secure email | Yes |
| 4 | What the ADA product takes in and returns (C5) | Move C5 to a later sprint |
| 5 | Which bridge languages are in scope | Python only |
| 6 | How the server signs in to the bridge | A shared token, as the server uses today |
| 7 | Where the bridge runs | Beside the server, in `deploy/` |
| 8 | The folder name for 360X data, and the existing `hl7v2/` folder | New data is in `360x/`. `hl7v2/` holds one UC01 order and has not moved, because the UC01 guide links to it. Leave it there |
| 9 | One PostgreSQL instance with a separate schema, or a second instance | One instance |

## Risks

- **Field-level 360X detail.** The messages of pre-sprint 4 follow our reading of 360X, XDM and C-CDA. HL7's rules check the clinical documents. Nothing outside this project has checked the HL7 v2 messages or the packages.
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
