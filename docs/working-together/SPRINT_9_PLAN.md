# Sprint 9 plan: ICD-10 codes for a medical receiver

**Status:** outline. Added to the backlog by the owner on 2026-12-26, its own sprint since 2026-12-27, number 9 since 2027-01-02. Nothing has started, except item 8. It is split into slices when it begins.

**Goal:** a medical system that receives a dentist's referral gets a likely ICD-10-CM code beside the dentist's words.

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
| 1 | Collect the dentist's words, the CDT code, the tooth, and a SNOMED CT code if there is one | A CDT code without a description gives no ICD code, and the notes say so. Words without a CDT code are passed on, with a lower certainty expected. The guide allows a CDT code on a dental-to-medical referral but does not mention it: decide whether it should |
| 2 | The code service: one interface, and behind it the engine that the owning team chooses. Built like the bridge's other plugins | Another engine can be used without a change to the rest of the bridge |
| 3 | A first engine, and a stand-in for tests that needs no network | The bridge's build runs without the engine |
| 4 | The answer: the likely code, the certainty, and the name and version of the engine | A code that is not in the current ICD-10-CM list is refused |
| 5 | Put the code beside the dentist's words. Provenance says that the bridge added it and from what. Decide where the certainty goes: FHIR has no element for it in a code | The words are the same, letter for letter. A reader can tell an added code from one that a clinician chose |
| 6 | If the engine is away, slow or unsure, the referral still goes out, with the words only | A test for each case |
| 7 | Measure it: cases with the right code, agreed with a dentist and a medical coder | The share of right codes is known at each level of certainty |
| 8 | **Done 2026-12-26** (bridge pull request 58). Repair: a diagnosis from a code system the bridge did not know was labelled ICD-10-CM (`fhir_to_ccda.py`, `referral_fhir.py`) | It keeps its own name, or goes out as text. A test fails without the repair |
| 9 | The cases go into the tester, `ohia-facade-tester` | A team can check its own engine with them |

**To check first**

- **Patient data.** A dentist's description is patient data. If the engine is outside the team's own systems, the team needs an agreement with its supplier. The bridge sends only what the engine needs: no name, birth date or number.
- **Licences.** The US National Library of Medicine has a map from SNOMED CT to ICD-10-CM, for holders of both licences. CDT belongs to the American Dental Association, which sells licences for its own maps. An engine may use them only under their terms.

Sources: [SNOMED CT to ICD-10-CM map](https://www.nlm.nih.gov/research/umls/mapping_projects/snomedct_to_icd10cm.html), [ADA licences](https://www.ada.org/publications/ada-store-products/licensing-for-commercial-users).

---

## Decisions needed from the owner

### What happens with a likely code

The engine returns a code and a certainty. Someone must say what is done with it.

| Choice | What it means |
|---|---|
| **Every code goes out marked as likely, with its certainty, and a person at the medical practice confirms it. Below a limit, only the words go out (recommended)** | Nobody takes it for a clinician's diagnosis. The limit is set after item 7 has measured it. One more step for the practice |
| Above the limit the code goes out as final | No extra step. A wrong code can reach a medical record or a claim, and nobody has looked at it |

### Which engine comes first

**Needed before item 3.**

| Choice | What it means |
|---|---|
| **An engine that runs inside the team's own systems (recommended)** | No patient data leaves. The team must run it |
| An AI service on the internet | Less to run. Needs an agreement on patient data with its supplier |
