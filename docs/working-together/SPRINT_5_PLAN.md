# Sprint 5 plan: what the audit of sprint 4 left open

**Status:** plan, first merged 2026-12-24, revised the same day after the owner's review: the experts come after the technical debt, each decision is written out, and an onboarding guide for the bridge was added. UC07's documents were added later that day (slice 8). **Slices 1 to 6 are done (2026-12-26), except for running the bridge's usage guide on Windows (6.1). Still open: slice 8, and the [faults that slice 6 found](#faults-found-in-slice-6).** It follows from [`SPRINT_4_AUDIT.md`](SPRINT_4_AUDIT.md). Java and .NET follow in [sprint 6](SPRINT_6_PLAN.md).

**What the bridge is for.** It is not a service that OHIA runs for everyone. A team that needs it takes it, installs it and owns it. Every choice below about the bridge follows from that.

**Goal:** first clear the technical debt, then show an outside team how to use the bridge. No new features.

Sizes: **S** is one small pull request, **M** is one larger one, **L** is several.

## Order of work

| Part | Slice | What it gives | Size |
|---|---|---|---|
| **A. Technical debt** | 1. A safety net for the test data | HL7's validator runs on every test file, so later slices cannot break one unnoticed | M |
| | 2. Provider data and NPIs | No old or real NPI in anything we use | L |
| | 3. The bridge | It survives a restart, follows HL7's two mapping guides, and says what it leaves out | L |
| | 4. US Core 6.1.0, the optional parts | Facts US Core has a place for are carried as data, not only in the note | L |
| | 5. The guide (`ode-ig`) | The guide asks for what our own data now does | M |
| **B. Ready for others** | 6. Onboarding guide for the bridge | A team can install and own the bridge with the guide alone | M |
| | 8. UC07's documents (runs beside slices 2 to 5, once slice 1 is merged) | UC07 reads and tests like UC01, UC05 and UC08 | M |

**Why this order.** Slices 1 to 5 are done first. Slice 6 then tells an outside team how to use the result.

**The clinical review is slice 7 of [sprint 6](SPRINT_6_PLAN.md#slice-7-clinical-review) (owner, 2026-12-26).** Nothing in this sprint waits for it. Until both experts have said yes, the content is labelled "not clinically reviewed".

---

# Part A. Technical debt

## Slice 1. A safety net for the test data

| # | Finding | Work | Done when |
|---|---|---|---|
| 1.1 | 99 `note` elements that FHIR does not allow stood in 29 files, and no check noticed. HL7's validator has never run on the data with the new NPIs | Run HL7's validator (FHIR R4, US Core 6.1.0, `ode-ig`) on `2026-CMS-Connectathon/fhir-resources/` in the build of `ohia-test-data` | The build fails on a new error. A file broken on purpose fails it |
| 1.2 | It is not known how many errors 1.1 will show | List them by cause. Fix plain mistakes. Put the rest before the owner, with the count | 0 errors, or a list that the owner has accepted. **Errors that come only from oral extensions are listed separately** as "planned ODE extension" |
| 1.3 | Payer numbers and coverage dates are typed twice (`360x/tools/records.py` and `build.py`). If one changes, nobody notices | Move them to `facts.py`; both read it | A changed payer number changes the records and the messages together |

## Slice 2. Provider data and NPIs

| # | Finding | Work | Done when |
|---|---|---|---|
| 2.1 | `2026-usrealm-testdata/` still has NPIs that start with 1, in 61 files, one of them a real provider's. The clean-up was agreed on 2026-12-24 | Replace them from the registry. File and resource ids that contain an NPI change too. Add a note to the past reports that their numbers were replaced | The NPI check covers this folder and finds 0 problems |
| 2.2 | Ten of the server's eleven data versions name an older one (`437fab8`), which has the old NPIs | Move all pins and test copies to the newest `main` | All pins name one commit. The whole-server check passes |
| 2.3 | The bridge's build tests against an older version of the messages (`de6486e`). With the newest one, 9 tests fail, because they expect an old number | Move the version and the numbers | The build passes on the newest messages |
| 2.4 | Providers in UC02a, UC02b, UC03 and UC04a, and some in UC07, claim no US Core profile | Claim it where the resource meets it. Add what is missing where it does not | HL7's validator: 0 errors on each |
| 2.5 | `role-osei` and `role-whitfield` give the specialty in SNOMED CT; US Core asks for NUCC | Add the NUCC code from the registry, and keep the SNOMED code. See the decision on [Dr. Osei's specialty](#dr-oseis-specialty) | Validator |
| 2.6 | `role-endo` has no phone or email | Add a fictional phone number | US Core's rule for the profile is met |
| 2.7 | `org-cornell-scott-dental` has no street and no US Core claim, and no exchange uses it | Remove it, or complete it | No resource is left that nothing uses |
| 2.8 | Ids and three file names in UC08 still contain "clearance" | See the decision on [the old word in UC08's ids](#the-word-clearance-in-uc08s-ids) | The word is gone, or the decision is written down |

## Slice 3. The bridge

| # | Finding | Work | Done when |
|---|---|---|---|
| 3.1 | Referrals are held in memory. After a restart the bridge does not know them | **Done** (bridge pull requests 31 and 34): a small record of each referral, and an audit log | A cancellation that arrives after a restart finds its referral |
| 3.2 | Nothing on the server's page stops a person from pushing the same order twice | **Done** (server pull request 181): the page asks before it pushes an order that the bridge received, or may have received | A second push needs a second yes |
| 3.3 | Only the first C-CDA in a package is read. Others are attached and reported | **Done** (bridge pull request 45): every C-CDA about the same patient is read, and each fact says which note it is from. Only what two notes say in exactly the same way is joined. An older note is named as older, and keeps its own medication list. If two notes do not agree, a person is told. A letter or a form beside them stays attached | Two notes in one package: no fact is lost, none appears twice. Also tested with only a letter, only a form, and a form beside a note |
| 3.4 | The insured person's name is lost, without a note, if it is not the patient | Carry it, or say that it was left out | Test with a spouse's insurance |
| 3.5 | Files after the first one for a referral are named `update-n`, without the sender | Name them like the first | Two senders with the same referral number get separate files |
| 3.6 | The order leaves out the word "urgent", the time of the order (`ORC-9`) and the patient's language (`PID-15`) | **Decided 2026-12-25: the messages stay as they are.** See [facts missing from the order](#facts-missing-from-the-order) | Closed |
| 3.7 | We send a 14th component in `OBR-4` (the number of the code system, LOINC). HL7 v2.5.1 does not define it | **Checked 2026-12-26: 360X requires it.** Its HL7 v2 field guide (February 2022) marks component 14 of `OBR-4` as required | Kept, with its source named here |
| 3.8 | ONC's published 360X samples were never tested (bridge issue 13). Their site could not be reached | **Moved to [sprint 7](SPRINT_7_PLAN.md)** (owner, 2026-12-26) | Closed here |
| 3.9 | .NET and Java stand beside the Python bridge as if they were equal. They are not: see [below](#do-the-net-and-java-bridges-work) | **Done** (bridge pull request 47): a warning at the top of each README, and both refuse every 360X message with the reason. They are repaired in [sprint 6](SPRINT_6_PLAN.md) | Nobody can mistake one for a working 360X bridge |
| 3.10 | **Found after the audit report:** "No allergy to latex" was coded as "No known allergy" | Fixed and merged (bridge pull request 25) | The server pins the fixed version |
| 3.11 | The audit missed 3.10 and 3.12. A person reading output line by line, and a reviewer who tried to break the bridge, found them | **Done** (bridge pull requests 27 and 45): the notes of the reviews are tests. Whatever an order says that the bridge does not read is told to a person. The review of slice 3 found the same kind of fault in the answers to the doctor, see 3.21 | Each fault becomes a test |

### Does the bridge follow HL7's mapping guides?

**Partly, and it was never checked until 2026-12-24.** HL7 publishes two guides that say where each field goes. The bridge's documents name the first as the basis for reading notes. The second was not used at all.

| Guide | Version compared | Used today |
|---|---|---|
| *C-CDA on FHIR* (the referral note) | 2.0.0, built on US Core 6.1.0 as we are | One of its code tables is built in. Compared for problems, medications and allergies, and followed there. Other sections stay text |
| *HL7 v2 to FHIR* (the order) | 1.0.0 | Not used. The main fields agree with it, because the FHIR target is obvious |

The first rows were clinical, so the owner had them fixed on 2026-12-24, before the sprint.

| # | Finding | Work |
|---|---|---|
| 3.12 | An allergy that the note marks as inactive was shown as active | **Done** (bridge pull request 27), with other wrong readings that a review found: a drug on hold, a record marked as a mistake, a priority taken for a diagnosis |
| 3.13 | Severity, criticality, instructions and the reason for a drug were dropped, and nothing said so | **Done** (bridge pull request 27). What is still not read in an entry is named in the notes |
| 3.14 | Who recorded an entry, and the entry's own number, were dropped | **Done** (bridge pull requests 27 and 45). Race, ethnicity and birth sex are carried when the sender gives them (decided 2026-12-26) |
| 3.15 | An order from another sender can carry a priority flag, the time of the order and the language. 360X allows all three. **Decided 2026-12-26: a date tells how urgent a referral is, never a word** | A flag is passed on as written and is not read as a priority. The time and the language are read. A date that can not be read is quoted, and never reported as "not urgent". `ode-360x-adapter` pull request 38 | Tested with only a letter, only a form, and a coded note |
| 3.16 | The v2 guide turns diagnoses and allergies in the order (`DG1`, `AL1`) into data. We carry them as text | **Differ on purpose.** 360X's field guide forbids both segments in a referral: these facts belong in the attached note. If a sender puts them in the order all the same, they stay text, and the loss notes say so | A line in the table of 3.18 |
| 3.17 | The day to be seen by (`TQ1-8`) goes to another element than the guide names | **Done** (bridge pull request 45). It stays in `occurrencePeriod.end`. The guide uses a Timing, which is for something that repeats, and a referral is one visit |
| 3.18 | Nobody can see where we follow the guides and where not | **Done** (bridge pull request 45): `spec/mapping/v2-to-fhir.md` in the bridge, with a test for each row |
| 3.19 | If the FHIR server fails after a cancellation is confirmed, the referral stays open there (bridge issue 32) | **Done** (bridge pull request 46): the same answer can be given again. No second message is sent |
| 3.20 | "Priority: urgent" in a note became a FHIR priority | **Done** (bridge pull request 45): text only, as in the order. A date tells how urgent a referral is |
| 3.21 | **Found in the review of slice 3:** in the answer to the doctor, a procedure that was not done read as done, and most kinds of results were left out without a word | **Done** (bridge pull request 49): every result is one line with its status. What cannot be sent is told. An answer about another patient is refused |

**Where we differ on purpose.** Each needs a line in that table:

| Case | The guide | The bridge | Why |
|---|---|---|---|
| A drug the patient does **not** take | A request with "do not perform" | Left out of the list, and said in the notes | A system that ignores that flag would show it as taken |
| "No allergy to latex" | A code for exactly that, if there is one; else an extension that breaks US Core | The sender's words, without a code | The bridge has no terminology service. It could carry the codes for the few common ones |
| Social security number | An identifier | Left in the original only | Not needed for a referral |
| What a patient takes at home | **No agreement in HL7 yet** | A request marked as reported | US Core has a profile for it |

**What the guides do not cover.** The v2 guide has no map for 360X's own messages (`OMG^O19`, `OSU^O51`), only for the segments inside them. Neither guide knows ODE's Task. For those, 360X and our guide decide.

### Do the .NET and Java bridges work?

Tested on 2026-12-24. Both build and pass their own tests. **Neither can be used for 360X.**

| Test | Python | .NET | Java |
|---|---|---|---|
| Builds, own tests pass | Yes, 417 | Yes, 237 | Yes, 52 |
| Accepts a real 360X package (XDM) | Yes | **No.** That part was never written | **No.** It converts nothing |
| Accepts our 16 reference messages | 16 of 16 | 0 of 16 as they are. 15 of 16 if someone first names the type of each message by hand | No |
| "No known drug allergies" in the kidney referral | Correct | **Wrong: it becomes an active "Allergy to drug"** | No |
| The five problems of the kidney patient | 5 | **4. One is lost, and nothing says so** | No |
| A resolved problem and a stopped drug | Shown as over | **Shown as current** | No |
| The plain letter | Kept, with a note | Refused | No |
| The original note is attached; notes say what was lost | Yes | **Neither** | No |
| Push needs a token | Yes | **No** | No |

What works in .NET and Java is the ARex part (sharing images), and .NET's own older demonstration.

## Slice 4. US Core 6.1.0, the optional parts

No mandatory US Core element is missing today. This slice carries more as data.

| # | Resource | Missing today | Work |
|---|---|---|---|
| 4.1 | Patient | Race, ethnicity, birth sex | **Done:** columns, and US Core's own extensions, only when sent. Angela was asked and declined, so that is what arrives |
| 4.2 | Condition | The practice's tables have no status or end date, so all go out as active | **Done:** both columns |
| 4.3 | MedicationRequest | Status, dose, date, prescriber | **Done:** all four. A prescriber is named only if the record names one. Who wrote the list is never shown as the prescriber |
| 4.4 | AllergyIntolerance | Substance code, reaction, status | **Done:** all three |
| 4.5 | Coverage | Group number; the insured person if not the patient; plan name twice | **Done:** a number is the value and a name is the name. If only a name is sent, it is in both, because FHIR wants a value |
| 4.6 | Encounter | Class, type, end, reason, visit number | Later: add the columns |
| 4.7 | ServiceRequest | Claims only the ODE profile, has no date for the service in UC08, and only a general referral code goes out | Add the date. Claim US Core as well if the validator agrees. No CDT codes |
| 4.8 | Practitioner, Organization | Clinician's phone; the practice's own NPI | **Done:** both |
| 4.9 | Referrals in UC01 and UC04a | They say "urgent" beside a date | **Done:** the word is out of the data and the documents, and the date stays, as in UC08. The tester's copy too. UC01's radiation order is not a referral and stays |

How many of these to do is [a decision](#how-much-of-the-us-core-slice-to-do). **Done when** a value in every new column arrives in the FHIR file, an empty column adds nothing, and HL7's validator shows 0 errors.

**Checked 2026-12-26:** `facade/e2e/ehr_full_record.sql` fills every column of an invented record, and `ehr_full_record.py` looks for each value in the bridge's FHIR file. This runs in the build. HL7's validator shows 0 errors on that file. It is run by hand, not in the build.

## Slice 5. The guide (`ode-ig`)

**Done 2026-12-26** (`ode-ig` pull requests 35, 37, 40 and 41).

Every change: 0 errors in SUSHI, and 0 errors and 0 broken links in the IG Publisher with HL7's template.

| # | Finding | Work |
|---|---|---|
| 5.1 | References to patients, practitioners and organizations are not tied to US Core profiles | Tie them, after 2.4 shows that our data meets them |
| 5.2 | The guide does not say who must record who wrote, sent and converted a referral | See the decision on [Provenance in the guide](#provenance-in-the-guide) |
| 5.3 | The medication list may hold `MedicationStatement`, which US Core 6.1.0 does not profile | **Decided 2026-12-26:** [both stay](#medication-statements-in-the-guide). The guide tells every receiver to look in both places |
| 5.4 | The oral evaluation report example has the category "Radiology" | Correct it |
| 5.5 | HCPCS is named with `http`, other sources use `https` | **Checked 2026-12-26: no change.** HL7's terminology (7.5.0) marks the `http` address as the preferred one |
| 5.6 | A dentist's referral to a doctor "should" carry an ICD-10 code once it reaches a medical system | **Decided 2026-12-26: that is a matter for the bridge, not for the dentist.** Say so, and ask nothing of the dentist's system |
| 5.7 | The guide shows no open code for a dentist's diagnosis | **Decided 2026-12-26:** offer SNOMED CT, optional, beside the text. Only codes that were looked up |
| 5.8 | Two profiles, dental to dental and dental to medical, say that SNODENT SHOULD be added to the requested service. That does not fit 5.7 | **Decided 2026-12-26:** take it out of both |

### Noted: planned ODE extensions

A mismatch with US Core that comes only from an oral extension is not a defect. It is listed here until it is part of the standard. Both stay optional.

| Extension | On | State |
|---|---|---|
| `ode-billing-rail` | ServiceRequest, Task | Defined in the guide. 360X has no place for it, so the bridge says in its notes that it is not stated |
| `ode-inextricable-linkage` | ServiceRequest | The same |

The audit found no validator error that comes from an oral extension: the files it read use none. Slice 1 may find some in other use cases, and they go in this table.

---

# Part B. Ready for others

## Slice 6. Onboarding guide for the bridge

**Missing today.** The bridge has a README for developers, and the server has an onboarding guide for testers of the server ([`ONBOARDING_TESTERS.md`](../setup-and-operations/ONBOARDING_TESTERS.md)). Nothing takes an outside team from "we need this bridge" to "we run it, and our referral arrived as FHIR".

| # | Work | Done when |
|---|---|---|
| 6.1 | **The usage document** (owner, 2026-12-26): write `docs/ONBOARDING.md` in `ode-360x-adapter`, in plain language, for the three readers below | Each command in it was run as written, on Linux and on Windows. **Written** (bridge pull request 62), run on Linux with Python and Docker. **Still open: a run on Windows** |
| 6.1a | **An architecture document** for the bridge, at the level of an experienced software architect, with Mermaid diagrams (owner, 2026-12-26). It replaces today's `ARCHITECTURE.md`, which has two diagrams | It shows the parts, each message's way through them, what is stored, how it is installed and secured, and why it is built so. Each statement was checked against the code. **Done** (bridge pull request 62) |
| 6.2 | Correct what the bridge's README says today: "One contract, three languages. Every implementation satisfies `spec/`" is not true | README and guide agree. **Done** (bridge pull request 62) |
| 6.3 | Update the live server | **After sprint 6** (owner, 2026-12-26): moved to [sprint 7](SPRINT_7_PLAN.md) |
| 6.4 | Push a referral from the live page to its own bridge | Moved with 6.3 |
| 6.5 | A trial by someone who has never seen the bridge | **Not in this sprint** (owner, 2026-12-26) |

**What the guide covers**

| Reader | What they need to do | Sections |
|---|---|---|
| **The team that takes the bridge and owns it** (the main reader) | Install, set up, change, update | Python and Docker; the settings that matter, one table; the token; where files are kept; what a restart does; what is theirs to look after (security, backups, patient data) and what comes from OHIA; how to take a new version |
| A practice system that sends 360X | Send us a package, read the answer | What the bridge does and does not do; that this push is not 360X's own way of sending (Direct secure email); getting a token; sending the sample package; what a package must contain; reading the answer |
| A dental system that receives FHIR | Get the result and trust it | Where the file goes; what is in it; how to read "How the bridge read this referral"; where the original note is; what is coded and what is only words |
| All | Get unstuck | Each refusal (401, 413, 415, 422), what causes it and what to do; a checklist before the event; how to report a problem **without sending patient data** |

### Faults found in slice 6

Found by running and reading the bridge for its documents. They are written down there, and not fixed. When they are fixed is the owner's decision.

| # | Fault | Issue |
|---|---|---|
| 6.6 | **Wrong patient.** A message about one patient with a letter about another is accepted without a warning. Answers and cancellations are checked too weakly | [issue 64](https://github.com/lp-digitalhealth/ode-360x-adapter/issues/64) |
| 6.7 | A referral from the dentist can not be sent as a real 360X package, but its FHIR file is written. "Urgent" becomes a FHIR priority there | [issue 63](https://github.com/lp-digitalhealth/ode-360x-adapter/issues/63) |
| 6.8 | With a HAPI server, a change of status does not arrive and the inbox is empty | [issue 61](https://github.com/lp-digitalhealth/ode-360x-adapter/issues/61) |

Two others were found before and are fixed: medicines that stand only in a medication list were left out of an answer (bridge pull request 59), and a code from an unknown system was labelled ICD-10-CM (bridge pull request 58, item 8.8 of [sprint 6](SPRINT_6_PLAN.md)).

## Slice 8. UC07's documents

UC07 is the pediatric root canal (Joe Castle, Texas Medicaid). Its FHIR data exists for all six interactions. Its documents are not at the level of UC01, UC05 and UC08. It does not wait for slices 2 to 7, and nothing waits for it. The owner reviews it before the next use case starts ([`ohia-test-data` issue 91](https://github.com/lp-digitalhealth/ohia-test-data/issues/91)).

| # | Finding | Work | Done when |
|---|---|---|---|
| 8.1 | The interaction summaries do not say what the patient's side sees | Add what Linda, Joe's guardian, sees in each. Write them like clinician's notes, without extra explanation | All six have it |
| 8.2 | The six summaries stand beside the overview, not in an `interactions/` folder with an index, and the companion guide is in the use-case folder | Move them. Correct every link | Same layout as UC05 and UC08. No broken links |
| 8.3 | Two README files, one named `README (2).md` | Combine them | One README, and nothing useful is lost |
| 8.4 | No readiness checklist | Write it, by interaction and role | A team can tick off one interaction without the others |
| 8.5 | The documents have not been compared with the FHIR data. The stakeholder matrix still says that interactions 3 and 5 have no data; they have | Compare every date, code, amount and name. Correct the matrix | Each difference is fixed, or shown to the owner |
| 8.6 | HL7's validator has not run on UC07 | Run it on all six interactions. If the data changes, the server's UC07 pins move after the merge | 0 errors, apart from the prior authorization until [its decision](#prior-authorization-claims-and-the-da-vinci-profile) is made |
| 8.7 | Joe has an abscess and is sensitive to cold | **Decided 2026-12-26:** take out the sensitivity to cold | It is in no document |
| 8.8 | The exam has no CDT code. The same in UC01, UC02, UC04a and UC05 | **Decided 2026-12-26:** add it, use case by use case. The owner sees each code in the pull request. UC01 also gets `D0230` for its second periapical film | Each exam has its code |

No new CDT codes without the owner's word.

---

# Decisions needed from the owner

Each one says what it is about, what the choices are, and what each choice leads to. Decisions already made are listed at the end.

### Where the bridge keeps its referrals

**Needed before slice 3.** Today the bridge remembers open referrals only while it runs. After a restart, a cancellation or an answer is treated as if the referral had never existed.

| Choice | What it means |
|---|---|
| **A file on the bridge's own disk (recommended)** | Nothing more to install or run. Fits a bridge that each team owns: there is one for each team. Two bridges side by side could not share it |
| The PostgreSQL that the server already has | Can be shared by several bridges. Ties the bridge to this server, and a team that runs its own needs a database |
| Leave it, and say so in the guide | No work. A restart during the Connectathon loses the open referrals |

### Facts missing from the order

**Decided 2026-12-25: leave the orders of the reference messages as they are.**

**Decided 2026-12-26: a referral states a date, never the word "urgent".** Neither the story, 360X nor Clinical Order Workflows supports the word. Urgent or standard belongs to a prior authorization request. The word is taken out of UC08's documents, FHIR data, notes and letters (`ohia-test-data` pull request 132). The orders do not change. February 16, 2027 is our assumption; the nephrologist is asked to confirm it.

This plan said that the order carries no urgency. That was wrong. 360X (Rev. 1.2) states urgency as a date: "When a referral request has an associated urgency, this date/time field shall reflect the date or time by which the referral shall be performed" (`TQ1-8`). The sender turns words like "urgent" into that date, because they mean different things in different places. Angela Brooks's order has it: February 16, 2027.

| Fact | Where it is |
|---|---|
| How soon | The date in the order, and in the letters |
| Time of the order | Here the same as the time the message was sent |
| Language | In the attached note, if that is a C-CDA |

**Checked in 360X's own documents on 2026-12-26:** the supplement (Rev. 1.2, Table 3.55.4-4) and the HL7 v2 field guide that it links to (*HL7 V2 message Payload Definition*, February 2022).

| Field | The field guide |
|---|---|
| Date to be seen by (`TQ1-8`) | Required when the referral is urgent. Without urgency, the whole segment should be left out |
| Priority (`TQ1-9`) | Optional. A flag such as "urgent" may be sent as well as the date, never instead of it. 360X names no codes for it |
| Time of the order (`ORC-9`), language (`PID-15`) | Optional |

**Not every referral has a coded note.** It can come with only a letter or a scanned form. A person can read those, and a system can not. The date in the order is then the only timing that a system gets. Three of our five reference requests are like that.

**Known limits.** A system that does not follow 360X can read the empty priority field as routine: that is the default in HL7 v2. ONC's project page says that 360X became final text in August 2024. We build to Rev. 1.2 and have not seen a later version.

### Race, ethnicity and birth sex

**Decided 2026-12-26: all three, when the sender gives them.** They use US Core's own extensions, not oral ones. What was not sent is not written.

### How much of the US Core slice to do

**Decided 2026-12-26:** patient, problems, medications, allergies, coverage and provider.

| | Parts |
|---|---|
| In this sprint | 4.1 to 4.5 and 4.8, and the referral dates in 4.9 |
| Later, no sprint yet | Visits (4.6) and the order (4.7) |

### Provenance in the guide

**Decided 2026-12-26: recommend it, do not require it.**

### Medication statements in the guide

**Decided 2026-12-26: both stay, and the guide tells every receiver to look in both.** FHIR has two ways to say that a patient takes a drug: a request (`MedicationRequest`) and a statement (`MedicationStatement`). Real systems use either one. A receiver that looks in only one place can miss a drug, such as a blood thinner.

US Core 6.1.0 has rules for the request only. The guide says so. The test data does not change.

### Dr. Osei's specialty

**Needed before slice 2.** Renata Osei is a head and neck surgeon in UC01. The national list of specialties (NUCC) has no code for that. The data now says surgical oncology, `2086X0206X`.

| Choice | What it means |
|---|---|
| **Surgical oncology (recommended)** | Fits the role in the story: chair of a department of surgical oncology |
| Otolaryngology | Fits "head and neck surgeon", not the department |

### The inactive kidney code

**Decided 2026-12-26: SNOMED's own replacement.** Its record of replacements names `433146000`, *Chronic kidney disease stage 5*. The words stay "End-stage renal disease". The nephrologist confirms it at the end (`ohia-test-data` pull request 136).

### The word "clearance" in UC08's ids

**Needed before slice 2.** The text of UC08 no longer uses the word. Ids and three file names still do. They were kept on purpose, because other systems load the data by them.

| Choice | What it means |
|---|---|
| **Rename them, if no partner loads UC08 by those ids yet (recommended)** | The word is gone. Anyone who has loaded the old ids must load again |
| Keep them | Nothing breaks. The word stays where developers see it |

### Real organizations in the test data

**Nothing waits for this.** Real health systems, payers and a dental practice are named in the test data, with made-up staff and patients.

| Choice | What it means |
|---|---|
| Ask each for permission | Realistic. Takes time, and a "no" means a change |
| Use made-up names | No permission needed. Touches several use cases and the guide's stories |
| **Leave it for now, and decide after the Connectathon (recommended)** | No change close to the event. The data already says which organizations are real |

### The real provider's NPI in Git history

**Nothing waits for this.** Slice 2 removes the number from the current files. It stays in the history of a public repository.

| Choice | What it means |
|---|---|
| **Leave the history (recommended)** | NPIs are public by law, so nothing secret is exposed. All links to old versions go on working |
| Rewrite the history | The number is gone from this repository, but not from copies. Every pinned version in the server and the bridge breaks |

### Prior authorization claims and the Da Vinci profile

**Needed before slice 8 can finish.** The prior authorization requests in UC01, UC02a, UC03, UC05 and UC07 name the Da Vinci profile. UC05's does not meet it, because it lacks codes that come from X12. The others have not been checked ([`ohia-test-data` issue 93](https://github.com/lp-digitalhealth/ohia-test-data/issues/93)).

| Choice | What it means |
|---|---|
| **Stop naming the profile for now, and say so in the companion guides (recommended)** | The data claims only what it meets. A payer that checks the profile must add its own codes |
| Meet the profile | A payer can test against it. Someone with access to X12 must supply the codes |

### The date of the Connectathon

**The owner looks after it (2026-12-26).** The sprint does not plan by it.

### Already decided

| Decision | When |
|---|---|
| <a id="the-allergy-code-in-uc08"></a>**The allergy code in UC08:** its FHIR data says "No known allergy" (716186003), its text says drug allergies. It gets the code for drug allergies. **Done** (`ohia-test-data` pull request 94). The experts confirm it | 2026-12-24 |
| Clean up `2026-usrealm-testdata/` | 2026-12-24 |
| The experts come after the technical debt | 2026-12-24 |
| **The bridge is packaged for, or owned by, the team that needs it** | 2026-12-24 |
| **Java and .NET are repaired in a sprint of their own.** This replaces "Python only" from sprint 4 | 2026-12-24 |
| The bridge runs beside the server; a shared token | Start of sprint 4 |
| The bridge keeps its referrals in a file on its own disk: a small record, without clinical content | 2026-12-25 |
| The bridge has an audit log without clinical content. An exception to "no new features" | 2026-12-25 |
| The reference 360X messages stay as they are: urgency is the date to be seen by | 2026-12-25 |
| The bridge's license is Apache 2.0 | 2026-12-26 |
| Each team sets during setup how long the bridge keeps a closed referral. The default is 90 days | 2026-12-26 |
| ONC's 360X samples are tested in sprint 7 | 2026-12-26 |
| Race, ethnicity and birth sex are carried when sent | 2026-12-26 |
| US Core: patient, problems, medications, allergies, coverage and provider in this sprint | 2026-12-26 |
| **All referrals work the same: a date, never the word "urgent".** UC01 and UC04a follow UC08. UC01's radiation order is not a referral and stays | 2026-12-26 |
| The experts are not on the critical path | 2026-12-26 |
| The clinical review moves to sprint 6, as its slice 7 | 2026-12-26 |
| The Connectathon date is the owner's to manage | 2026-12-26 |
| UC01: the second periapical film is `D0230`. UC05: the place of service stays "office" | 2026-12-26 |
| March dataset: no ICD code in the dental authorization, one specialty for the dentist, `serialization.md` removed (`ohia-test-data` pull request 134) | 2026-12-26 |
| The owner submits the dental issue to Da Vinci | 2026-12-26 |
| The guide says nothing about the word "urgent". We made that word up; no partner sent it | 2026-12-26 |
| **The bridge is Python only.** .NET and Java are out of scope and stay as they were: they refuse every 360X message. This replaces the decision of 2026-12-24 to repair them | 2026-12-26 |
| No trial by outside teams in sprint 6: that is what a Connectathon is for | 2026-12-26 |
| SNODENT is taken out of both referral profiles | 2026-12-26 |
| **The clinicians' original descriptions are kept in every use case.** Codes and their official names are for informaticists. They may stand beside the words for clarity, never in their place. A dentist is never made to code | 2026-12-26 |
| The bridge should find a likely ICD-10-CM code, with a certainty, from the dentist's description and the CDT code together. It is in the backlog of [sprint 6](SPRINT_6_PLAN.md#slice-8-icd-10-codes-for-a-medical-receiver) | 2026-12-26 |

---

# Not in this sprint

These were known before the audit and are not findings. They stay on their own lists.

| Item | Where |
|---|---|
| The dentist's answer coming back to the practice; Direct secure email; the ADA diagnosis product | [`SPRINT_UC08_360X_PLAN.md`](SPRINT_UC08_360X_PLAN.md) |
| Apart from 4.9 and 8.8, the other use-case documents: UC04a and UC04b, UC03, UC02a and UC02b, UC06, UC01. Data for UC08 interactions 1 and 7 and for UC08B | `ohia-test-data` issue 91 |
| ARex: signature, resumed downloads, withdrawn manifests, audit events, sample expiry | Issues 139 to 142; `ohia-test-data` issue 73 |
| Java and .NET; packages for each language | [`SPRINT_6_PLAN.md`](SPRINT_6_PLAN.md) |
| The temporary OID root | `ode-ig` issue 19 |
| SMART sign-in | [`CURRENT_STATE.md`](CURRENT_STATE.md) |

# Rules for this sprint

- The rules of sprint 4 stay: an issue, a branch and a draft pull request for each change; no merge without the owner's word; messages are never changed to make the bridge pass.
- **Each fix has a test that fails without it,** and someone reads the resulting file line by line against the note.
- **Someone other than the author reviews each slice before it is merged,** not at the end of the sprint.
- Before a merge, read what GitHub says about its state. An override needs the owner's word for that pull request.

# Sprint done when

1. Every numbered item of slices 1 to 6 and 8 is fixed and merged, or has a decision from the owner beside it.
2. HL7's validator runs on the test data, the bridge's output and the guide, with 0 errors that the owner has not accepted.
3. Every command in the onboarding guide was run as written, and a referral went through the bridge that way.

The clinical review is in sprint 6. Until both experts have said yes, the content may not be called clinically reviewed.
