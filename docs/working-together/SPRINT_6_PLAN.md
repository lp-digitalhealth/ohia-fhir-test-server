# Sprint 6 plan: the bridge, ready to be owned

**Status:** plan, first written 2026-12-24, rewritten 2026-12-27 for one language. No slice has started. It follows [sprint 5](SPRINT_5_PLAN.md).

**The bridge is Python only (owner, 2026-12-26).** .NET and Java are out of scope. They stay in the repository as they were, and refuse every 360X message.

**Goal:** a team can install the bridge as a package, prove that it works, and look after it without us. A medical receiver can get a likely ICD-10-CM code beside the dentist's words. Beside the bridge: UC07's radiographs can be retrieved from this server as DICOM.

## Order of work

**The order is proposed.** The owner has not decided it. The slices keep their old numbers, because other pages link to them. Slices 2 and 3 were .NET and Java, and are dropped.

| Order | Slice | What it gives | Size |
|---|---|---|---|
| 1 | [1. A test kit for the teams](#slice-1-a-test-kit-for-the-teams) | A team can prove that its own bridge works | M |
| 2 | [8. ICD-10 codes for a medical receiver](#slice-8-icd-10-codes-for-a-medical-receiver) | The bridge can offer an ICD-10-CM code when a dentist's referral goes to a medical system | L |
| 3 | [4. Packages](#slice-4-packages) | Install with one command | S |
| 4 | [5. Handing over](#slice-5-handing-over) | A team knows what is theirs | S |
| 5 | [6. Independent check](#slice-6-independent-check) | Someone who wrote none of it tries to break it | M |
| 6 | [7. Clinical review](#slice-7-clinical-review) | A nephrologist and a dentist have read the final messages and files, and their corrections are in | M |
| 7 | [9. DICOM from this server](#slice-9-dicom-from-this-server) | UC07's radiographs can be tested as DICOM, and Linda's app gets its messages | L |
| Any time | [Small items from sprint 5](#small-items-from-sprint-5) | Known faults and gaps are closed | S |

### Slice 1. A test kit for the teams

The bridge's own tests are in Python and run inside its code. A team that changes a setting, or puts a gateway in front, can not use them on its running bridge.

| # | Work | Done when |
|---|---|---|
| 1.1 | Write the cases as files: a message in, the FHIR expected, and the notes expected about what was left out | The reference messages, the difficult notes from sprint 5, the messages that must be refused, and the answers going back are covered. Each fault found in sprints 4 and 5 is a case |
| 1.2 | A small program that sends each case to a running bridge at any address and compares | It passes against the bridge from the onboarding guide |
| 1.3 | A person reads each expected result against its message | The bridge's faults do not become the standard |
| 1.4 | HL7's validator runs on every output | 0 errors. **Partly there:** the bridge's build does this for incoming referrals and for the dentist's own referral. Answers and results are not checked yet |

Whether to build it is [a decision](#is-the-test-kit-still-needed): it was planned to compare three languages.

### Slice 4. Packages

| Work | Done when |
|---|---|
| A Python wheel and a container image, with a version number and a list of changes | Installed on a clean machine from the package alone, the bridge passes the kit, or the steps of the onboarding guide |

### Slice 5. Handing over

The onboarding guide already says [what is yours and what is OHIA's](https://github.com/lp-digitalhealth/ode-360x-adapter/blob/main/docs/ONBOARDING.md#what-is-yours-and-what-is-ohias). What is missing:

| Topic | The team that owns it | OHIA |
|---|---|---|
| Changes for their own system | Yes, in their copy or as a proposal to us | Reviews proposals |
| Proof that it still works after a change | Runs the test kit | Provides the kit |
| New versions of 360X, US Core and ODE | Takes the new version | Publishes it |
| Reporting a fault | Reports it, without patient data | Answers |

What OHIA promises here is [a decision](#what-ohia-promises).

### Slice 6. Independent check

Someone who wrote none of the code tries notes and messages that are not in the kit. Each fault becomes a test.

### Slice 7. Clinical review

Moved here from sprint 5 by the owner on 2026-12-26. It comes after the other slices. No other slice waits for it. While the experts read, the messages do not change.

| # | Work | Done when |
|---|---|---|
| 7.1 | When the work is finished, the owner invites a nephrologist and a dentist and agrees a date | Two names and a date |
| 7.2 | Prepare one package for each: the letter as a person reads it, the lists, and the FHIR result side by side, with the questions below. No FHIR knowledge needed | The owner has read it first |
| 7.3 | Two or three de-identified referral notes from real systems, converted, and compared line by line with their notes | Each fact that is lost or wrong becomes a test and is fixed |
| 7.4 | Build in their corrections, and show them the result | Both say yes. Only then may the content be called clinically reviewed |

**Questions for the experts**

| For | Question | What we do today |
|---|---|---|
| Nephrologist | Would you send this letter? Is anything missing that a dentist needs before treating a dialysis patient? | The letter as it is |
| Nephrologist | Is "end-stage renal disease" with dialysis still the right wording, with SNOMED's replacement code beside it, *Chronic kidney disease stage 5*? | See the decision on [the inactive kidney code](SPRINT_5_PLAN.md#the-inactive-kidney-code) |
| Nephrologist | By which date should the dentist see Angela Brooks, and why? | February 16, two weeks after the referral, is our assumption |
| Dentist | Is the exam code right in each use case? UC05's exam is `D0150`; `D0160` names sleep-related breathing disorders and builds on an earlier comprehensive exam | `D0140` in UC02, UC04a and UC07; `D0150` in UC01, UC03, UC05 and UC08 |
| Dentist | Do you see at once what is asked of you, by when, and what is risky? | Reason, date and lists |
| Both | A code says that a drug is active, and the text beside it says "stopped". Is it safe to show it as active, with "Check with the sender"? | We do that |
| Both | Is "no known drug allergies" shown clearly enough, apart from "no known allergies"? | See the decision on [the allergy code](SPRINT_5_PLAN.md#the-allergy-code-in-uc08) |

### Slice 8. ICD-10 codes for a medical receiver

Added to the backlog by the owner on 2026-12-26. With one language it is written once, so it can come early: the packages and the independent check then include it. That place is a proposal; the owner decides.

**Today** the bridge maps no diagnosis from text, SNOMED CT or CDT to ICD-10-CM. It passes on the codes it is given. A dentist does not code a diagnosis, so a medical system gets words only.

**What the owner asks for.** A CDT code alone does not give a diagnosis. **The CDT code together with the dentist's own description can.** The bridge takes both from the referral and gives them to a service inside the bridge. That service is connected to an AI or to an advanced analytics engine. It returns the likely ICD-10-CM code and how certain it is.

```mermaid
flowchart LR
    R["Dentist's referral"] --> C["Collect: the dentist's words,<br/>CDT code, tooth, SNOMED CT code if any"]
    C --> S["Code service<br/>inside the bridge"]
    S <--> E["AI or<br/>analytics engine"]
    S --> K["Likely ICD-10-CM code<br/>and certainty"]
    K --> M["Referral to the medical system:<br/>words unchanged, code beside them"]
```

**What does not change.** The dentist's words go on exactly as written, and the dentist's system is asked for nothing. A referral between dentists and a dental claim carry no ICD code.

| # | Work | Done when |
|---|---|---|
| 8.1 | Collect the dentist's words, the CDT code, the tooth, and a SNOMED CT code if there is one | A CDT code without a description gives no ICD code, and the notes say so. Words without a CDT code are passed on, with a lower certainty expected. The guide allows a CDT code on a dental-to-medical referral but does not mention it: decide whether it should |
| 8.2 | The code service: one interface, and behind it the engine that the owning team chooses. Built like the bridge's other plugins | Another engine can be used without a change to the rest of the bridge |
| 8.3 | A first engine, and a stand-in for tests that needs no network | The bridge's build runs without the engine |
| 8.4 | The answer: the likely code, the certainty, and the name and version of the engine | A code that is not in the current ICD-10-CM list is refused |
| 8.5 | Put the code beside the dentist's words. Provenance says that the bridge added it and from what. Decide where the certainty goes: FHIR has no element for it in a code | The words are the same, letter for letter. A reader can tell an added code from one that a clinician chose |
| 8.6 | If the engine is away, slow or unsure, the referral still goes out, with the words only | A test for each case |
| 8.7 | Measure it: cases with the right code, agreed with a dentist and a medical coder | The share of right codes is known at each level of certainty |
| 8.8 | **Done 2026-12-26** (bridge pull request 58). Repair: a diagnosis from a code system the bridge did not know was labelled ICD-10-CM (`fhir_to_ccda.py`, `referral_fhir.py`) | It keeps its own name, or goes out as text. A test fails without the repair |
| 8.9 | The cases go into the test kit | A team can check its own engine with them |

**To check first**

- **Patient data.** A dentist's description is patient data. If the engine is outside the team's own systems, the team needs an agreement with its supplier. The bridge sends only what the engine needs: no name, birth date or number.
- **Licences.** The US National Library of Medicine has a map from SNOMED CT to ICD-10-CM, for holders of both licences. CDT belongs to the American Dental Association, which sells licences for its own maps. An engine may use them only under their terms.

Sources: [SNOMED CT to ICD-10-CM map](https://www.nlm.nih.gov/research/umls/mapping_projects/snomedct_to_icd10cm.html), [ADA licences](https://www.ada.org/publications/ada-store-products/licensing-for-commercial-users).

### Slice 9. DICOM from this server

Added by the owner on 2026-12-27. It does not depend on the bridge, so it can run beside the other slices. UC07's test data has the DICOM files and their addresses; this server can not hand them out yet.

| # | Work | Done when |
|---|---|---|
| 9.1 | A DICOMweb service (WADO-RS) that serves UC07's three radiographs | A DICOM viewer shows each image, retrieved with the UIDs in its `ImagingStudy` |
| 9.2 | SMART authorization for it: Backend Services for a practice (`system/ImagingStudy.rs`), App Launch for Linda's app (`patient/ImagingStudy.rs`), and the capability `smart-imaging-access` in the discovery document. App Launch was planned for January 2027 | No image without a token. A token for one patient does not open another's |
| 9.3 | This server as the receiver: it retrieves a partner's DICOM images, and the ARex copies if that fails | Both ways are in the build |
| 9.4 | Linda's three messages, from UC07's `Subscription` | A test app gets each message once |
| 9.5 | Optional: a share link for the radiographs ([`shlink-dicom`](https://github.com/jmandel/shlink-dicom)). A draft by its author, not part of an HL7 guide | Linda's link opens in the author's viewer. No real link or key is in a repository |

SMART Imaging Access is a draft (0.1.0). It does not cover how two organizations come to trust each other, nor import into the receiver's own archive.

### Small items from sprint 5

Found on the way, and not fixed.

| # | Item | Where |
|---|---|---|
| S1 | A referral from the dental intake form names only the converter in its Provenance, not who wrote it | Bridge |
| S2 | For a referral that the dentist places: if a corrected one is stored on the FHIR server and sending it then fails, the first and the corrected one are both open there | Bridge |
| S3 | UC08's re-evaluation is called "clinical and radiographic", and no radiograph is listed for that day | Test data, for the dentist in slice 7 |
| S4 | UC04a's virtual visit has only `D9995`. Payers usually ask for an exam code beside it | Test data, the owner decides |
| S5 | UC04b names `D0120`, a periodic exam. It has documents only, no data | Test data, with `ohia-test-data` issue 91 |
| S6 | UC01's healing check has no CDT code | Test data, for the dentist in slice 7 |
| S7 | The bridge's intake for a dentist's referral has no field for the tooth. A referral to another dentist therefore does not claim the guide's profile, which requires it | Bridge |

---

## Decisions needed from the owner

### Is the test kit still needed

**Needed before slice 1.** It was planned to hold three languages to the same results. Now there is one.

| Choice | What it means |
|---|---|
| **A small one (recommended)** | A team can check its own installation, with its own settings, before an event. As described in slice 1 |
| None | The onboarding guide's sample referral is the only proof that a team has. Less work now |

### What happens with a likely code

**Needed before slice 8.** The engine returns a code and a certainty. Someone must say what is done with it.

| Choice | What it means |
|---|---|
| **Every code goes out marked as likely, with its certainty, and a person at the medical practice confirms it. Below a limit, only the words go out (recommended)** | Nobody takes it for a clinician's diagnosis. The limit is set after 8.7 has measured it. One more step for the practice |
| Above the limit the code goes out as final | No extra step. A wrong code can reach a medical record or a claim, and nobody has looked at it |

### Which engine comes first

**Needed before 8.3.**

| Choice | What it means |
|---|---|
| **An engine that runs inside the team's own systems (recommended)** | No patient data leaves. The team must run it |
| An AI service on the internet | Less to run. Needs an agreement on patient data with its supplier |

### Where the packages are published

| Choice | What it means |
|---|---|
| **On the bridge repository's GitHub releases at first (recommended)** | No new accounts. A team downloads a file |
| In the public registry (PyPI) | One command to install. Needs an account in OHIA's name, and a person who looks after it |

### What OHIA promises

| Choice | What it means |
|---|---|
| **OHIA keeps the rules, the test kit and the bridge's code (recommended)** | Fixes come as new versions. Running it stays with the team |
| OHIA looks after nothing after handing over | Teams drift apart, and the same referral means different things |

### Decided

| Decision | When |
|---|---|
| Python only; .NET and Java are out of scope and stay as they were | 2026-12-26 |
| The licence is Apache 2.0 (`ode-360x-adapter` pull request 41) | 2026-12-26 |
| No trial by outside teams: that is what a Connectathon is for | 2026-12-26 |

---

## Rules for this sprint

- The rules of [sprint 5](SPRINT_5_PLAN.md) stay.
- If the bridge and the kit disagree, HL7's guides and 360X decide, not the code.

## Sprint done when

1. The bridge installs from its package on a clean machine, and a team can prove there that it works.
2. HL7's validator shows 0 errors on what it writes.
3. Slices 8 and 9 are done, or the owner has moved them to a later sprint.

The sprint does not wait for the experts (slice 7). Until both have said yes, the content may not be called clinically reviewed.
