# Sprint 5 plan: what the audit of sprint 4 left open

**Status:** plan, merged 2026-12-24. Nothing in it has started. It follows from [`SPRINT_4_AUDIT.md`](SPRINT_4_AUDIT.md).

**Goal:** every finding that sprint 4 put off is fixed, or the owner has decided to leave it. No new features.

Each finding was checked again against the files on 2026-12-24 before it was written down. Sizes: **S** is one small pull request, **M** is one larger one, **L** is several.

## Order of work

| Slice | What it gives | Needs from the owner first | Size |
|---|---|---|---|
| 1. A safety net for the test data | HL7's validator runs on every test file, so later slices cannot break one unnoticed | Nothing | M |
| 2. Provider data and NPIs | No old or real NPI is left anywhere that is in use | Decision 10. The clean-up itself was agreed on 2026-12-24 | L |
| 3. Try it as a partner would | Fresh install, upgrade, public address, real notes | Someone with the live server; two or three de-identified notes | M |
| 4. The bridge survives a restart and says what it left out | No referral is forgotten or sent twice | Decision 4 | M |
| 5. Corrections to the clinical content | The kidney messages say what a nephrologist and a dentist agree with | The clinical review; decisions 1 to 3 | M |
| 6. US Core 6.1.0, the optional parts | Facts US Core has a place for are carried as data, not only in the note | Decisions 5 and 6 | L |
| 7. The guide | The guide asks for what our own data now does | Decision 7 | M |

**Before the Connectathon:** slices 1 to 3, and slice 5 as soon as the reviewers answer. **After it, if time is short:** 4, 6 and 7.

Slice 1 comes first because every later slice changes test data or output. Slice 5 can start at any point once the review is back. Slice 7 follows 6, so that the guide asks only for what was shown to work.

---

## Slice 1. A safety net for the test data

| # | Finding | Work | Done when |
|---|---|---|---|
| 1.1 | 99 `note` elements that FHIR does not allow stood in 29 files, and no check noticed. HL7's validator has never run on the data with the new NPIs | Run HL7's validator (FHIR R4, US Core 6.1.0, `ode-ig`) on `2026-CMS-Connectathon/fhir-resources/` in the build of `ohia-test-data` | The build fails on a new error. A file broken on purpose fails it |
| 1.2 | It is not known how many errors 1.1 will show | First run: list the errors by cause. Fix those that are plain mistakes. Put the rest before the owner, with the count | 0 errors, or a list of accepted ones that the owner has seen. **Errors that come only from oral extensions are listed separately** as "planned ODE extension" |
| 1.3 | Payer numbers and coverage dates are typed twice (`360x/tools/records.py` and `build.py`). If one changes, nobody notices | Move them to `facts.py`; both read it | A changed payer number changes the records and the messages together |

## Slice 2. Provider data and NPIs

| # | Finding | Work | Done when |
|---|---|---|---|
| 2.1 | `2026-usrealm-testdata/` still has NPIs that start with 1, in 61 files, one of them a real provider's | Replace them from the registry, as was done for the Connectathon data. File and resource ids that contain an NPI change too. Add a note to the past reports that their numbers were replaced | The NPI check covers this folder and finds 0 problems. **The old numbers stay in Git history;** removing them there is a separate decision |
| 2.2 | Ten of the server's eleven data versions name an older one (`437fab8`), which has the old NPIs | Move all pins and test copies to the newest `main` | All pins name one commit. The whole-server check passes |
| 2.3 | The bridge's build tests against an older version of the messages (`de6486e`), and one test expects an old number | Move it | The build passes on the newest messages |
| 2.4 | Providers in UC02a, UC02b, UC03 and UC04a, and some in UC07, claim no US Core profile | Claim it where the resource meets it. Add what is missing where it does not | HL7's validator: 0 errors on each |
| 2.5 | `role-osei` and `role-whitfield` give the specialty in SNOMED CT; US Core asks for NUCC | Add the NUCC code that the registry already has, and keep the SNOMED code | Validator |
| 2.6 | `role-endo` has no phone or email | Add a fictional phone number | US Core's rule for the profile is met |
| 2.7 | `org-cornell-scott-dental` has no street and no US Core claim, and no exchange uses it | Remove it, or complete it | No resource is left that nothing uses |
| 2.8 | UC08's record ids, three file names and a narrative's address still contain "clearance". They were kept on purpose, because other systems load the data by them | Rename them together with everything that points to them, or keep them (decision 10) | The word is not in UC08, or the decision is written down |

## Slice 3. Try it as a partner would

None of this was tested in sprint 4. It finds the problems that our own machines hide.

| # | Not tested | Work | Done when |
|---|---|---|---|
| 3.1 | Updating an existing server to this version | Follow `UPDATE_LIVE_SERVER.md` word for word on a copy, then on the live server | The guide needs no step that is not in it. Old receipts are still there |
| 3.2 | A push over a public `https` address | Push from the live page to its own bridge | The file appears, and the answer is on the page |
| 3.3 | Notes from real record systems. All bridge tests use notes that we wrote | Convert two or three de-identified referral notes. Each fact that is lost or wrong becomes a test | A person has compared each note with its FHIR file, line by line |
| 3.4 | HL7's published 360X samples (bridge issue 13). Their site could not be reached | The owner allows the site, or puts the files where we can read them | The samples are tests |
| 3.5 | Whether HL7 v2 field `OBR-4`, component 14, is right. We believe v2.5.1 does not define it | Check against the 360X text | Kept with its source named, or corrected |

## Slice 4. The bridge survives a restart and says what it left out

| # | Finding | Work | Done when |
|---|---|---|---|
| 4.1 | Referrals are held in memory. After a restart the bridge does not know them, and an answer to one is written as if it were unknown | Keep them on disk (decision 4) | Restart between request and cancellation: the cancellation finds its referral |
| 4.2 | Nothing stops a person from pushing the same order twice. The bridge refuses the second one only while it remembers the first | The page asks before it pushes an order that was already received | A second push needs a second yes |
| 4.3 | Only the first C-CDA in a package is read. Others are attached and reported | Read them all, if they are about the same patient. Say from which document each fact came | Two notes in one package: no fact is lost, and none appears twice |
| 4.4 | The insured person's name is lost, without a note, if it is not the patient | Carry it, or say that it was left out | Test with a spouse's insurance |
| 4.5 | Files after the first one for a referral are named `update-n` without the sender | Name them like the first | Two senders with the same referral number get separate files |

## Slice 5. Corrections to the clinical content

**The biggest open risk.** No nephrologist or dentist has read the messages. Their corrections come first. The items below go to them with it.

| # | Finding | Proposal | Who decides |
|---|---|---|---|
| 5.1 | Clinical review of the kidney messages and records | Send both reviewers one page each: the letter as a person reads it, and the lists | Owner arranges it |
| 5.2 | UC08's FHIR allergy is coded "No known allergy" (716186003); its text says "No known drug allergies" | Use the code for drug allergies | Decision 1, with the reviewers |
| 5.3 | SNOMED CT 46177005 in the problem list is inactive | Use its replacement | Decision 1, with the reviewers |
| 5.4 | The HL7 v2 order does not carry the urgency (`TQ1-9`). Only the note does | Add it | Decision 2 |
| 5.5 | The time of the order is in the records but is never sent (`ORC-9`). UC08's FHIR referral has no date for the service either | Add both | Decision 2 |
| 5.6 | The patient's language is in the note but not in the order (`PID-15`) | Add it | Decision 2 |
| 5.7 | When the code says a drug is active and the text says "stopped", the bridge keeps the code and adds "Check with the sender" | Keep it, if the reviewers agree that this is safe | Reviewers |
| 5.8 | Dr. Osei has the code for surgical oncology, because NUCC has none for head and neck surgery | Confirm or correct | Decision 3 |

## Slice 6. US Core 6.1.0, the optional parts

No mandatory US Core element is missing today. This slice carries more as data.

| # | Resource | Missing today | Work |
|---|---|---|---|
| 6.1 | Patient | Race, ethnicity, birth sex | US Core's own standard extensions, only when the sender gives a value (decision 5). They are not oral extensions |
| 6.2 | Condition | The practice's tables have no status or end date, so all go out as active | Add the columns. The bridge already reads them |
| 6.3 | MedicationRequest | Status, dose, date, prescriber | Same. The person who wrote the list is not proven to be the prescriber, and must not be shown as such |
| 6.4 | AllergyIntolerance | Substance code, reaction, status | Same |
| 6.5 | Coverage | Group number; the insured person if not the patient; plan name twice | Same |
| 6.6 | Encounter | Class, type, end, reason, visit number | Same |
| 6.7 | ServiceRequest | Claims only the ODE profile, and only a general referral code goes out | Claim US Core as well if the validator agrees. No CDT codes |
| 6.8 | Practitioner, Organization | Clinician's phone; the practice's own NPI | Add. The registry already has numbers that start with 29 |

**Done when** a value in every new column arrives in the FHIR file, an empty column adds nothing, and HL7's validator shows 0 errors.

## Slice 7. The guide (`ode-ig`)

Every change: 0 errors in SUSHI, and 0 errors and 0 broken links in the IG Publisher with HL7's template.

| # | Finding | Proposal |
|---|---|---|
| 7.1 | References to patients, practitioners and organizations are not tied to US Core profiles | Tie them, after 2.4 shows that our data meets them |
| 7.2 | The guide does not ask for Provenance: who wrote, sent and converted a referral | Recommend US Core Provenance. Do not require it yet |
| 7.3 | The medication list may hold `MedicationStatement`, which US Core 6.1.0 does not profile | Decide whether to allow it |
| 7.4 | The oral evaluation report example has the category "Radiology" | Correct it |
| 7.5 | HCPCS is named with `http`, other sources use `https` | Check the official address and use it |

### Noted: planned ODE extensions

As the owner asked, a mismatch with US Core that comes only from an oral extension is not a defect. It is listed here until it is part of the standard.

| Extension | On | State |
|---|---|---|
| `ode-billing-rail` | ServiceRequest, Task | Defined in the guide. 360X has no place for it, so the bridge says in its notes that it is not stated |
| `ode-inextricable-linkage` | ServiceRequest | The same |

The audit found **no** validator error that comes from an oral extension: the files it read use none. Slice 1 may find some in other use cases, and they go in this table. Both stay optional.

---

## Decisions needed from the owner

| # | Question | Recommendation | Holds up |
|---|---|---|---|
| 1 | The codes for "no known drug allergies" and for the inactive problem | Change both, once the reviewers agree | 5.2, 5.3 |
| 2 | May the reference messages carry urgency, time of the order and language? | Yes. All three are in the practice's records | 5.4 to 5.6 |
| 3 | Dr. Osei's specialty | Keep surgical oncology | 5.8 |
| 4 | Where the bridge keeps its referrals | A file on its own disk. No second database | 4.1 |
| 5 | Carry race, ethnicity and birth sex? | Yes, with US Core's standard extensions, only when given | 6.1 |
| 6 | How much of slice 6 before HL7 publishes the guide | 6.1 to 6.4 | Slice 6 |
| 7 | Require or recommend Provenance | Recommend | 7.2 |
| 8 | Real organizations are named in the test data (health systems, payers, a dental practice) | Ask each for permission, or use made-up names. Not before the Connectathon | Nothing yet |
| 9 | The date of the Connectathon | Needed to fix what goes first | The order above |
| 10 | Rename UC08's ids that contain "clearance"? | Yes, with slice 2, if no partner loads UC08 by those ids yet | 2.8 |

## Not in this sprint

These were known before the audit and are not findings. They stay on their own lists.

| Item | Where |
|---|---|
| The dentist's answer coming back to the practice; Direct secure email; the ADA diagnosis product (C5) | [`SPRINT_UC08_360X_PLAN.md`](SPRINT_UC08_360X_PLAN.md) |
| ARex: signature, resumed downloads, withdrawn manifests, audit events, sample expiry | Issues 139 to 142; `ohia-test-data` issue 73 |
| The temporary OID root | `ode-ig` issue 19 |
| SMART sign-in | [`CURRENT_STATE.md`](CURRENT_STATE.md) |
| .NET and Java bridges | Out of scope, recorded in the bridge |

## Rules for this sprint

- The rules of sprint 4 stay: an issue, a branch and a draft pull request for each change; no merge without the owner's word; messages are never changed to make the bridge pass.
- **Each fix has a test that fails without it.** The audit found that tests written beside the code had missed the critical faults.
- **Someone other than the author reviews each slice before it is merged,** not at the end of the sprint. That is the main lesson of sprint 4.
- Before a merge, read what GitHub says about its state. An override needs the owner's word for that pull request.

## Sprint done when

1. Every numbered item is fixed and merged, or has a decision from the owner beside it.
2. HL7's validator runs on the test data, the bridge's output and the guide, with 0 errors that the owner has not accepted.
3. The live server runs the new version, and a referral was pushed through it.
4. Both reviewers have answered, and their corrections are in.
