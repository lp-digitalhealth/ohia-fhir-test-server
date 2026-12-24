# Sprint plan: from a working guide to the HL7-approved scope

Written 2026-12-22. Status: **sprint 1 merged (2026-12-22); sprint 2 merged (2026-12-22); sprint 3: the work in scope is done (2026-12-23), see its table; sprint 4 merged (2026-12-24), see its [audit](SPRINT_4_AUDIT.md).** Section 2 describes the state before sprint 1. It covers all six OHIA repositories, and lives here because this repository
holds the working documents.

Read this with no other context. If a statement here disagrees with the code, the code is right
and this document needs correcting.

## 1. What this project is

The Oral Health Interoperability Alliance (OHIA) is defining how medical and dental systems
exchange **referrals** using FHIR R4. The written standard is an implementation guide called the
Oral Health Data Exchange (ODE). The rest is tooling that proves the guide works.

| Repository | What it is |
|---|---|
| `ode-ig` | The guide itself, written in FSH. SUSHI and the HL7 IG Publisher turn it into a website and a package |
| `ohia-test-data` | Synthetic patients and FHIR Bundles for each use case (UC01 to UC08), step by step |
| `ohia-fhir-test-server` | The reference server: HAPI FHIR, PostgreSQL, Caddy and a Java "facade" that replays use cases and runs test suites against partners |
| `ohia-facade-tester` | A command-line tester that a partner runs against the server |
| `ode-360x-adapter` | The bridge between 360X (a non-FHIR referral exchange) and ODE FHIR |
| `ode-claims-translator` | New and empty (created 2026-12-22, public). The future home of the claim profiles and of the translator that turns a FHIR claim into an X12 837 transaction |

`ode-ig`, `ohia-test-data` (under `2026-CMS-Connectathon/`) and `ode-claims-translator` have a
`CLAUDE.md` with their own rules. The server, the tester and the bridge have none; read their
README and contribution rules.

## 2. Where things stand (2026-12-22)

- **The guide builds:** `sushi .` gives 0 errors and 0 warnings; the IG Publisher gives 0 errors
  and 0 broken links with the generic template.
- **The guide is not yet HL7-shaped:** it does not build with HL7's own template (section 5,
  sprint 2).
- **The guide contains more than HL7 approved:** an optional claims section is still inside it.
- **Open issues:**
  - This repository: 117 (documentation), 119 (the kidney use case as a 360X exchange).
  - `ohia-test-data`: 61 (remove ICD-10 from dental findings).

## 3. Decisions already made by the owner

These are settled. Do not reopen them without the owner.

| Topic | Decision |
|---|---|
| Scope | The HL7 project scope statement (project 1968, PSS-2779) covers **referrals only** |
| Claims | Completely optional, a convenience. The X12 837 transaction is the master record of a claim. Claims move out of the guide into `ode-claims-translator` |
| What the claims work is for | OHIA will build a translator. Two objectives: (1) give a choice for submitting ordinary dental claims on FHIR; (2) translate dental services that are billed to medical. The claim profiles are the translator's input, not a standard |
| Naming | The claims work is never called an "IG" or "implementation guide", so that nobody reads it as competing with Da Vinci or X12 |
| One system for the dentist | The dentist must not notice two tracks. Referrals and claims sit behind one server address; a claim points at its referral; billing rail and linkage are defined once, in the guide, and reused |
| Medication list | A referral profile. It stays in the guide (it is only filed in the claims FSH file by mistake) |
| Clinical Order Workflows (COW) | The guide may extend HL7's COW guide. It may never conflict with it |
| Who changes the referral | Only the referring side (the placer) completes or revokes the referral. The receiving side reports on the Task and returns results in `Task.output` |
| How the referral travels | It is **pushed as a copy**, with its Task. A dental practice system cannot realistically read it from the referrer's server. The receiver treats the copy as read-only. The receiver may be an intermediary (vendor cloud, health information exchange, the 360X bridge) |
| Billing rail and inextricable linkage | They **stay on the referral**. They are eligibility data: they tell the receiver whether the patient can receive the service. Example: a patient on traditional Medicare with no dental insurance is eligible for the dental examination before a kidney transplant |
| Extensions | Must be ignorable: optional, not Must Support, never modifier extensions. A receiver must not reject a referral because of them |
| Tooth | A standard coding in `bodySite.coding` (ADA Universal Tooth Designation System), not an extension |
| Diagnosis codes | Dentists do not code diagnoses. No profile written by a dentist requires ICD-10-CM |
| The word "clearance" | Not used. The dental side returns an oral evaluation report that states findings |
| Dental claim (ExplanationOfBenefit) | No profile. It may travel as optional content; receivers must not reject it |
| Oral prior-authorization profile | Stays in this repository; the guide only mentions it |
| Quality bar | 0 errors in the IG Publisher's `qa.html` for every change |
| HL7's own repository (`HL7/ode`) | **Reference only.** Do not build to it or push to it until OHIA has internal consensus |
| CDT codes | Never listed in the guide (ADA licence). No new CDT codes in test data without the owner's approval |

## 4. What "done" means for the whole plan

The guide matches the approved scope statement, builds with HL7's own template with 0 errors, and
every repository passes its checks using the guide's final addresses. The kidney use case runs as
a 360X exchange through the bridge.

Pushing to HL7's repository is **not** part of this plan. It waits for internal consensus.

## 5. The four sprints

A sprint ends in merged, working software, not documents. Complexity is low, medium or high.

### Sprint 1: a clean base, and claims out of the guide

**Goal:** every use case follows the push-a-copy rule, the server uses current data everywhere,
and the guide contains referrals only.

| # | Work | Repository | Complexity |
|---|---|---|---|
| 1.1 | Close out issue 117 (the setup guides were the part left) | `ohia-fhir-test-server` | Low |
| 1.2 | Make every closing Bundle leave the referral `active`. UC02b held two copies of one referral, UC05 a second referral under another id, and UC01 and UC02a sent it as `completed` | `ohia-test-data` | Low to medium |
| 1.3 | Move the data pins to current data (UC04a, claims-sharing EOB, patient charts and UC03 story were stale) | `ohia-fhir-test-server` | Low to medium |
| 1.4 | Remove the leftover copies of the old tooth extension | server, bridge | Low |
| 1.5 | Issue 61: remove ICD-10 codes from dental findings in UC04a and UC07. UC02a, UC02b and UC03 still carry them and need an owner decision | `ohia-test-data` | Low to medium |
| 1.6 | Check the linkage category list against 42 CFR 411.15(i)(3) (three clauses were missing) | `ode-ig` | Low |
| 1.7 | Move claims into `ode-claims-translator` as the translator's input profiles; `ODEMedicationList` stays in the guide | `ode-ig`, `ode-claims-translator` | Medium |
| 1.8 | Re-run the test-data fixtures against the rebuilt guide package | `ode-ig`, `ohia-test-data` | Low |

**Done when:** all four server checks pass on current data; the guide builds with 0 errors and has
no claim content; the claim input profiles build on their own in `ode-claims-translator` with 0 errors.

**Needs the owner first:**

- Nothing left open: the owner decided on 2026-12-22 that `RCV-5.6` keeps reporting a changed referral.

**Not in this sprint:** the translator itself, and the dental-benefit claim profile (section 5a).

**Watch for:** when one pin was moved on 2026-12-21, the end-to-end build failed because three
data repairs had never been merged. Expect something similar on the other pins.

### Sprint 2: the HL7 identity

**Goal:** the guide carries HL7's names and addresses, and all six repositories work with them.

**Decided by the owner (2026-12-22):**

- Package `hl7.fhir.us.ode`, address `http://hl7.org/fhir/us/ode`, publisher the HL7
  Payer/Provider Information Exchange work group.
- Code systems and value sets publish under the guide address, not `ohia-codes.org`.
- Referral status codes: HL7's nine plus `referral-sent` and `pa-approved`. No `in-progress`.
- `RCV-5.6` reports a changed referral. It does not refuse it.

| # | Work | Repository |
|---|---|---|
| 2.1 | Package name, address, template and publisher | `ode-ig` |
| 2.2 | Code systems and value sets move to the guide address | `ode-ig` |
| 2.3 | Referral status codes | `ode-ig`, data, tester |
| 2.4 | First build with HL7's template; record every error | `ode-ig` |
| 2.5 | New addresses and codes, five repositories: test data, server, tester, bridge and `ode-claims-translator` (it depends on the guide's package) | five |
| 2.6 | Steps to update the live server and run the tester against it: [`UPDATE_LIVE_SERVER.md`](../setup-and-operations/UPDATE_LIVE_SERVER.md) | server |

**What the work found, correcting this plan:**

- An `hl7.org` address cannot pass the generic template: 203 errors, 194 from the template's own
  pages. The address and the template changed together.
- With HL7's template the first build reported 9 errors (8 code systems and value sets need an OID
  from HL7; 2 artifacts share the title "ODE Billing Rail") and 1 broken link, since fixed.
  The 9 errors were cleared on 2026-12-22 with a temporary OID root (`ode-ig` issue 19 tracks the
  swap to a number from HL7) and one renamed title.
- The `ode-dental-claim` profile does not exist in the guide. The data and the server no longer
  declare or require it.
- When sprint 2 ended, the guide defined neither the subscription topic `ode-referral-status` nor the profile
  `ode-referral-documentreference`. Sprint 3 defined both.
- The bridge also stamps `ode-dental-procedure` and `ode-perio-observation`, which the guide does
  not define. Decided in sprint 3: the bridge stops naming them.

**Merge order:** `ode-ig`, test data (merge commit), tester, server, translator, bridge.

**Do not:** push anything to `HL7/ode`. Build and test in `ode-ig` only.

### Sprint 3: the content the scope statement asks for

**Goal:** the guide covers what HL7 approved, with 0 errors under HL7's template.

| # | Work | Result |
|---|---|---|
| 3.1 | Document, intraoral photo, Encounter and Observation profiles, each with an example; the `referral-id` search parameter | Done |
| 3.2 | Use-case pages UC01 to UC05, with no CDT codes and without the word "clearance" | Done |
| 3.3 | HL7's `$append-interim` operation | Decided: not kept. Interim results return in `Task.output` |
| 3.4 | Insurance and prior-authorization **information** on the referral. Not submission | Done. Optional; a receiver must not reject a referral over it |
| 3.5 | Notifications by FHIR Subscriptions: the requirement and topic in the guide | Done |
| 3.6 | The same in the reference server | Decided: a separate sprint |
| 3.7 | Map the data elements to ANSI/ADA Standard 1084 | Waiting for a copy of the standard |
| 3.8 | Consent page; reasons for departing from US Core | Decided: not needed. The guide uses no consent and does not depart from US Core |
| 3.9 | Attachments with Da Vinci CDex | Done in the guide: CDex's `$submit-attachment` interface, for a referral. ARex is an option. The server does not offer the operation |
| 3.10 | 0 errors with HL7's template; test data re-validated | Done |

**Done when:** HL7's template reports 0 errors and 0 broken links, and the test data validates
against the built package.

**Still needed from the owner:** a copy of ANSI/ADA 1084 (3.7).

### Pre-sprint 4: realistic 360X messages

**Goal:** the kidney use case's messages exist before anything is built to read them (owner,
2026-12-23). They are built from published examples: request (coded, semi-structured and
unstructured), accept, appointment, interim result, outcome, and the variants. Only
`ohia-test-data` changes. Plan: [`SPRINT_UC08_360X_PLAN.md`](SPRINT_UC08_360X_PLAN.md).

**Done when:** every message passes its checks in the automated build, and a clinician has the
content for review.

### Sprint 4: the kidney use case as a 360X exchange, and the bridge

**Goal:** UC08 (the dental examination before a kidney transplant) runs end to end with a
non-FHIR sender.

| # | Work | Repository | Complexity |
|---|---|---|---|
| 4.0 | Correct the bridge's messages to the 360X specification, and make its automated build fail when a test fails | `ode-360x-adapter` | Medium |
| 4.1 | The server plays a non-FHIR EHR with its own PostgreSQL tables and pushes the initial referral to the bridge as a 360X package (XDM). Plan: [`SPRINT_UC08_360X_PLAN.md`](SPRINT_UC08_360X_PLAN.md), issue 119 | server, bridge, data | High |
| 4.2 | The bridge reads the package and writes the referral out as ODE FHIR. It keeps the original note and loses nothing, including when the note is semi-structured | `ode-360x-adapter` | High |
| 4.3 | Diagnosis mapping in the bridge, linked to a stub of an ADA product | `ode-360x-adapter` | Medium. Proposed: move to a later sprint |

**Done when:** the initial referral is pushed to the bridge and comes out as ODE FHIR that
validates against the guide, once from coded data and once from a semi-structured note.

**Needs the owner first:** see "Decisions needed from the owner" in
[`SPRINT_UC08_360X_PLAN.md`](SPRINT_UC08_360X_PLAN.md). The first is the end of the definition of
done: the sentence was cut off at "initial referral can be pushed to ODE-360x bridge using …".

**Known limit:** billing rail and linkage have no place in 360X. They exist on the FHIR side only.
Coverage can travel in 360X.

### 5a. After the four sprints: the claims translator

Not planned in detail. It must not delay the referral work.

| Work | Note |
|---|---|
| A plain dental claim profile on the dental-benefit rail (objective 1) | Does not exist. It must not require a diagnosis code or a medical procedure code |
| Finish the professional and institutional claim profiles (objective 2) | Scaffolds only today. The oral claim profile is built and tested |
| The translator: FHIR claim in, X12 837 out, routed by billing rail | Not started |
| The reference server offers claims at the same address as referrals | Not started |

**Needs the owner first:** an X12 licence that covers building and distributing a translator. The
repository is public, so the X12 layout and X12 code lists must not be committed to it unless the
licence allows that.

## 6. What depends on what

```
Sprint 1 ──► Sprint 2 ──► Sprint 3
                 └──────► Sprint 4
```

| Must come first | Before | Why |
|---|---|---|
| Clean test data (1.2, 1.3, 1.5) | Address update (2.5) | The update touches every file; it needs a passing baseline |
| Claims out (1.7) | HL7 template build (2.4) | HL7's template would check the claims content too |
| HL7 identity (2.1, 2.2) | New profiles (3.1, 3.4) | Otherwise each new profile is written once and renamed once |
| Status-code decision (2.3) | Address update (2.5) | Both change the test data; do them in one pass |
| HL7 identity (2.1) | Kidney use case (4.1, 4.2) | The bridge output carries profile addresses |
| Subscriptions in the guide (3.5) | Subscriptions in the server (3.6) | The server implements what the guide states |

Independent of everything: 1.1, 1.4, 1.6 and 4.3. Sprints 3 and 4 do not depend on each other.

## 7. What sits outside the sprints

| Item | Who |
|---|---|
| Wording of the oral evaluation outcome codes | ADA |
| Whether sending a transaction Bundle fits COW's messaging pattern | HL7 Orders and Observations work group |
| Internal consensus before anything goes to `HL7/ode` | OHIA |
| The ballot date. The scope statement's objectives say January 2027; its next milestone says September 2027 | Owner |
| The scope statement lists CARIN Blue Button as a dependency; the guide does not use it | Owner |
| The scope statement says the old Dental Data Exchange guide will be retired; no sprint covers it | Owner |

## 8. How work is done here

- **Every change:** an issue, a branch, and a draft pull request that links the issue. This applies to `ode-claims-translator` too.
- **Merging to main:** only when the owner says so, each time.
- **Checks:** run them and report the real result, including what was not run.
- **Guide build:**
  ```bash
  sushi .
  java -Xmx4g -jar ../publisher.jar -ig . -trust-template hl7.fhir.template
  ```
- **Server tests:** `mvn test` in `facade/`.
- **Never in a repository:** server addresses, tokens, real patient data, contact details.
- **Data order:** the server pins commits of `ohia-test-data`. Merge the data first, with a merge
  commit, then move the pin.

## 9. Sources

- HL7 project scope statement: project 1968 on HL7's project site (PSS-2779, approved 2026-12-07).
- HL7's version of the guide: the `HL7/ode` repository on GitHub. Reference only.
- COW: package `hl7.fhir.uv.cow`, version `1.0.0-ballot`.
- Decisions and build notes: `CLAUDE.md` in `ode-ig`; [`BUILD_LOG.md`](BUILD_LOG.md) and
  [`CURRENT_STATE.md`](CURRENT_STATE.md) here.
