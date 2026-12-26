# Sprint 6 plan: the bridge in Java and .NET, ready to be owned

**Status:** plan, 2026-12-24. Nothing in it has started. It follows [sprint 5](SPRINT_5_PLAN.md).

> **The bridge is Python only (owner, 2026-12-26).** Whatever this plan says about .NET and Java no longer holds, above all slices 2 and 3. The plan still has to be rewritten for that.

**Goal:** a team can take the bridge in Python, Java or .NET, install it as a package, prove that it works, and look after it without us.

**Why after sprint 5.** Sprint 5 changes what the bridge does: it closes the gaps against HL7's mapping guides. Porting before that means building the same faults twice more, and correcting each of them three times. The experts may answer later: their corrections go into the shared test kit, and so into every version.

## Where each version stands

Tested on 2026-12-24; the full results are in [sprint 5](SPRINT_5_PLAN.md#do-the-net-and-java-bridges-work).

| | Python | .NET | Java |
|---|---|---|---|
| ARex (sharing images) | Works | Its own tests pass | Its own tests pass |
| Opens a 360X package | Yes | Not written | Not written |
| Knows what each message means | Yes | No: someone must name it | Not written |
| Reads the note without losing or changing facts | Yes, apart from what sprint 5 repairs | **No: clinically wrong** | Not written |
| Writes answers in the form 360X wants | Yes | An older, incorrect form | Not written |
| Token, file output, HL7's validator | Yes | No | No |

So .NET needs its 360X part **replaced**, and Java needs it **written**. Both are large.

## Order of work

| Slice | What it gives | Size |
|---|---|---|
| 1. One test kit for all languages | The same proof for each version, and for every team that owns one | L |
| 2. .NET | A .NET bridge that passes the kit | L |
| 3. Java | A Java bridge that passes the kit | L |
| 4. Packages | Install with one command in each language | M |
| 5. Handing over | A team knows what is theirs | M |
| 6. Independent check | Someone who wrote none of it tries to break all three | M |
| 7. Clinical review | A nephrologist and a dentist have read the final messages and files, and their corrections are in | M |
| 8. ICD-10 codes for a medical receiver | The bridge can offer an ICD-10-CM code when a dentist's referral goes to a medical system | L |

### Slice 1. One test kit for all languages

Today each version has its own tests. That is how .NET passed 237 tests and still failed on every real message.

| # | Work | Done when |
|---|---|---|
| 1.1 | Turn what the Python tests check into files: a message in, the expected FHIR out, and the expected notes about what was left out | No rule lives only in Python code |
| 1.2 | Cover the reference messages, the difficult notes from sprint 5, the messages that must be refused, and the answers going back | Each fault found in sprints 4 and 5 is a case |
| 1.3 | A small program that sends each case to a running bridge at any address and compares | It knows nothing about the language behind the address |
| 1.4 | A person reads each expected result against its message | Python's faults do not become the standard |
| 1.5 | HL7's validator runs on every output | 0 errors |

**Done when** Python passes, and today's .NET and Java versions fail as described above.

### Slices 2 and 3. .NET, then Java

The same steps in both, each its own pull request:

| # | Step |
|---|---|
| 1 | Open and write a 360X package, with the same limits on size and content |
| 2 | Read and write the HL7 v2 messages, and know each message by what it says |
| 3 | Read the note, following HL7's *C-CDA on FHIR* guide and the table from sprint 5 |
| 4 | Build the ODE file, with the notes about what was left out, and the original attached |
| 5 | The answers: accept, decline, appointment, interim, outcome, cancellation |
| 6 | Token, file output, and referrals kept on disk |
| 7 | Remove the old code that it replaces, and the warnings from the README |

**Done when** the kit passes in full. A version that passes only part of it says so at the top of its README, and refuses the rest.

### Slice 4. Packages

| Language | Package | Done when |
|---|---|---|
| Python | A wheel, and a container image | Installed on a clean machine from the package alone, the kit passes |
| .NET | A NuGet package, and a container image | Same |
| Java | A Maven package, and a container image | Same |

One version number for all three, with a list of changes. The same number means the same behaviour.

### Slice 5. Handing over

The onboarding guide from sprint 5 gets a chapter for each language, and a page on ownership:

| Topic | The team that owns it | OHIA |
|---|---|---|
| Running it, its server, its security, its patient data | Yes | No |
| Changes for their own system | Yes, in their copy or as a proposal to us | Reviews proposals |
| Proof that it still works after a change | Runs the test kit | Provides the kit |
| New versions of 360X, US Core and ODE | Takes the new version | Publishes it |
| Reporting a fault | Reports it, without patient data | Answers |

What OHIA promises here is [a decision](#what-ohia-promises).

### Slice 6. Independent check

Someone who wrote none of the code tries notes and messages that are not in the kit, on all three. **A difference between the languages counts as a fault**, and becomes a case in the kit.

### Slice 7. Clinical review

Moved here from sprint 5 by the owner on 2026-12-26. It comes after slices 1 to 6. No other slice waits for it. While the experts read, the messages do not change.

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
| Dentist | Do you see at once what is asked of you, by when, and what is risky? | Reason, date and lists |
| Both | A code says that a drug is active, and the text beside it says "stopped". Is it safe to show it as active, with "Check with the sender"? | We do that |
| Both | Is "no known drug allergies" shown clearly enough, apart from "no known allergies"? | See the decision on [the allergy code](SPRINT_5_PLAN.md#the-allergy-code-in-uc08) |

### Slice 8. ICD-10 codes for a medical receiver

Added to the backlog by the owner on 2026-12-26. Its place in the order is open: before slices 2 and 3 it is written once and then ported; after them it is written three times.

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
| 8.9 | The cases go into the shared test kit | All languages treat the same answer in the same way |

**To check first**

- **Patient data.** A dentist's description is patient data. If the engine is outside the team's own systems, the team needs an agreement with its supplier. The bridge sends only what the engine needs: no name, birth date or number.
- **Licences.** The US National Library of Medicine has a map from SNOMED CT to ICD-10-CM, for holders of both licences. CDT belongs to the American Dental Association, which sells licences for its own maps. An engine may use them only under their terms.

Sources: [SNOMED CT to ICD-10-CM map](https://www.nlm.nih.gov/research/umls/mapping_projects/snomedct_to_icd10cm.html), [ADA licences](https://www.ada.org/publications/ada-store-products/licensing-for-commercial-users).

---

## Decisions needed from the owner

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

### Which language first

| Choice | What it means |
|---|---|
| **.NET first, then Java (recommended)** | .NET has a frame that can be kept. It shows whether the kit is good enough before the larger work in Java |
| Java first | Right if a named partner is waiting for Java |
| Both at once | Faster only with two people who know the languages. Faults in the kit are met twice |

### Where the packages are published

| Choice | What it means |
|---|---|
| **On this repository's GitHub releases at first (recommended)** | No new accounts. A team downloads a file |
| In the public registries (PyPI, NuGet, Maven Central) | One command to install. Needs accounts in OHIA's name, and a person who looks after them |

### The licence

**Decided 2026-12-26: Apache 2.0** (`ode-360x-adapter` pull request 41).

### What OHIA promises

| Choice | What it means |
|---|---|
| **OHIA keeps the rules, the test kit and the Python version. The Java and .NET versions each need a named team to look after them (recommended)** | Three versions stay alive only if someone uses each of them. Without a named team, a version is marked as "not looked after" |
| OHIA looks after all three | Every later fix is made and tested three times |
| OHIA looks after none after handing over | Teams drift apart, and the same referral means different things |

---

## Rules for this sprint

- The rules of [sprint 5](SPRINT_5_PLAN.md) stay.
- A port is never "done" on its own tests. Only the shared kit counts.
- If two versions disagree, HL7's guides and 360X decide, not the Python code.

## Sprint done when

1. Python, .NET and Java pass the same kit in full, with 0 errors from HL7's validator.
2. Each one installs from its package on a clean machine.
3. Slice 8 is done, or the owner has moved it to a later sprint.
4. Each version has a named team or the mark "not looked after".

No trial by outside teams is asked for: that is what a Connectathon is for (owner, 2026-12-26).
