# Sprint 6 plan: the bridge in Java and .NET, ready to be owned

**Status:** plan, 2026-12-24. Nothing in it has started. It follows [sprint 5](SPRINT_5_PLAN.md).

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

Moved here from sprint 5 by the owner on 2026-12-26. It comes last. No other slice waits for it. While the experts read, the messages do not change.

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

**What does not change.** The dentist's system is asked for nothing. A referral between dentists and a dental claim carry no ICD code.

| # | Work | Done when |
|---|---|---|
| 8.1 | **SNOMED CT to ICD-10-CM**, with the map of the US National Library of Medicine | Each code comes from a named version of the map. Where the map asks for more facts (the patient's age, for example), the bridge does not guess |
| 8.2 | **Text to ICD-10-CM** | Words that fit exactly one looked-up term give a code. All other words stay text, and the notes say so |
| 8.3 | **CDT to ICD-10-CM** | See [the decision](#what-a-cdt-code-may-lead-to) |
| 8.4 | Keep the dentist's words and codes beside every added code. Provenance says that the bridge added it, from what, and with which version of which map | A reader can tell an added code from one that a clinician chose |
| 8.5 | Add codes only for a medical receiver | A test shows that a referral between dentists gets none |
| 8.6 | Repair: a diagnosis from a code system the bridge does not know is labelled ICD-10-CM today (`fhir_to_ccda.py`, `referral_fhir.py`; found by reading the code, not yet by a test) | It keeps its own name, or goes out as text. A test fails without the repair |
| 8.7 | The cases go into the shared test kit | All languages give the same codes |

**To check first: the licences.** The library's map may be used by those who hold a licence for SNOMED CT and ICD-10-CM. CDT belongs to the American Dental Association (ADA), which sells licences for its own maps. No map is put in the repository before its terms are known. Each team that owns a bridge may need its own licence.

Sources: [SNOMED CT to ICD-10-CM map](https://www.nlm.nih.gov/research/umls/mapping_projects/snomedct_to_icd10cm.html), [ADA licences](https://www.ada.org/publications/ada-store-products/licensing-for-commercial-users).

---

## Decisions needed from the owner

### Who confirms an added ICD-10 code

**Needed before slice 8.** The library's map is meant to suggest codes that a person confirms.

| Choice | What it means |
|---|---|
| **The bridge marks each added code as a suggestion, and a person at the medical practice confirms it (recommended)** | Nobody takes it for a clinician's diagnosis. One more step for the practice |
| The bridge adds the code as final | No extra step. A wrong code can reach a medical record or a claim, and nobody has looked at it |

### What a CDT code may lead to

**Needed before 8.3.** A CDT code says what is to be done, not why. An extraction can follow decay, a fracture or gum disease. The ADA publishes a list of ICD-10-CM codes suggested for each CDT code.

| Choice | What it means |
|---|---|
| **Use CDT only to choose between codes that the dentist's words or SNOMED CT code already allow (recommended)** | No diagnosis is made up from a procedure. A referral with only a CDT code gets no ICD code |
| Offer the ADA's list to a person, who picks one | Helps when there is nothing else. Needs a screen and the ADA's permission |
| Take a code from the list without asking | Always gives a code. It states a diagnosis that nobody made |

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
3. Each version has a named team or the mark "not looked after".

No trial by outside teams is asked for: that is what a Connectathon is for (owner, 2026-12-26).
